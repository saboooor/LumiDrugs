package com.drugs.quests;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class QuestJournalStoreTest {
    @TempDir Path folder;
    @Test void reconnectAndRestartPreserveBothQuestsAndTheOriginalDeadline() throws Exception {
        Path file = folder.resolve("journal.yml");
        var store = new QuestJournalStore(file);
        var player = UUID.randomUUID();
        var lesson = new QuestJournalStore.Lesson("vape", 3);
        var contract = new QuestJournalStore.Contract("joint", 16, 4, 123456789L);
        store.lessons.put(player, lesson); store.contracts.put(player, contract); store.save();
        var loaded = new QuestJournalStore(file);
        assertEquals(lesson, loaded.lessons.get(player));
        assertEquals(contract, loaded.contracts.get(player));
        loaded.lessons.remove(player); loaded.save();
        assertFalse(new QuestJournalStore(file).lessons.containsKey(player));
        assertEquals(contract, new QuestJournalStore(file).contracts.get(player));
    }
    @Test void contractsCreditOnlyMatchingSalesBeforeDeadlineAndClampOverdelivery() {
        var contract = new QuestJournalStore.Contract("vape", 16, 3, 1000);
        assertEquals(contract, contract.credit("joint", 9, 500));
        assertEquals(contract, contract.credit("vape", 9, 1000));
        assertEquals(contract, contract.credit("vape", -1, 500));
        assertEquals(7, contract.credit("vape", 4, 500).delivered());
        assertTrue(contract.credit("vape", Integer.MAX_VALUE, 500).complete());
        assertEquals(16, contract.credit("vape", Integer.MAX_VALUE, 500).delivered());
    }
    @Test void malformedDataIsNotSilentlyOverwritten() throws Exception {
        Path file = folder.resolve("journal.yml");
        Files.writeString(file, "broken: [\n");
        assertThrows(org.bukkit.configuration.InvalidConfigurationException.class, () -> new QuestJournalStore(file));
        assertEquals("broken: [\n", Files.readString(file));
    }

    @Test void malformedUtf8NeverBecomesAnEmptyJournal() throws Exception {
        var file = folder.resolve("journal.yml");
        byte[] bytes = (UUID.randomUUID()+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        bytes[0] = '#';
        bytes[1] = (byte) 0xff;
        Files.write(file, bytes);
        assertThrows(java.io.IOException.class, () -> new QuestJournalStore(file));
        assertArrayEquals(bytes,Files.readAllBytes(file));
    }

    @Test void aJournalBehindALinkIsUpdatedWithoutReplacingTheLink() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.getFileStore(folder).supportsFileAttributeView("posix"));
        Path target = Files.writeString(folder.resolve("real.yml"),"{}\n");
        Path link = Files.createSymbolicLink(folder.resolve("journal.yml"),target.getFileName());
        var store = new QuestJournalStore(link);
        var player = UUID.randomUUID();
        var lesson = new QuestJournalStore.Lesson("test", 7);
        store.lessons.put(player,lesson);
        store.save();
        assertTrue(Files.isSymbolicLink(link));
        assertEquals(lesson,new QuestJournalStore(target).lessons.get(player));
        Files.delete(target);
        assertThrows(java.io.IOException.class, () -> new QuestJournalStore(link));
        assertThrows(java.io.IOException.class,store::save);
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.notExists(target));
    }

    @Test void unsupportedFieldsAndDamagedRowsSurviveOrdinaryPlayerChanges() throws Exception {
        var player = UUID.randomUUID();
        var other = UUID.randomUUID();
        String name = player.toString().toUpperCase(java.util.Locale.ROOT);
        var file = Files.writeString(folder.resolve("journal.yml"), """
                format: 2
                other-data:
                  players: [one, two]
                %s:
                  display: "preserve 🗺"
                  lesson: {product: mint, completed: 2, badge: 9}
                  contract: {product: mint, amount: 3, delivered: 99, deadline: 23}
                %s:
                  lesson: "custom extension"
                  contract: {product: mint, amount: 8, delivered: 2, deadline: 200}
                """.formatted(name, other));
        var store = new QuestJournalStore(file);
        assertFalse(store.contracts.containsKey(player));
        assertEquals(2, store.lessons.get(player).completed());
        assertFalse(store.lessons.containsKey(other));
        assertEquals(2, store.contracts.get(other).delivered());
        store.contracts.remove(other);
        store.lessons.put(player, new QuestJournalStore.Lesson("mint", 3));
        store.save();
        var yaml = com.drugs.config.YamlFileLoader.read(file);
        assertEquals(2, yaml.getInt("format"));
        assertEquals(java.util.List.of("one", "two"), yaml.getStringList("other-data.players"));
        assertEquals("preserve 🗺", yaml.getString(name + ".display"));
        assertEquals(9, yaml.getInt(name + ".lesson.badge"));
        assertEquals(3, yaml.getInt(name + ".lesson.completed"));
        assertEquals(99, yaml.getInt(name + ".contract.delivered"));
        assertEquals("custom extension", yaml.getString(other + ".lesson"));
        assertFalse(yaml.contains(other + ".contract"));
        assertFalse(new QuestJournalStore(file).contracts.containsKey(player));
    }

    @Test void invalidNumbersCannotWrapTruncateOrAwardCredit() throws Exception {
        var file = folder.resolve("journal.yml");
        UUID player = UUID.randomUUID();
        for (String invalid : java.util.List.of(
                "amount: 4294967300, deadline: 20",
                "amount: 10, delivered: 1.5, deadline: 20",
                "amount: 10, delivered: -2, deadline: 20",
                "amount: 10, delivered: '2', deadline: 20",
                "amount: 10, delivered: 9",
                "amount: 10, deadline: -1",
                "amount: 10, deadline: 0.25")) {
            var raw = player + ":\n  contract: {product: test, " + invalid + "}\n";
            Files.writeString(file, raw);
            var store = new QuestJournalStore(file);
            assertTrue(store.contracts.isEmpty(), invalid);
            store.save();
            assertEquals("test", com.drugs.config.YamlFileLoader.read(file).getString(player + ".contract.product"));
        }
    }

    @Test void missingOptionalCountersStartAtZeroAndRemovedEntriesStayRemoved() throws Exception {
        var player = UUID.randomUUID();
        var file = folder.resolve("journal.yml");
        Files.writeString(file, player + ":\n  lesson: {product: mint}\n  contract: {product: lime, amount: 9, deadline: 42}\n");
        var store = new QuestJournalStore(file);
        assertEquals(0, store.lessons.get(player).completed());
        assertEquals(0, store.contracts.get(player).delivered());
        store.lessons.remove(player);
        store.save();
        assertFalse(new QuestJournalStore(file).lessons.containsKey(player));
        store.contracts.remove(player);
        store.save();
        assertTrue(com.drugs.config.YamlFileLoader.read(file).getKeys(false).isEmpty());
    }

    @Test void duplicateUuidSpellingsNeverMergeOrDeleteEitherRecord() throws Exception {
        var id = UUID.fromString("aabbccdd-0000-1111-2222-000000000001");
        String upper = id.toString().toUpperCase(java.util.Locale.ROOT);
        var file = Files.writeString(folder.resolve("journal.yml"),
                id + ":\n  lesson: {product: mint}\n" + upper + ":\n  lesson: {product: lime}\n");
        var store = new QuestJournalStore(file);
        assertTrue(store.lessons.isEmpty());
        assertTrue(store.damaged(id, ProgressQuests.Kind.LEARNING));
        store.save();
        var saved = com.drugs.config.YamlFileLoader.read(file);
        assertEquals("mint", saved.getString(id + ".lesson.product"));
        assertEquals("lime", saved.getString(upper + ".lesson.product"));
    }

    @Test void aRepairAndReloadMakesOnlyTheCorrectedSlotUsableAgain() throws Exception {
        var id = UUID.randomUUID();
        var file = Files.writeString(folder.resolve("journal.yml"),
                id + ":\n  lesson: {product: mint, completed: bad}\n  contract: {product: lime, amount: 0}\n");
        var store = new QuestJournalStore(file);
        assertTrue(store.damaged(id, ProgressQuests.Kind.LEARNING));
        assertTrue(store.damaged(id, ProgressQuests.Kind.SUPPLY));
        store.save();
        Files.writeString(file, Files.readString(file).replace("completed: bad", "completed: 0"));
        store = new QuestJournalStore(file);
        assertFalse(store.damaged(id, ProgressQuests.Kind.LEARNING));
        assertTrue(store.damaged(id, ProgressQuests.Kind.SUPPLY));
        assertEquals(new QuestJournalStore.Lesson("mint", 0), store.lessons.get(id));
    }
}
