package com.drugs.commands;

import com.drugs.DrugsV2;
import com.drugs.achievements.AchievementSettingsLoader;
import com.drugs.achievements.CustomAchievementLoader;
import com.drugs.addiction.AddictionConfigLoader;
import com.drugs.addiction.AddictionManager;
import com.drugs.addiction.CureRegistry;
import com.drugs.bong.BongConfigLoader;
import com.drugs.bong.BongItemFactory;
import com.drugs.bong.BongRegistry;
import com.drugs.config.MechanicsConfig;
import com.drugs.drug.DrugRegistry;
import com.drugs.farm.FarmItems;
import com.drugs.farm.FarmWorkerService;
import com.drugs.growing.CannabisPlantRegistry;
import com.drugs.overdose.OverdoseEffectManager;
import com.drugs.recipes.DrugRecipeHelper;
import com.drugs.recipes.RecipeUpdates;
import com.drugs.strains.StrainConfigLoader;
import com.drugs.tolerance.ToleranceConfigLoader;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MechanicsReloadTest {
    @TempDir Path folder;

    @Test void onlyAnIntervalChangeReplacesTheRunningWorkerTask() throws Exception {
        var plugin = mock(DrugsV2.class, RETURNS_DEEP_STUBS);
        doCallRealMethod().when(plugin).reloadMechanics();
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var scheduler = plugin.getServer().getScheduler();
        var first = mock(BukkitTask.class);
        var second = mock(BukkitTask.class);
        when(scheduler.runTaskTimer(eq(plugin), any(FarmWorkerService.class), anyLong(), anyLong()))
                .thenReturn(first, second);
        var config = folder.resolve("config.yml");
        try (var bongs = mockStatic(BongConfigLoader.class)) {
            Files.writeString(config, "farm: {worker-tick-interval: 23}\n");
            plugin.reloadMechanics();
            plugin.reloadMechanics();
            verify(scheduler).runTaskTimer(eq(plugin), any(FarmWorkerService.class), eq(23L), eq(23L));
            verifyNoInteractions(first);
            Files.writeString(config, "farm: {worker-tick-interval: 56}\n");
            plugin.reloadMechanics();
            verify(scheduler).runTaskTimer(eq(plugin), any(FarmWorkerService.class), eq(56L), eq(56L));
            verify(first).cancel();
            verifyNoInteractions(second);
        } finally {
            Files.deleteIfExists(config);
            MechanicsConfig.load(folder.toFile());
        }
    }

    @Test void sharedRecipeResultsFollowReloadAndDeletedRecipesAreRemoved() throws Exception {
        var plugin = mock(DrugsV2.class, RETURNS_DEEP_STUBS);
        doCallRealMethod().when(plugin).reloadMechanics();
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getName()).thenReturn("LumiDrugs");
        when(plugin.namespace()).thenReturn("lumidrugs");
        var config = new YamlConfiguration();
        var bong = config.createSection("bong");
        var controller = config.createSection("farm-controller");
        var field = DrugsV2.class.getDeclaredField("recipesConfig");
        field.setAccessible(true);
        field.set(plugin, config);
        var bongItem = mock(ItemStack.class);
        var controllerItem = mock(ItemStack.class);
        try (var settings = mockStatic(BongConfigLoader.class);
             var mechanics = mockStatic(MechanicsConfig.class);
             var bongs = mockStatic(BongItemFactory.class);
             var farms = mockStatic(FarmItems.class);
             var helper = mockStatic(DrugRecipeHelper.class);
             var recipes = mockStatic(RecipeUpdates.class)) {
            bongs.when(() -> BongItemFactory.createBongItem(1)).thenReturn(bongItem);
            farms.when(FarmItems::createControllerItem).thenReturn(controllerItem);
            plugin.reloadMechanics();
            helper.verify(() -> DrugRecipeHelper.registerItemRecipe("bong", bong, bongItem, plugin));
            helper.verify(() -> DrugRecipeHelper.registerItemRecipe("farm_controller", controller, controllerItem, plugin));
            config.set("bong", null);
            config.set("farm-controller", null);
            recipes.clearInvocations();
            helper.clearInvocations();
            plugin.reloadMechanics();
            recipes.verify(() -> RecipeUpdates.remove(new NamespacedKey("lumidrugs", "bong")));
            recipes.verify(() -> RecipeUpdates.remove(new NamespacedKey("lumidrugs", "farm_controller")));
            helper.verifyNoInteractions();
        }
    }

    @Test void commandKeepsPlacedBongsAndAppliesMechanicsBeforeRebuildingProducts() throws Exception {
        var plugin = mock(DrugsV2.class, RETURNS_DEEP_STUBS);
        doCallRealMethod().when(plugin).reloadMechanics();
        var sender = mock(CommandSender.class);
        when(sender.hasPermission("drugs.admin.reload")).thenReturn(true);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        var anchor = new Location(world, 8, 64, 8);
        var data = new BongRegistry.BongData(anchor, 0, List.of(), null, 4);
        BongRegistry.init(folder.toFile());
        BongRegistry.put(anchor, data);
        Files.writeString(folder.resolve("config.yml"), """
                farm: {worker-tick-interval: 73, max-harvest-per-cycle: 6}
                hud: {enabled: false}
                purity: {refining-points: 9}
                bong: {durability-uses: 37}
                """);
        try (var plugins = mockStatic(DrugsV2.class);
             var tolerance = mockStatic(ToleranceConfigLoader.class);
             var achievements = mockStatic(AchievementSettingsLoader.class);
             var overdose = mockStatic(OverdoseEffectManager.class);
             var addiction = mockStatic(AddictionConfigLoader.class);
             var strains = mockStatic(StrainConfigLoader.class);
             var bongs = mockStatic(BongConfigLoader.class);
             var plants = mockStatic(CannabisPlantRegistry.class);
             var drugs = mockStatic(DrugRegistry.class);
             var definitions = mockStatic(CustomAchievementLoader.class);
             var cures = mockStatic(CureRegistry.class);
             var manager = mockStatic(AddictionManager.class);
             var recipes = mockStatic(RecipeUpdates.class)) {
            plugins.when(DrugsV2::getInstance).thenReturn(plugin);
            when(plugin.getBongListener()).thenReturn(null);
            drugs.when(() -> DrugRegistry.init(plugin)).thenAnswer(call -> {
                assertSame(data, BongRegistry.get(anchor));
                assertEquals(4, data.getDurability());
                assertFalse(MechanicsConfig.isHudEnabled());
                assertEquals(9, MechanicsConfig.getPurityRefiningPoints());
                assertEquals(37, MechanicsConfig.getBongDurabilityUses());
                assertEquals(6, MechanicsConfig.getMaxHarvestPerCycle());
                return null;
            });
            new DrugsCommand().onCommand(sender, null, "drugs", new String[]{"reload"});
            drugs.verify(() -> DrugRegistry.init(plugin));
            verify(sender).sendMessage(contains("reloaded successfully"));
        } finally {
            BongRegistry.remove(anchor);
            Files.delete(folder.resolve("config.yml"));
            MechanicsConfig.load(folder.toFile());
        }
    }
}
