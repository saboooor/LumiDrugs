package com.drugs.bong;

import com.drugs.config.MechanicsConfig;
import com.drugs.config.YamlFileLoader;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BongRegistry {

    public static class BongData {
        private final UUID worldId;
        private final int x;
        private final int y;
        private final int z;
        private final float yaw;
        private final List<UUID> displayIds;
        private UUID interactionId;
        private int durability;

        public BongData(Location anchor, float yaw, List<UUID> displayIds, UUID interactionId, int durability) {
            this(anchor.getWorld().getUID(), anchor.getBlockX(), anchor.getBlockY(), anchor.getBlockZ(),
                    yaw, displayIds, interactionId, durability);
        }

        private BongData(UUID worldId, int x, int y, int z, float yaw, List<UUID> displayIds,
                         UUID interactionId, int durability) {
            this.worldId = worldId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.displayIds = displayIds == null ? new ArrayList<>() : new ArrayList<>(displayIds);
            this.interactionId = interactionId;
            this.durability = Math.max(0, durability);
        }

        public Location getAnchor() {
            World world = Bukkit.getWorld(worldId);
            if (world == null) return null;
            return new Location(world, x, y, z);
        }

        Location getLoadedAnchor() {
            Location anchor = getAnchor();
            // The block data can be ready before the persisted displays and hitbox.
            if (anchor == null || !anchor.getWorld().isChunkLoaded(x >> 4, z >> 4)) return null;
            return anchor.getChunk().isEntitiesLoaded() ? anchor : null;
        }

        public int getDurability() {
            return durability;
        }

        public void setDurability(int durability) {
            this.durability = Math.max(0, durability);
        }

        public boolean hasEntity(UUID entityId) {
            if (entityId == null) return false;
            return entityId.equals(interactionId) || displayIds.contains(entityId);
        }
    }

    private static final Map<String, BongData> bongs = new ConcurrentHashMap<>();
    private static File file;
    private static boolean loaded;

    private BongRegistry() {}

    public static void init(File dataFolder) {
        file = new File(dataFolder, "bongs.yml");
        load();
    }

    public static void put(Location location, BongData data) {
        if (location == null || data == null || location.getWorld() == null) return;
        bongs.put(key(location), data);
    }

    public static BongData get(Location location) {
        if (location == null || location.getWorld() == null) return null;
        return bongs.get(key(location));
    }

    public static BongData findByInteraction(UUID interactionId) {
        if (interactionId == null) return null;
        for (BongData data : bongs.values()) {
            if (interactionId.equals(data.interactionId)) return data;
        }
        return null;
    }

    public static BongData findByEntity(UUID entityId) {
        if (entityId == null) return null;
        for (BongData data : bongs.values()) {
            if (data.hasEntity(entityId)) return data;
        }
        return null;
    }


    public static Map<String, BongData> getSnapshot() {
        return new HashMap<>(bongs);
    }

    public static void remove(Location location) {
        BongData data = get(location);
        if (data != null) {
            for (UUID displayId : data.displayIds) {
                removeEntity(displayId);
            }
            removeEntity(data.interactionId);
            bongs.remove(key(location));
        }
    }

    public static void save() {
        if (!loaded) return;
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, BongData> entry : bongs.entrySet()) {
            String base = entry.getKey();
            BongData data = entry.getValue();
            yaml.set(base + ".world", data.worldId.toString());
            yaml.set(base + ".x", data.x);
            yaml.set(base + ".y", data.y);
            yaml.set(base + ".z", data.z);
            yaml.set(base + ".yaw", data.yaw);
            yaml.set(base + ".displays", data.displayIds.stream().map(UUID::toString).toList());
            yaml.set(base + ".interaction", data.interactionId == null ? null : data.interactionId.toString());
            yaml.set(base + ".durability", data.durability);
        }
        try {
            YamlFileLoader.saveData(file.toPath(), yaml);
        } catch (IOException e) {
            Bukkit.getLogger().warning("[LumiDrugs] Failed to save bong registry: " + e.getMessage());
        }
    }

    public static void load() {
        if (file == null) return;
        loaded = false;
        YamlConfiguration yaml = YamlFileLoader.loadData(file);
        bongs.clear();
        for (String node : yaml.getKeys(false)) {
            UUID worldId = parseUuid(yaml.getString(node + ".world"));
            if (worldId == null) continue;

            int x = yaml.getInt(node + ".x");
            int y = yaml.getInt(node + ".y");
            int z = yaml.getInt(node + ".z");
            float yaw = (float) yaml.getDouble(node + ".yaw", 0.0);

            List<UUID> displays = new ArrayList<>();
            for (String display : yaml.getStringList(node + ".displays")) {
                UUID parsed = parseUuid(display);
                if (parsed != null) {
                    displays.add(parsed);
                }
            }
            UUID interaction = parseUuid(yaml.getString(node + ".interaction"));
            int durability = Math.max(0, yaml.getInt(node + ".durability", MechanicsConfig.getBongDurabilityUses()));

            // Worlds can load after the plugin. Keep the record until its entities load.
            bongs.put(key(worldId, x, y, z), new BongData(worldId, x, y, z, yaw, displays, interaction, durability));
        }
        loaded = true;
    }

    public static void respawnMissing(BongListener listener) {
        for (BongData data : new ArrayList<>(bongs.values())) {
            Location anchor = data.getLoadedAnchor();
            if (anchor == null) continue;
            restore(data, anchor, listener);
        }
    }

    public static void restoreChunk(org.bukkit.Chunk chunk, BongListener listener) {
        World world = chunk.getWorld();
        for (BongData data : new ArrayList<>(bongs.values())) {
            if (!data.worldId.equals(world.getUID()) || (data.x >> 4) != chunk.getX() || (data.z >> 4) != chunk.getZ()) continue;
            restore(data, new Location(world, data.x, data.y, data.z), listener);
        }
    }

    private static void restore(BongData data, Location anchor, BongListener listener) {
        if (getEntity(data.interactionId) != null && !data.displayIds.isEmpty()
                && data.displayIds.stream().allMatch(id -> getEntity(id) != null)) return;
        // spawnOrReplace also removes orphaned entities for this anchor.
        listener.spawnOrReplace(anchor, data.yaw, data.getDurability());
    }

    private static Entity getEntity(UUID id) {
        if (id == null) return null;
        return Bukkit.getEntity(id);
    }

    private static void removeEntity(UUID id) {
        Entity entity = getEntity(id);
        if (entity != null) entity.remove();
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) return null;
        try { return UUID.fromString(value); } catch (IllegalArgumentException ignored) { return null; }
    }

    private static String key(Location location) {
        return key(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private static String key(UUID worldId, int x, int y, int z) {
        return worldId + ":" + x + ":" + y + ":" + z;
    }
}
