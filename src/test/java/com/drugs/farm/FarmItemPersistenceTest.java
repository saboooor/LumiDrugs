package com.drugs.farm;

import com.drugs.achievements.AchievementManager;
import com.drugs.config.YamlFileLoader;
import com.drugs.items.DrugItemMetadata;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FarmItemPersistenceTest {
    @TempDir Path directory;
    private final World world = mock(World.class);
    private final UUID worker = UUID.randomUUID();
    private final Villager villager = mock(Villager.class);
    private final Player player = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);
    private final ItemStack contract = mock(ItemStack.class);
    private MockedStatic<Bukkit> bukkit;
    private FarmManager manager;
    private Farm farm;

    @BeforeEach void setup() {
        UUID worldId = UUID.randomUUID();
        when(world.getUID()).thenReturn(worldId);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getItemInMainHand()).thenReturn(contract);
        when(contract.getAmount()).thenReturn(1);
        when(villager.getUniqueId()).thenReturn(worker);
        when(villager.isValid()).thenReturn(true);
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        bukkit.when(Bukkit::getLogger).thenReturn(mock(Logger.class));
        manager = new FarmManager(directory.toFile());
        farm = manager.createFarm(new Location(world, 0, 64, 0));
        manager.save();
    }

    @AfterEach void cleanup() { bukkit.close(); }

    private void redeem(Farm target) {
        var event = new PlayerInteractEntityEvent(player, villager, EquipmentSlot.HAND);
        try (var items = mockStatic(FarmItems.class); var achievements = mockStatic(AchievementManager.class)) {
            items.when(() -> FarmItems.parseFarmId(contract, FarmItems.ITEM_TYPE_CONTRACT)).thenReturn(target.getFarmId());
            new FarmControllerListener(manager).onVillagerContract(event);
        }
        assertTrue(event.isCancelled());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void contractUsedWhilePackedSurvivesPlacementAndRestart(boolean restartBeforePlacement) {
        String packedItem = FarmItems.encodeFarm(farm);
        manager.packFarm(farm);
        redeem(farm);
        verify(inventory).setItem(EquipmentSlot.HAND, null);
        assertSame(farm, manager.getByVillager(worker));
        if (restartBeforePlacement) {
            manager = new FarmManager(directory.toFile());
            manager.load();
            assertEquals(Set.of(worker), manager.getByFarmId(farm.getFarmId()).getAssignedVillagers());
        }
        bukkit.when(() -> Bukkit.getEntity(worker)).thenReturn(villager);
        var moved = FarmItems.decodeFarm(packedItem, new Location(world, 10, 64, 3));
        assertTrue(manager.restoreFarm(moved));
        assertEquals(Set.of(worker), moved.getAssignedVillagers());
        assertSame(moved, manager.getByVillager(worker));
        manager.load();
        assertSame(manager.getByController(moved.getControllerLocation()), manager.getByVillager(worker));
        assertEquals(Set.of(worker), manager.getByVillager(worker).getAssignedVillagers());
    }

    @Test void movingAWorkerWhilePackedCannotBeUndoneByTheOldItem() {
        assertTrue(manager.assignVillager(farm, worker));
        String packedItem = FarmItems.encodeFarm(farm);
        manager.packFarm(farm);
        var other = manager.createFarm(new Location(world, 20, 64, 5));
        redeem(other);
        manager.load();
        bukkit.when(() -> Bukkit.getEntity(worker)).thenReturn(villager);
        var moved = FarmItems.decodeFarm(packedItem, new Location(world, 10, 64, 3));
        assertTrue(manager.restoreFarm(moved));
        assertTrue(moved.getAssignedVillagers().isEmpty());
        assertNotNull(manager.getByVillager(worker));
        assertEquals(other.getFarmId(), manager.getByVillager(worker).getFarmId());
    }

    @Test void removedWorkerStaysRemovedEvenIfTheOldItemStillListsIt() {
        assertTrue(manager.assignVillager(farm, worker));
        String packedItem = FarmItems.encodeFarm(farm);
        manager.packFarm(farm);
        manager.unassignVillager(worker);
        manager.load();
        assertNull(manager.getByVillager(worker));
        bukkit.when(() -> Bukkit.getEntity(worker)).thenReturn(villager);
        var moved = FarmItems.decodeFarm(packedItem, new Location(world, 10, 64, 3));
        assertTrue(manager.restoreFarm(moved));
        assertTrue(moved.getAssignedVillagers().isEmpty());
        assertNull(manager.getByVillager(worker));
    }

    @Test void restoringOverAnotherControllerCannotDisplaceIt() {
        Location original = farm.getControllerLocation();
        manager.packFarm(farm);
        var other = manager.createFarm(original);
        assertNotNull(other);
        assertFalse(manager.restoreFarm(farm));
        assertSame(other, manager.getByController(original));
        assertEquals(1, manager.getFarms().size());
        manager.load();
        assertEquals(other.getFarmId(), manager.getByController(original).getFarmId());
        assertEquals(1, manager.getFarms().size());
    }

    @Test void failedSaveKeepsContractAndPreviousAssignmentUntilRetry() throws Exception {
        assertTrue(manager.assignVillager(farm, worker));
        var other = manager.createFarm(new Location(world, 20, 64, 5));
        manager.save();
        blockWrites();
        redeem(other);
        verify(inventory, never()).setItem(eq(EquipmentSlot.HAND), any());
        verify(player).sendMessage(contains("save"));
        verify(player, never()).sendMessage(contains("Villager assigned"));
        assertTrue(other.getAssignedVillagers().isEmpty());
        assertEquals(Set.of(worker), farm.getAssignedVillagers());
        assertSame(farm, manager.getByVillager(worker));
        resumeWrites();
        redeem(other);
        verify(inventory).setItem(EquipmentSlot.HAND, null);
        manager.load();
        assertEquals(other.getFarmId(), manager.getByVillager(worker).getFarmId());
        assertTrue(manager.getByFarmId(farm.getFarmId()).getAssignedVillagers().isEmpty());
    }

    @Test void failedPackingKeepsControllerPlacedWithoutDroppingACopy() throws Exception {
        var block = mock(Block.class);
        var location = farm.getControllerLocation();
        when(block.getLocation()).thenReturn(location);
        when(block.getWorld()).thenReturn(world);
        var event = new BlockBreakEvent(block, player);
        var controller = mock(ItemStack.class);
        try (var items = mockStatic(FarmItems.class)) {
            items.when(() -> FarmItems.createControllerItem(farm)).thenReturn(controller);
            blockWrites();
            var listener = new FarmControllerListener(manager);
            listener.onControllerBreak(event);
            assertTrue(event.isCancelled());
            assertSame(farm, manager.getByController(location));
            assertTrue(manager.getFarms().contains(farm));
            verify(world, never()).dropItemNaturally(any(), any());

            resumeWrites();
            var retry = new BlockBreakEvent(block, player);
            listener.onControllerBreak(retry);
            assertFalse(retry.isCancelled());
            assertFalse(retry.isDropItems());
            verify(world).dropItemNaturally(location, controller);
        }
        manager.load();
        assertNull(manager.getByController(location));
        assertNotNull(manager.getByFarmId(farm.getFarmId()));
        assertTrue(manager.getFarms().isEmpty());
    }

    @Test void serializationFailureCannotCommitAnAssignmentOrTakeTheContract() throws Exception {
        try (var files = mockStatic(YamlFileLoader.class)) {
            files.when(() -> YamlFileLoader.saveData(eq(directory.resolve("farms.yml")), any()))
                    .thenThrow(new IllegalStateException("serialization failed"));
            redeem(farm);
        }
        verify(inventory, never()).setItem(eq(EquipmentSlot.HAND), any());
        verify(player).sendMessage(contains("save"));
        assertNull(manager.getByVillager(worker));
        assertTrue(farm.getAssignedVillagers().isEmpty());
        manager.load();
        assertNull(manager.getByVillager(worker));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedPlacementKeepsItemAndLeavesNoGhostController(boolean packed) throws Exception {
        var block = mock(Block.class);
        var destination = new Location(world, 7, 64, 1);
        when(block.getLocation()).thenReturn(destination);
        var item = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        when(item.hasItemMeta()).thenReturn(true);
        when(item.getItemMeta()).thenReturn(meta);
        var placement = new BlockPlaceEvent(block, mock(BlockState.class), mock(Block.class),
                item, player, true, EquipmentSlot.HAND);
        assertTrue(manager.assignVillager(farm, worker));
        var moved = FarmItems.decodeFarm(FarmItems.encodeFarm(farm), destination);
        if (packed) manager.packFarm(farm);
        blockWrites();
        try (var items = mockStatic(FarmItems.class);
             var metadata = mockStatic(DrugItemMetadata.class);
             var achievements = mockStatic(AchievementManager.class)) {
            metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn(FarmItems.ITEM_TYPE_CONTROLLER);
            if (packed) items.when(() -> FarmItems.savedFarm(item, destination)).thenReturn(moved);
            new FarmControllerListener(manager).onControllerPlace(placement);
            assertTrue(placement.isCancelled());
            achievements.verifyNoInteractions();
        }
        assertNull(manager.getByController(destination));
        assertSame(farm, manager.getByVillager(worker));
        assertEquals(Set.of(worker), farm.getAssignedVillagers());
        assertEquals(packed, manager.getFarms().isEmpty());
        resumeWrites();
        bukkit.when(() -> Bukkit.getEntity(worker)).thenReturn(villager);
        if (packed) {
            assertTrue(manager.restoreFarm(moved));
            assertSame(moved, manager.getByVillager(worker));
        } else {
            assertNotNull(manager.createFarm(destination));
        }
        manager.load();
        assertNotNull(manager.getByController(destination));
    }

    private void blockWrites() throws IOException {
        var path = directory.resolve("farms.yml");
        Files.move(path, directory.resolve("before.yml"));
        Files.createDirectory(path);
    }

    private void resumeWrites() throws IOException {
        var path = directory.resolve("farms.yml");
        Files.delete(path);
        Files.move(directory.resolve("before.yml"), path);
    }
}
