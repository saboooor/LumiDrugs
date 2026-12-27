package com.drugs.farm;

import com.drugs.DrugsV2;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.UUID;

import static org.mockito.Mockito.*;

class FarmDialogInventoryTest {
    private final Player player = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final ItemStack emeralds = mock(ItemStack.class);
    private final ItemStack reward = mock(ItemStack.class);

    @BeforeEach void setUp() {
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getInventory()).thenReturn(inventory);
        when(emeralds.getType()).thenReturn(Material.EMERALD);
        when(emeralds.getAmount()).thenReturn(3);
        when(inventory.getContents()).thenReturn(new ItemStack[]{emeralds});
    }

    @Test void noSpaceForContractKeepsPaymentAndExplainsWhy() {
        choose("contract", false);
        verify(emeralds, never()).setAmount(anyInt());
        verify(inventory, never()).setItem(anyInt(), any());
        verify(player).sendMessage(contains("space"));
        verify(player, never()).sendMessage(contains("contract created"));
    }

    @Test void lastEmeraldCanPayEvenWithEverySlotOccupied() {
        when(emeralds.getAmount()).thenReturn(1);
        choose("contract", false);
        verify(inventory).setItem(0, reward);
        verify(player).sendMessage(contains("contract created"));
    }

    @Test void noEmeraldCannotReceiveContract() {
        when(inventory.getContents()).thenReturn(new ItemStack[0]);
        choose("contract", true);
        verify(inventory, never()).addItem(any(ItemStack.class));
        verify(player).sendMessage(contains("need 1 emerald"));
    }

    @Test void successfulDeliveryCostsOneEmerald() {
        choose("contract", true);
        verify(inventory).addItem(reward);
        verify(emeralds).setAmount(2);
        verify(player).sendMessage(contains("contract created"));
    }

    @Test void noSpaceForWandDoesNotClaimSuccess() {
        choose("area", false);
        verify(player).sendMessage(contains("space"));
        verify(player, never()).sendMessage(contains("Use the arrow wand"));
    }

    private void choose(String option, boolean hasSpace) {
        var world = mock(World.class);
        var controller = new Location(world, 0, 64, 0);
        var manager = mock(FarmManager.class);
        var farm = new Farm("test", controller);
        when(manager.getByController(controller)).thenReturn(farm);
        when(manager.getByFarmId("test")).thenReturn(farm);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(controller);
        var event = mock(PlayerInteractEvent.class);
        var block = mock(Block.class);
        when(event.getClickedBlock()).thenReturn(block);
        when(block.getType()).thenReturn(Material.BARREL);
        when(block.getLocation()).thenReturn(controller);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        var leftovers = new HashMap<Integer, ItemStack>();
        if (!hasSpace) leftovers.put(0, reward);
        when(inventory.addItem(reward)).thenReturn(leftovers);
        var plugin = mock(DrugsV2.class);
        try (var plugins = mockStatic(DrugsV2.class); var items = mockStatic(FarmItems.class)) {
            plugins.when(DrugsV2::getInstance).thenReturn(plugin);
            items.when(() -> FarmItems.createAreaWand("test")).thenReturn(reward);
            items.when(() -> FarmItems.createContract("test")).thenReturn(reward);
            var listener = new FarmControllerListener(manager);
            listener.onInteractController(event);
            listener.handleDialogAction(player, option);
        }
    }
}
