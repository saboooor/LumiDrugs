package com.drugs.bootstrap;

import com.drugs.DrugsV2;
import com.drugs.achievements.AchievementManager;
import com.drugs.addiction.AddictionConfigLoader;
import com.drugs.addiction.AddictionListener;
import com.drugs.addiction.AddictionManager;
import com.drugs.addiction.CureProfile;
import com.drugs.addiction.CureRegistry;
import com.drugs.bong.BongConfigLoader;
import com.drugs.bong.BongListener;
import com.drugs.cartel.CartelEnforcer;
import com.drugs.drug.DrugUseListener;
import com.drugs.effects.DrugChatEffects;
import com.drugs.effects.LsdEffectManager;
import com.drugs.effects.SalviaEffectManager;
import com.drugs.effects.SensoryEffectManager;
import com.drugs.farm.Farm;
import com.drugs.farm.FarmControllerListener;
import com.drugs.farm.FarmItems;
import com.drugs.farm.FarmManager;
import com.drugs.growing.CannabisPlantListener;
import com.drugs.growing.DrugGrowing;
import com.drugs.items.DrugItemMetadata;
import com.drugs.status.DrugStatusTracker;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EventCancellationTest {
    // Use Paper's dispatch path so the tests exercise ignoreCancelled, including on real events.
    private RegisteredListener register(Listener listener, String name, Class<? extends Event> event) throws Exception {
        var method = listener.getClass().getMethod(name, event);
        var handler = method.getAnnotation(EventHandler.class);
        return new RegisteredListener(listener, EventExecutor.create(method, event),
                handler.priority(), mock(DrugsV2.class), handler.ignoreCancelled());
    }

    @Test void deniedItemDoesNotConsumeFromEitherHandAndNormalAirClicksStillWork() throws Exception {
        var player = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        var item = mock(ItemStack.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInMainHand()).thenReturn(item);
        when(item.getAmount()).thenReturn(2);
        when(item.getType()).thenReturn(mock(Material.class));
        var use = register(new DrugUseListener(), "onDrugUse", PlayerInteractEvent.class);
        var cure = register(new AddictionListener(), "onCureUse", PlayerInteractEvent.class);
        for (var hand : List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
            var denied = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, item, mock(Block.class), BlockFace.UP, hand);
            denied.setUseItemInHand(Event.Result.DENY);
            use.callEvent(denied);
            cure.callEvent(denied);
            assertEquals(Event.Result.ALLOW, denied.useInteractedBlock());
        }
        verifyNoInteractions(inventory);

        // Paper denies block interaction for clicks in air even when the held item is allowed.
        var air = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR, item, null, BlockFace.SELF);
        var profile = mock(CureProfile.class);
        try (var registry = mockStatic(CureRegistry.class); var manager = mockStatic(AddictionManager.class);
             var achievements = mockStatic(AchievementManager.class)) {
            registry.when(() -> CureRegistry.getProfileFromItem(item)).thenReturn(profile);
            manager.when(() -> AddictionManager.applyCure(player, profile)).thenReturn(true);
            use.callEvent(air);
            verify(inventory).getItem(EquipmentSlot.HAND);
            cure.callEvent(air);
            manager.verify(() -> AddictionManager.applyCure(player, profile));
            verify(item).setAmount(1);
            assertEquals(Event.Result.DENY, air.useItemInHand());
        }
    }

    @Test void deniedBlockDoesNotOpenAControllerOrSetUpADialogAction() throws Exception {
        var manager = mock(FarmManager.class);
        var block = mock(Block.class);
        var player = mock(Player.class);
        when(block.getType()).thenReturn(Material.BARREL);
        var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, block, BlockFace.UP);
        event.setUseInteractedBlock(Event.Result.DENY);
        var listener = new FarmControllerListener(manager);
        register(listener, "onInteractController", PlayerInteractEvent.class).callEvent(event);
        listener.handleDialogAction(player, "toggle");
        verifyNoInteractions(manager);
        assertEquals(Event.Result.DEFAULT, event.useItemInHand());
    }

    @Test void deniedEquipmentAndPlantInteractionsLeaveInventoriesAndBlocksUntouched() throws Exception {
        var player = mock(Player.class);
        var inventory = mock(PlayerInventory.class);
        var item = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        var block = mock(Block.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInMainHand()).thenReturn(item);
        when(item.hasItemMeta()).thenReturn(true);
        when(item.getItemMeta()).thenReturn(meta);
        when(block.getType()).thenReturn(mock(Material.class));
        var growing = mock(DrugGrowing.class, CALLS_REAL_METHODS);
        var equipment = mock(BongListener.class, CALLS_REAL_METHODS);
        var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, item, block, BlockFace.UP);
        try (var config = mockStatic(BongConfigLoader.class); var metadata = mockStatic(DrugItemMetadata.class)) {
            config.when(BongConfigLoader::isEnabled).thenReturn(true);
            metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn("bong");
            event.setUseItemInHand(Event.Result.DENY);
            growing.plant(event);
            new CannabisPlantListener(growing).plantOnFarmland(event);
            equipment.onPlace(event);
            assertEquals(Event.Result.ALLOW, event.useInteractedBlock());
            event.setUseItemInHand(Event.Result.DEFAULT);
            event.setUseInteractedBlock(Event.Result.DENY);
            equipment.onPlace(event);
            verifyNoInteractions(block, item);
            verify(player, never()).getInventory();

            var click = mock(PlayerInteractEntityEvent.class);
            var hit = mock(EntityDamageByEntityEvent.class);
            when(click.isCancelled()).thenReturn(true);
            when(hit.isCancelled()).thenReturn(true);
            register(equipment, "onUse", PlayerInteractEntityEvent.class).callEvent(click);
            register(equipment, "onPunch", EntityDamageByEntityEvent.class).callEvent(hit);
            verify(click, never()).getRightClicked();
            verify(hit, never()).getDamager();
        }
    }

    @Test void buildDeniedSeparatelyFromCancellationCannotRegisterAFarmOrForgetACrop() throws Exception {
        var manager = mock(FarmManager.class);
        var growing = mock(DrugGrowing.class);
        var player = mock(Player.class);
        var item = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        var block = mock(Block.class);
        var location = new Location(null, 10, 64, 10);
        when(block.getLocation()).thenReturn(location);
        when(item.hasItemMeta()).thenReturn(true);
        when(item.getItemMeta()).thenReturn(meta);
        when(manager.createFarm(location)).thenReturn(new Farm("test", location));
        var event = new BlockPlaceEvent(block, mock(BlockState.class), mock(Block.class), item, player, false, EquipmentSlot.HAND);
        doCallRealMethod().when(growing).replaced(event);
        var place = register(new FarmControllerListener(manager), "onControllerPlace", BlockPlaceEvent.class);
        var replace = register(growing, "replaced", BlockPlaceEvent.class);
        try (var metadata = mockStatic(DrugItemMetadata.class); var items = mockStatic(FarmItems.class);
             var achievements = mockStatic(AchievementManager.class)) {
            metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn(FarmItems.ITEM_TYPE_CONTROLLER);
            assertFalse(event.isCancelled());
            place.callEvent(event);
            replace.callEvent(event);
            verifyNoInteractions(manager);
            verify(growing, never()).forget(block);
            event.setBuild(true);
            place.callEvent(event);
            replace.callEvent(event);
            verify(manager).createFarm(location);
            verify(growing).forget(block);
        }
    }

    @ParameterizedTest
    @ValueSource(classes = {DrugStatusTracker.class, DrugChatEffects.class, LsdEffectManager.class,
            SalviaEffectManager.class, SensoryEffectManager.class, CartelEnforcer.class})
    void playerCleanupRunsOnlyAfterAnUncancelledDeath(Class<? extends Listener> type) throws Exception {
        var listener = mock(type);
        String name = type == LsdEffectManager.class || type == SalviaEffectManager.class ? "onPlayerDeath" : "onDeath";
        var registration = register(listener, name, PlayerDeathEvent.class);
        var death = mock(PlayerDeathEvent.class);
        when(death.isCancelled()).thenReturn(true, false);
        registration.callEvent(death);
        verifyNoInteractions(listener);
        // Revival plugins can still cancel at HIGHEST.
        assertEquals(EventPriority.MONITOR, registration.getPriority());
        registration.callEvent(death);
        type.getMethod(name, PlayerDeathEvent.class).invoke(verify(listener), death);
    }

    @Test void revivedVillagerKeepsItsJob() throws Exception {
        var manager = mock(FarmManager.class);
        var villager = mock(Villager.class);
        var id = UUID.randomUUID();
        when(villager.getUniqueId()).thenReturn(id);
        var death = new EntityDeathEvent(villager, mock(DamageSource.class), List.of());
        var registration = register(new FarmControllerListener(manager), "onVillagerDeath", EntityDeathEvent.class);
        death.setCancelled(true);
        registration.callEvent(death);
        verifyNoInteractions(manager);
        assertEquals(EventPriority.MONITOR, registration.getPriority());
        death.setCancelled(false);
        registration.callEvent(death);
        verify(manager).unassignVillager(id);
    }

    @Test void cancelledSleepAndConsumptionLeavePlayerStateAlone() throws Exception {
        Player player = mock(Player.class);
        var listener = new AddictionListener();
        var sleep = new PlayerBedEnterEvent(player, mock(Block.class), PlayerBedEnterEvent.BedEnterResult.OK);
        var bucket = mock(ItemStack.class);
        when(bucket.getType()).thenReturn(Material.MILK_BUCKET);
        var drink = mock(PlayerItemConsumeEvent.class);
        when(drink.getPlayer()).thenReturn(player);
        when(drink.getItem()).thenReturn(bucket);
        var enterBed = register(listener, "onSleepCure", PlayerBedEnterEvent.class);
        var consume = register(listener, "onMilkConsume", PlayerItemConsumeEvent.class);
        try (var config = mockStatic(AddictionConfigLoader.class); var manager = mockStatic(AddictionManager.class)) {
            sleep.setCancelled(true);
            when(drink.isCancelled()).thenReturn(true);
            enterBed.callEvent(sleep);
            consume.callEvent(drink);
            config.verifyNoInteractions();
            manager.verifyNoInteractions();
            sleep.setCancelled(false);
            when(drink.isCancelled()).thenReturn(false);
            enterBed.callEvent(sleep);
            consume.callEvent(drink);
            config.verify(() -> AddictionConfigLoader.getCureProfile("sleep"));
            manager.verify(() -> AddictionManager.handleMilkConsumed(player));
        }
    }
}
