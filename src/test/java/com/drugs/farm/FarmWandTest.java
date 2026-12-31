package com.drugs.farm;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FarmWandTest {
    private final World world = mock(World.class);
    private final FarmManager manager = mock(FarmManager.class);
    private final FarmControllerListener listener = new FarmControllerListener(manager);
    private final Farm farm = new Farm("one", new Location(world, 0, 64, 0));
    private final Player player = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final ItemStack wand = mock(ItemStack.class);

    @BeforeEach void setUp() {
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInOffHand()).thenReturn(wand);
        when(wand.hasItemMeta()).thenReturn(true);
        when(wand.getAmount()).thenReturn(3);
        when(manager.getByFarmId("one")).thenReturn(farm);
        when(manager.getByController(farm.getControllerLocation())).thenReturn(farm);
    }

    @Test void changingWandsStartsANewSelectionAndConsumesOneFromTheCorrectHand() {
        var other = new Farm("two", new Location(world, 5, 64, 5));
        when(manager.getByFarmId("two")).thenReturn(other);
        when(manager.getByController(other.getControllerLocation())).thenReturn(other);
        click("one", world, Action.LEFT_CLICK_BLOCK, 1);
        click("two", world, Action.RIGHT_CLICK_BLOCK, 2);
        assertFalse(other.hasRegion());
        click("two", world, Action.LEFT_CLICK_BLOCK, 17);
        assertFalse(farm.hasRegion());
        assertEquals(2, other.getMinX());
        assertEquals(17, other.getMaxX());
        verify(manager).save();
        verify(wand).setAmount(2);
        verify(inventory, never()).setItem(anyInt(), any());
    }

    @Test void packedControllersAndOtherWorldsCannotReceiveRegions() {
        World other = mock(World.class);
        click("one", other, Action.LEFT_CLICK_BLOCK, 0);
        click("one", other, Action.RIGHT_CLICK_BLOCK, 2);
        assertFalse(farm.hasRegion());
        when(manager.getByController(farm.getControllerLocation())).thenReturn(null);
        click("one", world, Action.LEFT_CLICK_BLOCK, 1);
        click("one", world, Action.RIGHT_CLICK_BLOCK, 3);
        assertFalse(farm.hasRegion());
        verify(manager, never()).save();
        verify(wand, never()).setAmount(anyInt());
    }

    @Test void deniedSecondClickKeepsTheWandAndFirstCorner() {
        click("one", world, Action.LEFT_CLICK_BLOCK, 1);
        var block = mock(Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getLocation()).thenReturn(new Location(world, 4, 64, 1));
        var denied = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, wand, block,
                org.bukkit.block.BlockFace.UP, EquipmentSlot.OFF_HAND);
        denied.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        try (var items = mockStatic(FarmItems.class)) {
            items.when(() -> FarmItems.parseFarmId(wand, FarmItems.ITEM_TYPE_AREA_WAND)).thenReturn("one");
            listener.onWandInteract(denied);
        }
        assertFalse(farm.hasRegion());
        verify(wand, never()).setAmount(anyInt());
        click("one", world, Action.RIGHT_CLICK_BLOCK, 2);
        assertEquals(1, farm.getMinX());
        assertEquals(2, farm.getMaxX());
        verify(wand).setAmount(2);
    }

    @Test void quitClearsTheCornerAndOversizeSelectionKeepsTheWand() {
        click("one", world, Action.LEFT_CLICK_BLOCK, 0);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(player);
        listener.onQuit(quit);
        click("one", world, Action.RIGHT_CLICK_BLOCK, 5);
        assertFalse(farm.hasRegion());
        click("one", world, Action.LEFT_CLICK_BLOCK, 21);
        assertFalse(farm.hasRegion());
        verify(wand, never()).setAmount(anyInt());
        verify(manager, never()).save();
    }

    private void click(String id, World inWorld, Action action, int x) {
        var event = mock(PlayerInteractEvent.class);
        var block = mock(Block.class);
        when(block.getLocation()).thenReturn(new Location(inWorld, x, 64, 1));
        when(block.getWorld()).thenReturn(inWorld);
        when(event.getClickedBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(EquipmentSlot.OFF_HAND);
        when(event.getAction()).thenReturn(action);
        when(event.getItem()).thenReturn(wand);
        try (var items = mockStatic(FarmItems.class)) {
            items.when(() -> FarmItems.parseFarmId(wand, FarmItems.ITEM_TYPE_AREA_WAND)).thenReturn(id);
            listener.onWandInteract(event);
        }
        verify(event).setCancelled(true);
    }
}
