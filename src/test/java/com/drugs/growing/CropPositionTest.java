package com.drugs.growing;

import com.drugs.DrugsV2;
import com.drugs.items.DrugItemMetadata;
import com.drugs.recipes.RecipeUpdates;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CropPositionTest {
    @Test void invalidPositionsAreRetainedWithoutInterruptingOtherCrops(@TempDir Path folder) throws Exception {
        var id = UUID.randomUUID();
        String key = id + ":-17:63:32";
        var invalid = List.of("bad-world:1:2:3", id + ":1:2", id + ":x:2:3", id + ":1:2:3:4");
        var file = folder.resolve("ingredient_plants.yml").toFile();
        var saved = new YamlConfiguration();
        for (String bad : invalid) saved.set(bad + ".crop", "poppy");
        saved.set(key + ".crop", "poppy");
        saved.set(key + ".elapsed", 12);
        saved.save(file);

        var plugin = mock(DrugsV2.class, RETURNS_DEEP_STUBS);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getName()).thenReturn("LumiDrugs");
        when(plugin.namespace()).thenReturn("lumidrugs");
        var logger = mock(Logger.class);
        when(plugin.getLogger()).thenReturn(logger);
        var world = mock(World.class);
        var block = mock(Block.class, RETURNS_DEEP_STUBS);
        when(world.getBlockAt(-17, 63, 32)).thenReturn(block);
        when(block.getType()).thenReturn(Material.POPPY);
        when(block.getLightLevel()).thenReturn((byte) 12);
        var farmland = mock(Farmland.class);
        when(farmland.getMoisture()).thenReturn(7);
        when(block.getRelative(0, -1, 0).getBlockData()).thenReturn(farmland);

        var crops = definitions("crops");
        var models = definitions("plantBlocks");
        var originalCrops = new LinkedHashMap<>(crops);
        var originalModels = new LinkedHashMap<>(models);
        try (var bukkit = mockStatic(Bukkit.class);
             var recipes = mockStatic(RecipeUpdates.class);
             var metadata = mockStatic(DrugItemMetadata.class);
             var cannabis = mockStatic(CannabisPlantListener.class);
             var shapeless = mockConstruction(ShapelessRecipe.class);
             var items = mockConstruction(ItemStack.class, (item, context) ->
                     when(item.getItemMeta()).thenReturn(mock(ItemMeta.class)))) {
            var growing = new DrugGrowing(plugin);
            var task = ArgumentCaptor.forClass(Runnable.class);
            verify(plugin.getServer().getScheduler()).runTaskTimer(eq(plugin), task.capture(), eq(20L), eq(20L));
            Runnable tick = task.getValue();
            tick.run(); // World unavailable at startup.
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            tick.run();
            verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
            when(world.isChunkLoaded(-2, 2)).thenReturn(true);
            tick.run();
            tick.run();
            growing.save();
            saved.load(file);
            assertEquals(14, saved.getInt(key + ".elapsed"));
            for (String bad : invalid) {
                verify(logger).warning(endsWith(bad));
                assertEquals("poppy", saved.getString(bad + ".crop"));
            }
        } finally {
            crops.clear();
            crops.putAll(originalCrops);
            models.clear();
            models.putAll(originalModels);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> definitions(String fieldName) throws Exception {
        var field = DrugGrowing.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (Map<String, Object>) field.get(null);
    }
}
