package com.drugs.ui;

import com.drugs.DrugsV2;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** Identifies one read-only menu instance without using its visible title as state. */
public final class MenuInventory implements InventoryHolder {
    public sealed interface Page {}
    record Index() implements Page {}
    record Category(DrugCategory category, int number) implements Page {}
    record Flavors(String product, int number) implements Page {}
    record Recipe(String id) implements Page {}
    public record Strains(int number) implements Page {}

    private final Page page;
    private final Inventory inventory;

    private MenuInventory(Page page, int size, String title) {
        this.page = page;
        this.inventory = Bukkit.createInventory(this, size, title);
    }

    public static Inventory create(Page page, int size, String title) {
        return new MenuInventory(page, size, title).getInventory();
    }

    @Override public Inventory getInventory() { return inventory; }
    public Page page() { return page; }

    boolean canUse(Player player) {
        return player.isOnline() && !player.isDead()
                && player.hasPermission(page instanceof Strains ? "drugs.strains" : "drugs.menu");
    }

    /** Wait for the inventory transaction to finish. A newer view supersedes the click. */
    public void nextTick(Player player, Runnable action) {
        Bukkit.getScheduler().runTask(DrugsV2.getInstance(), () -> {
            if (!canUse(player)) return;
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder(false) == this) action.run();
        });
    }
}
