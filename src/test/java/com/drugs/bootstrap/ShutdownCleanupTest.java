package com.drugs.bootstrap;

import com.drugs.DrugsV2;
import com.drugs.achievements.NativeAdvancements;
import com.drugs.growing.CannabisPlantRegistry;
import com.drugs.recipes.ProductionRecipes;
import com.drugs.recipes.RecipeUpdates;
import com.drugs.ui.MenuInventory;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

class ShutdownCleanupTest {
    private final DrugsV2 plugin = mock(DrugsV2.class, CALLS_REAL_METHODS);
    private final Server server = mock(Server.class);

    @BeforeEach void setup() {
        doReturn(mock(Logger.class)).when(plugin).getLogger();
        doReturn(server).when(plugin).getServer();
    }

    private Player viewing(InventoryHolder holder) {
        Player player = mock(Player.class);
        InventoryView view = mock(InventoryView.class);
        Inventory top = mock(Inventory.class);
        when(player.getOpenInventory()).thenReturn(view);
        when(view.getTopInventory()).thenReturn(top);
        when(view.getTitle()).thenReturn("Drugs Menu");
        when(top.getHolder(false)).thenReturn(holder);
        return player;
    }

    @Test void disablingClosesOnlyPluginInventoriesEvenIfAnotherViewFailsToClose() {
        var broken = viewing(mock(MenuInventory.class));
        var catalog = viewing(mock(MenuInventory.class));
        var chest = viewing(mock(InventoryHolder.class));
        var unrelated = viewing(null);
        doThrow(new IllegalStateException("player disconnected")).when(broken)
                .closeInventory(InventoryCloseEvent.Reason.PLUGIN);
        doReturn(List.of(broken, chest, catalog, unrelated)).when(server).getOnlinePlayers();
        try (var production = mockStatic(ProductionRecipes.class);
             var recipes = mockStatic(RecipeUpdates.class);
             var advancements = mockStatic(NativeAdvancements.class)) {
            plugin.onDisable();
            verify(broken).closeInventory(InventoryCloseEvent.Reason.PLUGIN);
            verify(catalog).closeInventory(InventoryCloseEvent.Reason.PLUGIN);
            verify(broken.getOpenInventory().getTopInventory()).clear();
            for (Player other : List.of(chest, unrelated)) {
                verify(other.getOpenInventory().getTopInventory(), never()).clear();
                verify(other, never()).closeInventory(any());
                verify(other, never()).closeInventory();
            }
            advancements.verify(NativeAdvancements::shutdown);
        }
    }

    @Test void cleanupFailureDoesNotSkipLoadedDataSaves() throws Exception {
        var loaded = DrugsV2.class.getDeclaredField("cannabisLoaded");
        loaded.setAccessible(true);
        loaded.setBoolean(plugin, true);
        try (var production = mockStatic(ProductionRecipes.class);
             var recipes = mockStatic(RecipeUpdates.class);
             var advancements = mockStatic(NativeAdvancements.class);
             var plants = mockStatic(CannabisPlantRegistry.class)) {
            production.when(ProductionRecipes::clear).thenThrow(new IllegalStateException("recipe cleanup failed"));
            plugin.onDisable();
            recipes.verify(RecipeUpdates::reset);
            advancements.verify(NativeAdvancements::shutdown);
            plants.verify(CannabisPlantRegistry::save);
            verify(plugin.getLogger()).info("LumiDrugs disabled.");
        }
    }

    @Test void unloadingBeforeDataLoadsDoesNotOverwriteSavedPlants() {
        try (var production = mockStatic(ProductionRecipes.class);
             var recipes = mockStatic(RecipeUpdates.class);
             var advancements = mockStatic(NativeAdvancements.class);
             var plants = mockStatic(CannabisPlantRegistry.class)) {
            production.when(ProductionRecipes::clear).thenAnswer(invocation -> {
                recipes.verify(RecipeUpdates::reset);
                return null;
            });
            plugin.onDisable();
            production.verify(ProductionRecipes::clear);
            plants.verifyNoInteractions();
        }
    }
}
