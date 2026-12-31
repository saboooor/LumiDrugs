package com.drugs.farm;

import com.drugs.config.YamlFileLoader;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FarmManager {
    private final Map<String, Farm> farmsById = new ConcurrentHashMap<>();
    private final Map<String, String> farmByController = new ConcurrentHashMap<>();
    private final Map<UUID, String> farmByVillager = new ConcurrentHashMap<>();
    private final java.util.Set<String> packed = ConcurrentHashMap.newKeySet();
    private final File file;
    private boolean loadFailed;

    public FarmManager(File dataFolder) {
        this.file = new File(dataFolder, "farms.yml");
    }

    public Farm createFarm(Location controller) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        Farm farm = new Farm(id, controller);
        farmsById.put(id, farm);
        farmByController.put(farm.controllerKey(), id);
        return farm;
    }

    public void packFarm(Farm farm) {
        farmByController.remove(farm.controllerKey());
        packed.add(farm.getFarmId());
        save();
    }

    public boolean restoreFarm(Farm farm) {
        String id = farm.getFarmId();
        if (farmsById.containsKey(id) && !packed.contains(id)) return false;
        Farm old = farmsById.get(id);
        if (old != null) {
            for (UUID worker : old.getAssignedVillagers()) farmByVillager.remove(worker, id);
            // Assignments may have changed while the controller was packed.
            farm.getAssignedVillagers().retainAll(old.getAssignedVillagers());
        }
        farm.getAssignedVillagers().removeIf(worker -> farmByVillager.containsKey(worker)
                && !id.equals(farmByVillager.get(worker)));
        // Placement deliberately drops links to workers that cannot currently be found.
        farm.getAssignedVillagers().removeIf(worker -> {
            Entity entity = Bukkit.getEntity(worker);
            return !(entity instanceof Villager villager) || !villager.isValid() || villager.isDead();
        });
        farmsById.put(id, farm);
        packed.remove(id);
        farmByController.put(farm.controllerKey(), id);
        for (UUID worker : farm.getAssignedVillagers()) farmByVillager.put(worker, id);
        refreshVillagerPersistence(farm);
        save();
        return true;
    }

    public Farm getByController(Location location) {
        if (location == null || location.getWorld() == null) return null;
        String key = FarmLocation.key(location.getWorld().getUID(), location);
        String id = key == null ? null : farmByController.get(key);
        return id == null ? null : farmsById.get(id);
    }

    public Collection<Farm> getFarms() {
        return farmsById.values().stream()
                .filter(farm -> !packed.contains(farm.getFarmId()) && farm.isControllerAvailable())
                .toList();
    }

    public Farm getByVillager(UUID uuid) {
        String farmId = farmByVillager.get(uuid);
        return farmId == null ? null : farmsById.get(farmId);
    }

    public boolean assignVillager(Farm farm, UUID villagerId) {
        if (farm.getAssignedVillagers().size() >= Farm.MAX_WORKERS && !farm.getAssignedVillagers().contains(villagerId)) {
            return false;
        }

        Farm existing = getByVillager(villagerId);
        if (existing != null && existing != farm) {
            existing.getAssignedVillagers().remove(villagerId);
        }
        farmByVillager.put(villagerId, farm.getFarmId());
        boolean assigned = farm.getAssignedVillagers().add(villagerId);
        Entity entity = Bukkit.getEntity(villagerId);
        if (entity instanceof Villager villager && villager.isValid() && !villager.isDead()) {
            villager.setProfession(Villager.Profession.FARMER);
            villager.setPersistent(true);
            villager.setRemoveWhenFarAway(false);
        }
        return assigned;
    }

    public void unassignVillager(UUID villagerId) {
        String farmId = farmByVillager.remove(villagerId);
        if (farmId == null) {
            return;
        }
        Farm farm = farmsById.get(farmId);
        if (farm != null) {
            farm.getAssignedVillagers().remove(villagerId);
        }
    }

    public int pruneInvalidVillagers(Farm farm) {
        List<UUID> toRemove = new ArrayList<>();
        for (UUID villagerId : farm.getAssignedVillagers()) {
            Entity entity = Bukkit.getEntity(villagerId);
            // Bukkit#getEntity only returns loaded entities. A null value here can mean
            // the villager is in an unloaded chunk (or the world has not finished loading).
            // Keep the assignment so worker links persist across restarts/chunk unloads.
            if (entity == null) {
                continue;
            }

            if (!(entity instanceof Villager villager) || !villager.isValid() || villager.isDead()) {
                toRemove.add(villagerId);
            }
        }

        for (UUID villagerId : toRemove) {
            farm.getAssignedVillagers().remove(villagerId);
            farmByVillager.remove(villagerId);
        }
        return toRemove.size();
    }

    public void refreshVillagerPersistence(Farm farm) {
        for (UUID villagerId : farm.getAssignedVillagers()) {
            Entity entity = Bukkit.getEntity(villagerId);
            if (entity instanceof Villager villager && villager.isValid() && !villager.isDead()) {
                villager.setPersistent(true);
                villager.setRemoveWhenFarAway(false);
            }
        }
    }

    public void removeFarm(Farm farm) {
        packed.remove(farm.getFarmId());
        farmsById.remove(farm.getFarmId());
        farmByController.remove(farm.controllerKey());
        for (UUID villagerId : farm.getAssignedVillagers()) {
            farmByVillager.remove(villagerId);
        }
        farm.getAssignedVillagers().clear();
    }

    public Farm getByFarmId(String farmId) {
        return farmsById.get(farmId);
    }

    public void save() {
        if (loadFailed) return;
        YamlConfiguration yaml = new YamlConfiguration();
        for (Farm farm : farmsById.values()) {
            String base = "farms." + farm.getFarmId();
            yaml.set(base + ".controller", farm.controllerKey());
            yaml.set(base + ".world", farm.getWorldId() == null ? null : farm.getWorldId().toString());
            yaml.set(base + ".output-chest", farm.outputChestKey());
            yaml.set(base + ".enabled", farm.isEnabled());
            yaml.set(base + ".drop-overflow-items", farm.shouldDropOverflowItems());
            yaml.set(base + ".packed", packed.contains(farm.getFarmId()));
            yaml.set(base + ".region-defined", farm.hasRegion());
            yaml.set(base + ".region.minX", farm.getMinX());
            yaml.set(base + ".region.minY", farm.getMinY());
            yaml.set(base + ".region.minZ", farm.getMinZ());
            yaml.set(base + ".region.maxX", farm.getMaxX());
            yaml.set(base + ".region.maxY", farm.getMaxY());
            yaml.set(base + ".region.maxZ", farm.getMaxZ());
            List<String> villagers = new ArrayList<>();
            for (UUID id : farm.getAssignedVillagers()) {
                villagers.add(id.toString());
            }
            yaml.set(base + ".villagers", villagers);
        }

        try {
            YamlFileLoader.saveData(file.toPath(), yaml);
        } catch (IOException e) {
            Bukkit.getLogger().warning("[LumiDrugs] Failed to save farms: " + e.getMessage());
        }
    }

    public void load() {
        loadFailed = true;
        YamlConfiguration yaml = YamlFileLoader.loadData(file, "farms");
        packed.clear();
        farmsById.clear();
        farmByController.clear();
        farmByVillager.clear();
        ConfigurationSection section = yaml.getConfigurationSection("farms");
        if (section == null) {
            loadFailed = false;
            return;
        }

        for (String farmId : section.getKeys(false)) {
            String base = "farms." + farmId;
            FarmLocation savedController = FarmLocation.parse(yaml.getString(base + ".controller"));
            if (savedController == null) {
                continue;
            }

            Farm farm = new Farm(farmId, savedController);
            farm.restoreOutputChest(yaml.getString(base + ".output-chest"));
            farm.setEnabled(yaml.getBoolean(base + ".enabled", true));
            farm.setDropOverflowItems(yaml.getBoolean(base + ".drop-overflow-items", true));
            if (yaml.getBoolean(base + ".region-defined", true)) {
                String worldRaw = yaml.getString(base + ".world");
                UUID worldId = worldRaw != null ? UUID.fromString(worldRaw) : savedController.worldId();
                Location controller = farm.getControllerLocation();
                Location first = new Location(null,
                        yaml.getInt(base + ".region.minX", controller.getBlockX()),
                        yaml.getInt(base + ".region.minY", controller.getBlockY()),
                        yaml.getInt(base + ".region.minZ", controller.getBlockZ()));
                Location second = new Location(null,
                        yaml.getInt(base + ".region.maxX", controller.getBlockX()),
                        yaml.getInt(base + ".region.maxY", controller.getBlockY()),
                        yaml.getInt(base + ".region.maxZ", controller.getBlockZ()));
                farm.setRegionById(worldId, first, second);
            }

            for (String villagerId : yaml.getStringList(base + ".villagers")) {
                try {
                    UUID uuid = UUID.fromString(villagerId);
                    if (farm.getAssignedVillagers().size() >= Farm.MAX_WORKERS) {
                        continue;
                    }
                    farm.getAssignedVillagers().add(uuid);
                    farmByVillager.put(uuid, farmId);
                } catch (IllegalArgumentException ignored) {
                }
            }

            farmsById.put(farmId, farm);
            if (yaml.getBoolean(base + ".packed", false)) packed.add(farmId);
            else farmByController.put(farm.controllerKey(), farmId);
            refreshVillagerPersistence(farm);
        }
        loadFailed = false;
    }
}
