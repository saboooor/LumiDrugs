package com.drugs.growing;

import com.drugs.config.YamlFileLoader;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class CannabisPlantRegistry {
    private static final Map<String, String> plants = new ConcurrentHashMap<>();
    private static File file;
    private static boolean loaded;

    public static void init(File dataFolder) {
        file = new File(dataFolder, "cannabis_plants.yml");
        load();
    }

    private static String key(Location location) {
        return CropPosition.key(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    public static void setPlant(Location location, String strainId) {
        if (location == null || location.getWorld() == null || strainId == null) return;
        plants.put(key(location), strainId.toLowerCase(Locale.ROOT));
    }

    public static String getPlant(Location location) {
        if (location == null || location.getWorld() == null) return null;
        return plants.get(key(location));
    }

    public static void removePlant(Location location) {
        if (location == null || location.getWorld() == null) return;
        plants.remove(key(location));
    }


    public static Map<Location, String> getPlantsSnapshot() {
        Map<Location, String> snapshot = new HashMap<>();
        for (Map.Entry<String, String> entry : plants.entrySet()) {
            Location location = parseKey(entry.getKey());
            if (location != null) {
                snapshot.put(location, entry.getValue());
            }
        }
        return snapshot;
    }

    public static void save() {
        if (!loaded) return;
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, String> entry : plants.entrySet()) {
            yaml.set(entry.getKey(), entry.getValue());
        }
        try {
            YamlFileLoader.saveData(file.toPath(), yaml);
        } catch (IOException e) {
            Bukkit.getLogger().warning("[LumiDrugs] Failed to save cannabis plant registry: " + e.getMessage());
        }
    }

    public static void load() {
        if (file == null) return;
        loaded = false;
        YamlConfiguration yaml = YamlFileLoader.loadData(file);
        plants.clear();
        for (String key : yaml.getKeys(false)) {
            String value = yaml.getString(key);
            if (value != null) {
                plants.put(key, value.toLowerCase(Locale.ROOT));
            }
        }
        loaded = true;
    }


    private static Location parseKey(String key) {
        CropPosition position = CropPosition.parse(key);
        if (position == null) return null;
        World world = Bukkit.getWorld(position.worldId());
        return world == null ? null : new Location(world, position.x(), position.y(), position.z());
    }

    public static void cleanupInvalidPlants() {
        Map<String, String> snapshot = new HashMap<>(plants);
        for (String key : snapshot.keySet()) {
            Location location = parseKey(key);
            if (location == null) continue;
            if (!location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) continue;
            org.bukkit.Material type = location.getBlock().getType();
            if (type != org.bukkit.Material.FERN && type != org.bukkit.Material.LARGE_FERN) {
                plants.remove(key);
            }
        }
    }
}
