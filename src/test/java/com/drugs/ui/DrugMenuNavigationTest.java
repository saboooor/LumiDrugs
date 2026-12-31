package com.drugs.ui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class DrugMenuNavigationTest {
    private InventoryClickEvent click(MenuInventory.Page page, int slot, String name) {
        var event = mock(InventoryClickEvent.class);
        var inventory = mock(Inventory.class);
        var holder = mock(MenuInventory.class);
        when(holder.page()).thenReturn(page);
        when(inventory.getHolder(false)).thenReturn(holder);
        doAnswer(call -> { ((Runnable) call.getArgument(1)).run(); return null; })
                .when(holder).nextTick(any(), any(Runnable.class));
        when(inventory.getSize()).thenReturn(page instanceof MenuInventory.Recipe ? 27 : 36);
        when(event.getInventory()).thenReturn(inventory);
        var view = mock(InventoryView.class);
        when(view.getTopInventory()).thenReturn(inventory);
        when(event.getView()).thenReturn(view);
        when(event.getWhoClicked()).thenReturn(mock(Player.class));
        var item = mock(ItemStack.class);
        when(item.getType()).thenReturn(Material.ARROW);
        when(item.clone()).thenReturn(item);
        var meta = mock(ItemMeta.class);
        when(meta.getDisplayName()).thenReturn(name);
        when(item.getItemMeta()).thenReturn(meta);
        when(event.getCurrentItem()).thenReturn(item);
        when(event.getRawSlot()).thenReturn(slot);
        return event;
    }

    @Test void categoryButtonsOpenTheirProductsAndBackReturnsToIndex() {
        try (var menus = mockStatic(DrugMenuGUI.class)) {
            var listener = new DrugMenuListener();
            var root = click(new MenuInventory.Index(), DrugCategory.NICOTINE.ordinal(), "Nicotine");
            listener.onMenuClick(root);
            verify(root).setCancelled(true);
            menus.verify(() -> DrugMenuGUI.openCategory((Player) root.getWhoClicked(), DrugCategory.NICOTINE, 0));
            var next = click(new MenuInventory.Category(DrugCategory.NICOTINE, 0), 35, "Next Page");
            listener.onMenuClick(next);
            menus.verify(() -> DrugMenuGUI.openCategory((Player) next.getWhoClicked(), DrugCategory.NICOTINE, 1));
            var back = click(new MenuInventory.Category(DrugCategory.NICOTINE, 1), 31, "Back to Categories");
            listener.onMenuClick(back);
            menus.verify(() -> DrugMenuGUI.open((Player) back.getWhoClicked(), 0));
            var flavors = click(new MenuInventory.Flavors("vape", 0), 31, "Back to Nicotine");
            listener.onMenuClick(flavors);
            menus.verify(() -> DrugMenuGUI.openRecipeCategory((Player) flavors.getWhoClicked(), "vape"));
        }
    }

    @Test void customProductNamesCannotTriggerNavigation() {
        try (var menus = mockStatic(DrugMenuGUI.class);
             var recipes = mockStatic(DrugRecipeViewer.class);
             var flavors = mockStatic(com.drugs.recipes.FlavorVariants.class)) {
            var event = click(new MenuInventory.Category(DrugCategory.CANNABIS, 0), 3, "Next Page");
            recipes.when(() -> DrugRecipeViewer.recipeFor(event.getCurrentItem())).thenReturn("custom");
            new DrugMenuListener().onMenuClick(event);
            recipes.verify(() -> DrugRecipeViewer.openRecipe((Player) event.getWhoClicked(), "custom"));
            menus.verifyNoInteractions();
        }
    }

    @Test void bottomInventoryClicksCannotOpenCategories() {
        try (var menus = mockStatic(DrugMenuGUI.class)) {
            var event = click(new MenuInventory.Index(), 37, "Nicotine");
            new DrugMenuListener().onMenuClick(event);
            verify(event).setCancelled(true);
            menus.verifyNoInteractions();
        }
    }
    @Test void recipeIngredientsAndInventoryItemsOpenTheirRecipeWithoutCloseRedirect() {
        var scheduler = mock(org.bukkit.scheduler.BukkitScheduler.class);
        doAnswer(call -> { ((Runnable) call.getArgument(1)).run(); return null; })
                .when(scheduler).runTask(any(), any(Runnable.class));
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class);
             var recipes = mockStatic(DrugRecipeViewer.class)) {
            bukkit.when(org.bukkit.Bukkit::getScheduler).thenReturn(scheduler);
            var listener = new DrugMenuListener();
            for (int slot : new int[]{10, 40}) {
                var event = click(new MenuInventory.Recipe("edible"), slot, "Joint");
                var player = (Player) event.getWhoClicked();
                when(player.getUniqueId()).thenReturn(java.util.UUID.randomUUID());
                recipes.when(() -> DrugRecipeViewer.recipeFor(event.getCurrentItem())).thenReturn("joint");
                var close = mock(org.bukkit.event.inventory.InventoryCloseEvent.class);
                var view = event.getView();
                when(close.getView()).thenReturn(view);
                when(close.getInventory()).thenAnswer(call -> event.getInventory());
                when(close.getReason()).thenReturn(org.bukkit.event.inventory.InventoryCloseEvent.Reason.OPEN_NEW);
                when(close.getPlayer()).thenReturn(player);
                recipes.when(() -> DrugRecipeViewer.openRecipe(player, "joint")).thenAnswer(call -> {
                    listener.onRecipeClose(close);
                    return null;
                });
                listener.onMenuClick(event);
                verify(event).setCancelled(true);
                recipes.verify(() -> DrugRecipeViewer.openRecipe(player, "joint"));
            }
            verify(scheduler, never()).runTaskLater(any(), any(Runnable.class), anyLong());
        }
    }

    @Test void recipeResultAndStationCannotOpenIngredientRecipes() {
        try (var recipes = mockStatic(DrugRecipeViewer.class)) {
            var listener = new DrugMenuListener();
            listener.onMenuClick(click(new MenuInventory.Recipe("edible"), 13, "Station"));
            listener.onMenuClick(click(new MenuInventory.Recipe("edible"), 15, "Result"));
            recipes.verifyNoInteractions();
        }
    }

}
