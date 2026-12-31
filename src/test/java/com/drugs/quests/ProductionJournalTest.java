package com.drugs.quests;

import com.drugs.DrugsV2;
import com.drugs.cartel.CartelDealer;
import com.drugs.drug.DrugRegistry;
import com.drugs.items.DrugItemMetadata;
import com.drugs.ui.DialogView;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static com.drugs.quests.ProgressQuests.Kind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionJournalTest {
    @TempDir Path folder;
    private DrugsV2 plugin;
    private Player player;
    private CartelDealer dealer;
    private ProgressQuests bridge;
    private ProductionJournal journal;
    private BukkitScheduler scheduler;
    private Runnable tick;
    private MockedStatic<DrugRegistry> registry;
    private MockedStatic<DrugItemMetadata> metadata;
    @BeforeEach void setup() throws Exception {
        registry = mockStatic(DrugRegistry.class);
        registry.when(DrugRegistry::getRegisteredDrugNames).thenReturn(Set.of("vape", "joint"));
        metadata = mockStatic(DrugItemMetadata.class);
        plugin = mock(DrugsV2.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        var server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        scheduler = mock(BukkitScheduler.class);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), eq(20L), eq(20L))).thenAnswer(call -> {
            tick = call.getArgument(1); return mock(BukkitTask.class);
        });
        player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission(anyString())).thenReturn(true);
        doReturn(List.of(player)).when(server).getOnlinePlayers();
        var inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getContents()).thenReturn(new ItemStack[0]);
        dealer = mock(CartelDealer.class);
        when(dealer.contractProducts()).thenReturn(List.of("joint"));
        when(dealer.contractsEnabled()).thenReturn(true);
        when(dealer.contractAmount()).thenReturn(16);
        when(dealer.contractHours()).thenReturn(24);
        bridge = mock(ProgressQuests.class);
        when(bridge.begin(player, LEARNING)).thenReturn(true);
        when(bridge.begin(player, SUPPLY)).thenReturn(true);
        when(bridge.finish(eq(player), any())).thenReturn(true);
        journal = new ProductionJournal(plugin, dealer, bridge);
    }
    @AfterEach void cleanup() { metadata.close(); registry.close(); }
    private QuestJournalStore saved() throws Exception { return new QuestJournalStore(folder.resolve("production-journal.yml")); }
    private ItemStack item(String type) {
        ItemStack item = mock(ItemStack.class);
        ItemMeta meta = mock(ItemMeta.class);
        when(item.getAmount()).thenReturn(1); when(item.hasItemMeta()).thenReturn(true); when(item.getItemMeta()).thenReturn(meta);
        metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn(type);
        return item;
    }
    @Test void learningPersistsSkipsOwnedIntermediatesAndCompletesWithoutTakingItems() throws Exception {
        journal.learn(player, "vape");
        assertEquals(0, saved().lessons.get(player.getUniqueId()).completed());
        ItemStack liquid = item("vape_liquid");
        when(player.getInventory().getContents()).thenReturn(new ItemStack[]{liquid});
        tick.run();
        assertEquals(4, saved().lessons.get(player.getUniqueId()).completed());
        journal.shutdown();
        journal = new ProductionJournal(plugin, dealer, bridge);
        when(player.getInventory().getContents()).thenReturn(new ItemStack[0]);
        tick.run();
        assertEquals(4, saved().lessons.get(player.getUniqueId()).completed());
        ItemStack vape = item("vape");
        when(player.getInventory().getContents()).thenReturn(new ItemStack[]{vape});
        tick.run();
        assertFalse(saved().lessons.containsKey(player.getUniqueId()));
        verify(bridge).finish(player, LEARNING);
        verify(liquid, never()).setAmount(anyInt()); verify(vape, never()).setAmount(anyInt());
    }
    @Test void duplicatesAndWrongProductCannotReplaceAContractOrAdvanceIt() throws Exception {
        journal.accept(player, "joint");
        var original = saved().contracts.get(player.getUniqueId());
        journal.accept(player, "joint");
        assertEquals(original, saved().contracts.get(player.getUniqueId()));
        journal.sold(player, "vape", 20);
        assertEquals(original, saved().contracts.get(player.getUniqueId()));
        journal.sold(player, "joint", 5);
        assertEquals(5, saved().contracts.get(player.getUniqueId()).delivered());
        journal.sold(player, "joint", 20);
        assertFalse(saved().contracts.containsKey(player.getUniqueId()));
        verify(bridge).finish(player, SUPPLY);
    }
    @Test void cancellationAndExpiredOfflineContractsDoNotAffectTheOtherQuest() throws Exception {
        journal.learn(player, "vape"); journal.accept(player, "joint");
        journal.externalEnd(player.getUniqueId(), LEARNING);
        assertFalse(saved().lessons.containsKey(player.getUniqueId()));
        assertTrue(saved().contracts.containsKey(player.getUniqueId()));
        journal.shutdown();
        var disk = saved(); var contract = disk.contracts.get(player.getUniqueId());
        disk.contracts.put(player.getUniqueId(), new QuestJournalStore.Contract(contract.product(), contract.amount(), 3, 1)); disk.save();
        journal = new ProductionJournal(plugin, dealer, bridge);
        tick.run();
        assertFalse(saved().contracts.containsKey(player.getUniqueId()));
        verify(bridge).cancel(player, SUPPLY);
        verify(bridge, never()).finish(player, SUPPLY);
    }
    @Test void missingPermissionsOrQuestLimitsCannotCreateProgress() throws Exception {
        when(player.hasPermission("drugs.quests")).thenReturn(false);
        journal.learn(player, "vape"); journal.accept(player, "joint");
        assertTrue(saved().lessons.isEmpty()); assertTrue(saved().contracts.isEmpty());
        when(player.hasPermission("drugs.quests")).thenReturn(true);
        when(bridge.unavailable(player, LEARNING)).thenReturn("Quest limit reached");
        when(bridge.begin(player, SUPPLY)).thenReturn(false);
        journal.learn(player, "vape"); journal.accept(player, "joint");
        assertTrue(saved().lessons.isEmpty()); assertTrue(saved().contracts.isEmpty());
    }

    @Test void paidOnTimeSurvivesTheDeadlineWhileTheQuestProviderIsDown() throws Exception {
        UUID id = player.getUniqueId();
        journal.accept(player, "joint");
        when(bridge.begin(player, SUPPLY)).thenReturn(false);
        journal.sold(player, "joint", 16);
        journal.shutdown();
        var disk = saved();
        assertTrue(disk.contracts.get(id).complete());
        disk.contracts.put(id, new QuestJournalStore.Contract("joint", 16, 16, 1L));
        disk.save();

        journal = new ProductionJournal(plugin, dealer, bridge);
        tick.run();
        journal.open(player);
        journal.sold(player, "joint", 2);
        assertTrue(journal.hasProgress(id, SUPPLY));
        verify(bridge, never()).cancel(player, SUPPLY);
        verify(bridge, never()).finish(player, SUPPLY);

        when(bridge.begin(player, SUPPLY)).thenReturn(true);
        tick.run();
        tick.run();
        verify(bridge).finish(player, SUPPLY);
        assertFalse(saved().contracts.containsKey(id));
    }

    @Test void aDeferredLessonKeepsItsFinalMilestoneWhenTheInventoryChanges() throws Exception {
        journal.learn(player, "vape");
        when(bridge.finish(player, LEARNING)).thenReturn(false);
        ItemStack last = item("vape");
        when(player.getInventory().getContents()).thenReturn(new ItemStack[]{last});
        tick.run();
        journal.shutdown();
        assertEquals(ProductionPlan.forProduct("vape").size(), saved().lessons.get(player.getUniqueId()).completed());
        when(player.getInventory().getContents()).thenReturn(new ItemStack[0]);
        when(bridge.finish(player, LEARNING)).thenReturn(true);
        journal = new ProductionJournal(plugin, dealer, bridge);
        tick.run();
        assertTrue(saved().lessons.isEmpty());
        verify(bridge, times(2)).finish(player, LEARNING);
    }

    @Test void unwritableJournalRefusesNewQuestsBeforeStartingTheBridge() throws Exception {
        var file = Files.createDirectory(folder.resolve("production-journal.yml"));
        journal.accept(player, "joint");
        journal.learn(player, "vape");
        verify(bridge, never()).begin(any(), any());
        assertFalse(journal.hasProgress(player.getUniqueId(), LEARNING));
        assertFalse(journal.hasProgress(player.getUniqueId(), SUPPLY));
        Files.delete(file);
        journal.accept(player, "joint");
        assertTrue(saved().contracts.containsKey(player.getUniqueId()));
    }

    @Test void paidProgressRetriesAfterDiskRecoveryEvenWithoutAnotherSale() throws Exception {
        journal.accept(player, "joint");
        var file = folder.resolve("production-journal.yml");
        var before = Files.move(file, folder.resolve("old.yml"));
        Files.createDirectory(file);
        journal.sold(player, "joint", 9);
        Files.delete(file);
        Files.move(before, file);
        for (int i = 0; i < 10; i++) tick.run();
        assertEquals(9, saved().contracts.get(player.getUniqueId()).delivered());
        verify(bridge, never()).finish(player, SUPPLY);
    }

    @Test void aFinalDeliveryWaitsForDurableProgressBeforeCompleting() throws Exception {
        journal.accept(player, "joint");
        var file = folder.resolve("production-journal.yml");
        var before = Files.move(file, folder.resolve("old.yml"));
        Files.createDirectory(file);
        journal.sold(player, "joint", 16);
        tick.run();
        verify(bridge, never()).finish(player, SUPPLY);
        Files.delete(file);
        Files.move(before, file);
        when(bridge.finish(player, SUPPLY)).thenAnswer(call -> {
            assertTrue(saved().contracts.get(player.getUniqueId()).complete());
            return true;
        });
        for (int i = 0; i < 12; i++) tick.run();
        verify(bridge).finish(player, SUPPLY);
        assertTrue(saved().contracts.isEmpty());
    }

    @Test void aCompletionCallbackCannotRemoveASuccessorContract() throws Exception {
        journal.accept(player, "joint");
        when(bridge.finish(player, SUPPLY)).thenAnswer(call -> {
            journal.externalEnd(player.getUniqueId(), SUPPLY);
            journal.accept(player, "joint");
            return true;
        });
        journal.sold(player, "joint", 16);
        assertTrue(journal.hasProgress(player.getUniqueId(), SUPPLY));
        assertEquals(0, saved().contracts.get(player.getUniqueId()).delivered());
    }

    @Test void completedObjectivesDoNotAskPlayersToRepeatAStageOrSellMore() throws Exception {
        journal.learn(player, "vape");
        journal.accept(player, "joint");
        when(bridge.finish(eq(player), any())).thenReturn(false);
        var last = item("vape");
        when(player.getInventory().getContents()).thenReturn(new ItemStack[]{last});
        journal.sold(player, "joint", 16);
        tick.run();
        clearInvocations(plugin, bridge);
        tick.run();
        journal.open(player);

        var view = ArgumentCaptor.forClass(DialogView.MultiActionDialog.class);
        verify(plugin).showDialog(eq(player), view.capture());
        var text = view.getValue().getBase().body().getFirst().contents().toPlainText();
        assertTrue(text.contains("All steps complete"));
        assertTrue(text.contains("All items delivered"));
        assertFalse(text.contains("minutes left"));
        assertFalse(text.contains("Next:"));
        assertFalse(view.getValue().actions().stream().anyMatch(action -> action.action().command().contains("recipe")));
        verify(bridge).begin(player, SUPPLY);
        verify(bridge).begin(player, LEARNING);
        verify(bridge, never()).describe(any(), any(), anyString());
    }

    @Test void cancellingDuringAnObjectiveUpdateCannotRecreateTheLesson() throws Exception {
        journal.learn(player, "vape");
        var next = item("vape_liquid");
        when(player.getInventory().getContents()).thenReturn(new ItemStack[]{next});
        when(bridge.begin(player, LEARNING)).thenAnswer(call -> {
            journal.externalEnd(player.getUniqueId(), LEARNING);
            return true;
        });
        tick.run();
        assertFalse(journal.hasProgress(player.getUniqueId(), LEARNING));
        assertTrue(saved().lessons.isEmpty());
    }

    @Test void rejectedQuestStartCleansUpTheStagedRecord() throws Exception {
        when(bridge.begin(player, SUPPLY)).thenAnswer(call -> {
            assertTrue(saved().contracts.containsKey(player.getUniqueId()));
            return false;
        });
        journal.accept(player, "joint");
        assertTrue(saved().contracts.isEmpty());
        assertFalse(journal.hasProgress(player.getUniqueId(), SUPPLY));
    }

    @Test void damagedSupplyRecordIsProtectedWhileTheLessonStillWorks() throws Exception {
        var id = player.getUniqueId();
        journal.shutdown();
        var file = Files.writeString(folder.resolve("production-journal.yml"),
                id + ":\n  contract: {product: joint, amount: 5, delivered: 8, deadline: 1}\n");
        journal = new ProductionJournal(plugin, dealer, bridge);
        journal.accept(player, "joint");
        journal.abandon(player, SUPPLY);
        journal.sold(player, "joint", 99);
        journal.learn(player, "vape");
        tick.run();
        verify(bridge, never()).begin(player, SUPPLY);
        verify(bridge, never()).cancel(player, SUPPLY);
        verify(bridge, never()).finish(player, SUPPLY);
        assertTrue(journal.hasProgress(id, SUPPLY));
        assertTrue(journal.hasProgress(id, LEARNING));
        journal.shutdown();
        var yaml = com.drugs.config.YamlFileLoader.read(file);
        assertEquals(8, yaml.getInt(id + ".contract.delivered"));
        assertEquals("vape", yaml.getString(id + ".lesson.product"));
    }

    @Test void anOldStepCountAloneCannotFinishAShortenedPlan() throws Exception {
        var id = player.getUniqueId();
        journal.shutdown();
        var disk = saved();
        int count = ProductionPlan.forProduct("vape").size();
        disk.lessons.put(id, new QuestJournalStore.Lesson("vape", count));
        disk.save();
        journal = new ProductionJournal(plugin, dealer, bridge);
        tick.run();
        verify(bridge, never()).finish(player, LEARNING);
        assertTrue(journal.hasProgress(id, LEARNING));
        var last = item("vape");
        when(player.getInventory().getContents()).thenReturn(new ItemStack[]{last});
        tick.run();
        verify(bridge).finish(player, LEARNING);
        assertFalse(journal.hasProgress(id, LEARNING));
    }

    @Test void retryAlsoPersistsCompletionCleanupWhenTheProviderCallbackInterruptsSaving() throws Exception {
        var file = folder.resolve("production-journal.yml");
        var original = folder.resolve("before.yml");
        journal.accept(player, "joint");
        when(bridge.finish(player, SUPPLY)).thenAnswer(call -> {
            Files.move(file, original);
            Files.createDirectory(file);
            journal.externalEnd(player.getUniqueId(), SUPPLY);
            return true;
        });
        journal.sold(player, "joint", 16);
        assertFalse(journal.hasProgress(player.getUniqueId(), SUPPLY));
        Files.delete(file);
        Files.move(original, file);
        when(player.isOnline()).thenReturn(false);
        for (int i = 0; i < 10; i++) tick.run();
        assertTrue(saved().contracts.isEmpty());
        verify(bridge).finish(player, SUPPLY);
    }

    @Test void retiredJournalCallbacksCannotWriteOverAReplacement() throws Exception {
        journal.learn(player, "vape");
        var retired = journal;
        var delayedTick = tick;
        retired.shutdown();
        journal = new ProductionJournal(plugin, dealer, bridge);
        journal.accept(player, "joint");
        journal.sold(player, "joint", 3);
        var file = folder.resolve("production-journal.yml");
        var expected = Files.readString(file);

        retired.externalEnd(player.getUniqueId(), LEARNING);
        retired.accept(player, "joint");
        retired.sold(player, "joint", 7);
        delayedTick.run();
        retired.shutdown();
        assertEquals(expected, Files.readString(file));
        assertEquals(3, saved().contracts.get(player.getUniqueId()).delivered());
    }
}
