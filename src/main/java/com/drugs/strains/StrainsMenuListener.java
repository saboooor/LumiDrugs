package com.drugs.strains;

import com.drugs.ui.MenuInventory;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

public class StrainsMenuListener implements Listener {

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof MenuInventory menu)
                || !(menu.page() instanceof MenuInventory.Strains page)) return;

        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() != Material.ARROW) return;

        switch (event.getRawSlot()) {
            case StrainsMenuGUI.NEXT_SLOT -> menu.nextTick(player, () -> StrainsMenuGUI.open(player, page.number() + 1));
            case StrainsMenuGUI.PREVIOUS_SLOT -> menu.nextTick(player, () -> StrainsMenuGUI.open(player, page.number() - 1));
        }
    }
}
