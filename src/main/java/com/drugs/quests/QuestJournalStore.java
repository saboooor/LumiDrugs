package com.drugs.quests;

import com.drugs.config.YamlFileLoader;
import com.drugs.quests.ProgressQuests.Kind;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;

import static com.drugs.quests.ProgressQuests.Kind.*;

/** Independent of transient enforcer NPCs and BeautyQuests' loaded quest instances. */
public final class QuestJournalStore {
    public record Lesson(String product, int completed, boolean awaitingCompletion) {
        public Lesson(String product, int completed) { this(product, completed, false); }
    }
    public record Contract(String product, int amount, int delivered, long deadline) {
        public Contract credit(String soldProduct, int count, long now) {
            return complete() || expired(now) || !product.equals(soldProduct) || count <= 0 ? this
                    : new Contract(product, amount, (int) Math.min(amount, (long) delivered + count), deadline);
        }
        // The deadline applies to paid deliveries, not the quest provider's acknowledgement.
        public boolean expired(long now) { return !complete() && now >= deadline; }
        public boolean complete() { return delivered >= amount; }
    }
    final Map<UUID, Lesson> lessons = new HashMap<>();
    final Map<UUID, Contract> contracts = new HashMap<>();
    private final Path file;
    private final YamlConfiguration data;
    private final Map<UUID, String> roots = new HashMap<>();
    private final Map<UUID, EnumSet<Kind>> damaged = new HashMap<>();

    public QuestJournalStore(Path file) throws IOException, InvalidConfigurationException {
        this.file = file;
        data = YamlFileLoader.readData(file);
        for (String key : data.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException ignored) {
                continue; // Leave unknown top-level fields in place.
            }
            if (roots.putIfAbsent(id, key) != null || !key.equalsIgnoreCase(id.toString())
                    || !data.isConfigurationSection(key)) {
                // A short UUID or duplicate case variant can otherwise replace a different record.
                damaged.put(id, EnumSet.allOf(Kind.class));
                lessons.remove(id);
                contracts.remove(id);
                continue;
            }
            readLesson(id, key + ".lesson");
            readContract(id, key + ".contract");
        }
    }

    private void readLesson(UUID id, String path) {
        if (!data.contains(path)) return;
        String product = product(path);
        long completed = count(path + ".completed", 0);
        Object awaiting = data.get(path + ".awaiting-completion", false);
        if (product == null || completed < 0 || completed > Integer.MAX_VALUE
                || !(awaiting instanceof Boolean ready) || (ready && completed == 0)) {
            damaged.computeIfAbsent(id, ignored -> EnumSet.noneOf(Kind.class)).add(LEARNING);
            return;
        }
        lessons.put(id, new Lesson(product, (int) completed, ready));
    }

    private void readContract(UUID id, String path) {
        if (!data.contains(path)) return;
        String product = product(path);
        long amount = count(path + ".amount", -1);
        long delivered = count(path + ".delivered", 0);
        long deadline = count(path + ".deadline", -1);
        if (product == null || amount < 1 || amount > 2304 || delivered < 0
                || delivered > amount || deadline <= 0) {
            damaged.computeIfAbsent(id, ignored -> EnumSet.noneOf(Kind.class)).add(SUPPLY);
            return;
        }
        contracts.put(id, new Contract(product, (int) amount, (int) delivered, deadline));
    }

    private String product(String path) {
        Object value = data.get(path + ".product");
        return value instanceof String text && text.matches("[a-z0-9_]{1,80}") ? text : null;
    }

    // Bukkit's getInt accepts fractional values and wraps very large numbers.
    private long count(String path, long missing) {
        Object value = data.get(path);
        if (value == null) return missing;
        return value instanceof Integer || value instanceof Long ? ((Number) value).longValue() : -1;
    }

    boolean damaged(UUID id, Kind kind) {
        var entries = damaged.get(id);
        return entries != null && entries.contains(kind);
    }

    void reportDamage(Logger logger) {
        damaged.forEach((id, kinds) -> logger.warning("Keeping invalid " + kinds + " record for " + id
                + " in " + file + ". Stop the server and repair the record to use this quest again."));
    }

    public void save() throws IOException {
        // Update owned fields only. Keep unrelated data and unreadable quests for repair.
        lessons.keySet().forEach(id -> roots.computeIfAbsent(id, UUID::toString));
        contracts.keySet().forEach(id -> roots.computeIfAbsent(id, UUID::toString));
        var rows = roots.entrySet().iterator();
        while (rows.hasNext()) {
            var row = rows.next();
            UUID id = row.getKey();
            String key = row.getValue();
            if (!damaged(id, LEARNING)) writeLesson(key + ".lesson", lessons.get(id));
            if (!damaged(id, SUPPLY)) writeContract(key + ".contract", contracts.get(id));
            var section = data.getConfigurationSection(key);
            if (section != null && section.getKeys(false).isEmpty() && !damaged.containsKey(id)) {
                data.set(key, null);
                rows.remove();
            }
        }
        YamlFileLoader.saveData(file, data);
    }

    private void writeLesson(String path, Lesson lesson) {
        if (lesson == null) {
            data.set(path, null);
            return;
        }
        data.set(path + ".product", lesson.product());
        data.set(path + ".completed", lesson.completed());
        data.set(path + ".awaiting-completion", lesson.awaitingCompletion() ? true : null);
    }

    private void writeContract(String path, Contract contract) {
        if (contract == null) {
            data.set(path, null);
            return;
        }
        data.set(path + ".product", contract.product());
        data.set(path + ".amount", contract.amount());
        data.set(path + ".delivered", contract.delivered());
        data.set(path + ".deadline", contract.deadline());
    }
}
