package com.drugs.ui;

import com.drugs.DrugsV2;
import com.drugs.recipes.FlavorVariants;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

/** Protects read-only catalogs and routes clicks using the page that rendered them. */
public class DrugMenuListener implements Listener {
    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof MenuInventory menu)
                || menu.page() instanceof MenuInventory.Strains) return;

        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getRawSlot();
        ItemStack clicked = event.getCurrentItem();
        if (slot < 0 || clicked == null || clicked.getType() == Material.AIR) return;

        // Only recipes support looking up ingredients in the player's own inventory.
        if (slot >= event.getInventory().getSize() && !(menu.page() instanceof MenuInventory.Recipe)) return;
        ItemStack item = clicked.clone();
        menu.nextTick(player, () -> {
            switch (menu.page()) {
                case MenuInventory.Index index -> indexClick(player, slot);
                case MenuInventory.Category category -> categoryClick(player, category, slot, item);
                case MenuInventory.Flavors flavors -> flavorsClick(player, flavors, slot, item);
                case MenuInventory.Recipe recipe -> recipeClick(player, recipe.id(), slot, item);
                case MenuInventory.Strains ignored -> { } // Handled by StrainsMenuListener.
            }
        });
    }

    private void indexClick(Player player, int slot) {
        if (slot == 29) {
            var journal = DrugsV2.getInstance().getProductionJournal();
            if (journal != null) journal.open(player);
        } else if (slot == 31) {
            player.closeInventory();
        } else if (slot < DrugCategory.values().length) {
            DrugMenuGUI.openCategory(player, DrugCategory.values()[slot], 0);
        }
    }

    private void categoryClick(Player player, MenuInventory.Category page, int slot, ItemStack item) {
        switch (slot) {
            case 27 -> DrugMenuGUI.openCategory(player, page.category(), page.number() - 1);
            case 35 -> DrugMenuGUI.openCategory(player, page.category(), page.number() + 1);
            case 31 -> DrugMenuGUI.open(player, 0);
            case 33 -> player.closeInventory();
            default -> {
                if (slot >= 27) return;
                String recipe = DrugRecipeViewer.recipeFor(item);
                if (recipe == null) return;
                if (FlavorVariants.hasFlavors(recipe)) DrugMenuGUI.openFlavors(player, recipe, 0);
                else DrugRecipeViewer.openRecipe(player, recipe);
            }
        }
    }

    private void flavorsClick(Player player, MenuInventory.Flavors page, int slot, ItemStack item) {
        switch (slot) {
            case 27 -> DrugMenuGUI.openFlavors(player, page.product(), page.number() - 1);
            case 35 -> DrugMenuGUI.openFlavors(player, page.product(), page.number() + 1);
            case 31 -> DrugMenuGUI.openRecipeCategory(player, page.product());
            case 30 -> DrugRecipeViewer.openRecipe(player, page.product());
            default -> {
                if (slot >= 27) return;
                String recipe = FlavorVariants.recipeFor(item);
                if (recipe != null) DrugRecipeViewer.openRecipe(player, recipe);
            }
        }
    }

    private void recipeClick(Player player, String recipe, int slot, ItemStack item) {
        if (slot == 25) {
            player.closeInventory();
            GrowingGuide.openPurity(player);
            return;
        }
        if (slot < 27 && (slot % 9 < 1 || slot % 9 > 3)) return;
        String ingredientRecipe = DrugRecipeViewer.recipeFor(item);
        if (ingredientRecipe != null) {
            DrugRecipeViewer.openRecipe(player, ingredientRecipe);
            return;
        }
        String crop = GrowingGuide.cropFromIngredient(item);
        if (crop != null) {
            player.closeInventory();
            GrowingGuide.open(player, crop, recipe);
        }
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder(false) instanceof MenuInventory) event.setCancelled(true);
    }

    /** Only an explicit player close should return to the catalog, never a replacement view. */
    @EventHandler
    public void onRecipeClose(InventoryCloseEvent event) {
        if (event.getReason() != InventoryCloseEvent.Reason.PLAYER
                || !(event.getInventory().getHolder(false) instanceof MenuInventory menu)
                || !(menu.page() instanceof MenuInventory.Recipe recipe)
                || !(event.getPlayer() instanceof Player player)) return;

        Bukkit.getScheduler().runTaskLater(DrugsV2.getInstance(), () -> {
            if (!menu.canUse(player)) return;
            InventoryType type = player.getOpenInventory().getType();
            if (type != InventoryType.CRAFTING && type != InventoryType.CREATIVE) return;
            int flavor = recipe.id().indexOf("_flavor_");
            if (flavor > 0) DrugMenuGUI.openFlavors(player, recipe.id().substring(0, flavor), 0);
            else DrugMenuGUI.openRecipeCategory(player, recipe.id());
        }, 1L);
    }
}
