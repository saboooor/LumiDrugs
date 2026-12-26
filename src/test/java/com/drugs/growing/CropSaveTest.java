package com.drugs.growing;

import com.drugs.DrugsV2;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CropSaveTest {
    @TempDir Path folder;
    private final DrugGrowing growing = mock(DrugGrowing.class, CALLS_REAL_METHODS);
    private final Block plant = mock(Block.class);
    private final List<Runnable> queued = new ArrayList<>();
    private Path file;

    @BeforeEach void prepare() throws Exception {
        var plugin = mock(DrugsV2.class, RETURNS_DEEP_STUBS);
        BukkitScheduler scheduler = plugin.getServer().getScheduler();
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(scheduler.runTaskAsynchronously(eq(plugin), any(Runnable.class))).thenAnswer(call -> {
            queued.add(call.getArgument(1));
            return null;
        });
        World world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(plant.getWorld()).thenReturn(world);
        when(plant.getType()).thenReturn(Material.FERN);
        file = folder.resolve("ingredient_plants.yml");
        // Exercise persistence without constructing server recipes or scheduling real ticks.
        field("plugin", plugin);
        field("file", file.toFile());
        field("plants", new HashMap<>());
        field("saveLock", new Object());
    }

    private void field(String name, Object value) throws Exception {
        var field = DrugGrowing.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(growing, value);
    }

    private void autosave() throws Exception {
        var method = DrugGrowing.class.getDeclaredMethod("saveAsync");
        method.setAccessible(true);
        method.invoke(growing);
    }

    private boolean hasPlant() throws Exception {
        var yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        return "cannabis".equals(yaml.getString(plant.getWorld().getUID() + ":0:0:0.crop"));
    }

    @Test void queuedAutosaveCannotOverwriteShutdown() throws Exception {
        growing.trackCannabis(plant);
        autosave();
        growing.forget(plant);
        growing.save();
        queued.getFirst().run();
        assertFalse(hasPlant());
    }

    @Test void newestAutosaveWinsEvenWhenWorkersRunInReverseOrder() throws Exception {
        growing.trackCannabis(plant);
        autosave();
        growing.forget(plant);
        autosave();
        assertEquals(2, queued.size());
        queued.reversed().forEach(Runnable::run);
        assertFalse(hasPlant());
        autosave();
        assertEquals(2, queued.size());
    }

    @Test void failedReplacementIsRetriedWithoutAnotherMutation() throws Exception {
        Files.createDirectory(file);
        growing.trackCannabis(plant);
        autosave();
        queued.getFirst().run();
        assertTrue(Files.isDirectory(file));
        try (var files = Files.list(folder)) {
            assertEquals(List.of(file), files.toList());
        }
        Files.delete(file);
        autosave();
        assertEquals(2, queued.size());
        queued.getLast().run();
        assertTrue(hasPlant());
    }
}
