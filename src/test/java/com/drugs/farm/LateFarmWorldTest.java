package com.drugs.farm;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LateFarmWorldTest {
    @TempDir Path directory;

    @Test void missingWorldSurvivesResaveAndResolvesAfterLoadAndReload() {
        UUID worldId = UUID.randomUUID();
        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        try (var bukkit = mockStatic(Bukkit.class)) {
            var manager = new FarmManager(directory.toFile());
            var farm = manager.createFarm(new Location(world, -4, 65, 8));
            farm.setRegion(world, new Location(world, -5, 63, 7), new Location(world, 2, 66, 9));
            farm.setOutputChest(new Location(world, -3, 65, 8));
            UUID worker = UUID.randomUUID();
            manager.assignVillager(farm, worker);
            manager.save();

            manager.load();
            assertTrue(manager.getFarms().isEmpty());
            var pending = manager.getByFarmId(farm.getFarmId());
            assertNotNull(pending);
            assertSame(pending, manager.getByVillager(worker));
            assertNull(manager.getByController(pending.getControllerLocation()));
            assertNull(pending.getOutputChest());
            manager.save();
            manager.load();

            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            var active = manager.getByController(new Location(world, -4, 65, 8));
            assertNotNull(active);
            assertSame(active, manager.getByVillager(worker));
            assertTrue(manager.getFarms().contains(active));
            assertEquals(worldId, active.getWorldId());
            assertEquals(-5, active.getMinX());
            assertEquals(66, active.getMaxY());
            assertEquals(new Location(world, -3, 65, 8), active.getOutputChest());

            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(null);
            assertTrue(manager.getFarms().isEmpty());
            manager.save();
            World replacement = mock(World.class);
            when(replacement.getUID()).thenReturn(worldId);
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(replacement);
            assertSame(replacement, active.getControllerLocation().getWorld());
            assertSame(replacement, active.getOutputChest().getWorld());
        }
    }

    @Test void packedFarmKeepsUnavailableChestLinkUntilExplicitlyCleared() {
        World world = mock(World.class);
        UUID id = UUID.randomUUID();
        when(world.getUID()).thenReturn(id);
        var controller = new Location(world, 8, 64, 8);
        var chest = new Location(world, 9, 64, 8);
        try (var bukkit = mockStatic(Bukkit.class)) {
            var farm = new Farm("test", controller);
            farm.setOutputChest(chest);
            var moved = FarmItems.decodeFarm(FarmItems.encodeFarm(farm), controller);
            assertNull(moved.getOutputChest());
            var restored = FarmItems.decodeFarm(FarmItems.encodeFarm(moved), controller);
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            assertEquals(chest, restored.getOutputChest());
            restored.setOutputChest(null);
            assertNull(FarmItems.decodeFarm(FarmItems.encodeFarm(restored), controller).getOutputChest());
        }
    }
}
