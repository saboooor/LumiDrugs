package com.drugs.farm;

import com.drugs.growing.CannabisPlantListener;
import com.drugs.config.MechanicsConfig;
import com.drugs.growing.DrugGrowing;
import com.drugs.items.DrugItemMetadata;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public class FarmWorkerService implements Runnable {
    private static final double MAX_WORK_DISTANCE_SQUARED = 24 * 24;
    private static final double WORK_REACH_DISTANCE_SQUARED = 2.5 * 2.5;
    // Four full layers per cycle, even when a selection spans the world height.
    private static final int MAX_BLOCKS_PER_CYCLE = 4 * Farm.MAX_AREA_SIDE * Farm.MAX_AREA_SIDE;
    private static final int[][] STAND_OFFSETS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final FarmManager manager;
    private final DrugGrowing growing;
    private final java.util.Set<UUID> navigating = new java.util.HashSet<>();
    private final Random random = new Random();

    public FarmWorkerService(FarmManager manager, DrugGrowing growing) {
        this.manager = manager;
        this.growing = growing;
    }

    @Override
    public void run() {
        for (Farm farm : manager.getFarms()) {
            manager.pruneInvalidVillagers(farm);
            if (!farm.isEnabled() || farm.getAssignedVillagers().isEmpty() || !farm.hasRegion()) {
                continue;
            }

            World world = Bukkit.getWorld(farm.getWorldId());
            if (world == null || world.getPlayers().stream().noneMatch(Player::isOnline)) {
                continue;
            }

            // Overflow and unlinked harvests drop at the controller.
            Location controller = farm.getControllerLocation();
            World controllerWorld = controller.getWorld();
            if (controllerWorld == null || !controllerWorld.isChunkLoaded(controller.getBlockX() >> 4, controller.getBlockZ() >> 4)) {
                continue;
            }

            processFarm(farm, world);
        }
    }

    private void processFarm(Farm farm, World world) {
        navigating.clear();
        List<Villager> workers = new ArrayList<>();
        for (UUID workerId : farm.getAssignedVillagers()) {
            Entity entity = Bukkit.getEntity(workerId);
            if (entity instanceof Villager villager && villager.getWorld().equals(world) && villager.isValid() && !villager.isDead()) {
                villager.setPersistent(true);
                villager.setRemoveWhenFarAway(false);
                workers.add(villager);
            }
        }
        if (workers.isEmpty()) {
            return;
        }

        int speedMultiplier = Math.min(Farm.MAX_WORKERS, workers.size());
        int maxHarvest = Math.max(1, MechanicsConfig.getMaxHarvestPerCycle() * speedMultiplier);
        int maxPlant = Math.max(1, MechanicsConfig.getMaxPlantPerCycle() * speedMultiplier);
        int perWorkerHarvestLimit = Math.max(1, MechanicsConfig.getMaxHarvestPerCycle());
        int perWorkerPlantLimit = Math.max(1, MechanicsConfig.getMaxPlantPerCycle());

        Map<UUID, Integer> workerHarvestQuota = new HashMap<>();
        Map<UUID, Integer> workerPlantQuota = new HashMap<>();
        for (Villager worker : workers) {
            workerHarvestQuota.put(worker.getUniqueId(), perWorkerHarvestLimit);
            workerPlantQuota.put(worker.getUniqueId(), perWorkerPlantLimit);
        }

        List<ItemStack> workerSeeds = new ArrayList<>();
        int harvests = 0;
        int plants = 0;
        int inspected = 0;
        int total = farmVolume(farm);
        if (total <= 0) return;
        int limit = Math.min(total, MAX_BLOCKS_PER_CYCLE);
        int cursor = Math.floorMod(farm.getScanCursor(), total);

        while (inspected < limit && (harvests < maxHarvest || (plants < maxPlant && !workerSeeds.isEmpty()))) {
            int index = (cursor + inspected) % total;
            inspected++;
            Block block = blockAtIndex(world, farm, index);
            if (block == null) continue;
            // A wand selection made on farmland should work on the crops above it.
            if (block.getType() == Material.FARMLAND) block = block.getRelative(0, 1, 0);

            if (harvests < maxHarvest && growing != null && growing.isMature(block)) {
                Villager worker = selectReachableWorker(workers, block, workerHarvestQuota);
                if (worker != null) {
                    List<ItemStack> drops = growing.harvestMature(block);
                    if (!drops.isEmpty()) {
                        for (ItemStack drop : drops) {
                            String type = drop.hasItemMeta() ? DrugItemMetadata.getItemType(drop.getItemMeta()) : null;
                            if (type != null && (type.startsWith("seed_") || type.equals("cannabis_plant"))) workerSeeds.add(drop);
                            else storeOutput(farm, drop);
                        }
                        consumeQuota(workerHarvestQuota, worker.getUniqueId());
                        harvests++;
                        worker.swingMainHand();
                    }
                }
            }

            if (plants < maxPlant && !workerSeeds.isEmpty() && block.getType().isAir()) {
                Villager planter = selectReachableWorker(workers, block, workerPlantQuota);
                if (planter != null) {
                    for (int seedIndex = 0; seedIndex < workerSeeds.size(); seedIndex++) {
                        ItemStack seed = workerSeeds.get(seedIndex);
                        boolean planted = growing != null && growing.plantSeed(block, seed);
                        if (!planted) continue;
                        if (seed.getAmount() > 1) seed.setAmount(seed.getAmount() - 1);
                        else workerSeeds.remove(seedIndex);
                        plants++;
                        consumeQuota(workerPlantQuota, planter.getUniqueId());
                        planter.swingMainHand();
                        world.spawnParticle(Particle.COMPOSTER, block.getLocation().add(0.5, 0.8, 0.5), 4, 0.2, 0.1, 0.2, 0.0);
                        break;
                    }
                }
            }
        }

        farm.setScanCursor((cursor + inspected) % total);

        for (ItemStack seed : workerSeeds) {
            storeOutput(farm, seed);
        }
    }

    static void storeOutput(Farm farm, ItemStack item) {
        Location output = farm.getOutputChest();
        if (output != null && output.getWorld() != null
                && output.getWorld().isChunkLoaded(output.getBlockX() >> 4, output.getBlockZ() >> 4)
                && output.getBlock().getState() instanceof org.bukkit.block.Chest chest) {
            for (ItemStack leftover : chest.getInventory().addItem(item).values()) {
                if (farm.shouldDropOverflowItems()) {
                    farm.getControllerLocation().getWorld().dropItemNaturally(farm.getControllerLocation(), leftover);
                }
            }
            return;
        }
        farm.getControllerLocation().getWorld().dropItemNaturally(farm.getControllerLocation(), item);
    }

    private Villager selectReachableWorker(List<Villager> workers, Block targetPlant, Map<UUID, Integer> quota) {
        java.util.Collections.shuffle(workers, random);
        for (Villager worker : workers) {
            if (quota.getOrDefault(worker.getUniqueId(), 0) > 0 && canReach(worker, targetPlant)) {
                return worker;
            }
        }
        return null;
    }

    private void consumeQuota(Map<UUID, Integer> quota, UUID workerId) {
        int current = quota.getOrDefault(workerId, 0);
        if (current > 0) {
            quota.put(workerId, current - 1);
        }
    }

    private boolean canReach(Villager villager, Block targetPlant) {
        if (villager.isDead() || !villager.isValid() || villager.getWorld() != targetPlant.getWorld()) {
            return false;
        }

        Location workerLocation = villager.getLocation();
        Location stand = findStandLocation(targetPlant, workerLocation);
        if (stand == null) {
            return false;
        }

        double distSq = workerLocation.distanceSquared(stand);
        if (distSq > MAX_WORK_DISTANCE_SQUARED) {
            return false;
        }

        if (distSq <= WORK_REACH_DISTANCE_SQUARED) return true;
        // Keep one target per worker for this cycle instead of overwriting the path
        // for every crop scanned. Work happens only after the worker arrives.
        if (navigating.add(villager.getUniqueId())) villager.getPathfinder().moveTo(stand);
        return false;
    }

    private Location findStandLocation(Block plantBlock, Location workerLocation) {
        Block root = CannabisPlantListener.getRootFernBlock(plantBlock);
        Location nearest = null;
        for (int[] offset : STAND_OFFSETS) {
            int dx = offset[0], dz = offset[1];
            if (!root.getWorld().isChunkLoaded((root.getX() + dx) >> 4, (root.getZ() + dz) >> 4)) continue;
            Block candidate = dx == 0 && dz == 0 ? root : root.getRelative(dx, 0, dz);
            if (!isOccupiable(candidate)) continue;
            Location stand = candidate.getLocation().add(0.5, 0, 0.5);
            if (nearest == null || workerLocation.distanceSquared(stand) < workerLocation.distanceSquared(nearest)) nearest = stand;
        }
        return nearest;
    }

    private boolean isOccupiable(Block feet) {
        if (!feet.isPassable() || !feet.getRelative(0, 1, 0).isPassable()) return false;
        Material ground = feet.getRelative(0, -1, 0).getType();
        return ground == Material.FARMLAND || ground.isSolid();
    }

    private int farmVolume(Farm farm) {
        return (farm.getMaxX() - farm.getMinX() + 1) * (farm.getMaxY() - farm.getMinY() + 1) * (farm.getMaxZ() - farm.getMinZ() + 1);
    }

    private Block blockAtIndex(World world, Farm farm, int index) {
        int sizeX = farm.getMaxX() - farm.getMinX() + 1;
        int sizeY = farm.getMaxY() - farm.getMinY() + 1;

        int x = farm.getMinX() + index % sizeX;
        int rem = index / sizeX;
        int z = farm.getMinZ() + rem / sizeY;
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return null;

        return world.getBlockAt(x, farm.getMinY() + rem % sizeY, z);
    }
}
