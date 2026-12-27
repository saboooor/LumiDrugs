package com.drugs.bootstrap;

import com.drugs.tolerance.ToleranceTracker;

import com.drugs.DrugsV2;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Handles performance optimizations for the plugin
 */
public class PerformanceOptimizer {

    // Use ConcurrentHashMap for thread safety without excessive locking
    private static final Map<UUID, Map<String, Integer>> toleranceCache = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> lastCacheSyncTime = new ConcurrentHashMap<>();
    
    // Cache expiry time in milliseconds (5 minutes)
    private static final long CACHE_EXPIRY_TIME = 5 * 60 * 1000;
    
    private static final int DECAY_INTERVAL = 100;
    private static final int BATCH_INTERVAL = 2;
    private static final int MIN_BATCH_SIZE = 10;
    
    /**
     * Initializes the performance optimizer
     */
    public static void initialize() {
        // Start cache cleanup task
        startCacheCleanupTask();
        
        // Start batched processing task
        startBatchedProcessingTask();
        
        Bukkit.getLogger().info("[LumiDrugs] Performance optimizer initialized");
    }
    
    /**
     * Starts a task to clean up expired cache entries
     */
    private static void startCacheCleanupTask() {
        new BukkitRunnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                
                // Remove expired cache entries
                lastCacheSyncTime.entrySet().removeIf(entry -> {
                    if (now - entry.getValue() > CACHE_EXPIRY_TIME) {
                        toleranceCache.remove(entry.getKey());
                        return true;
                    }
                    return false;
                });
            }
        }.runTaskTimerAsynchronously(DrugsV2.getInstance(), 20 * 60, 20 * 60); // Run every minute
    }
    
    private static void startBatchedProcessingTask() {
        Bukkit.getScheduler().runTaskTimer(DrugsV2.getInstance(), PerformanceOptimizer::processBatchedToleranceDecay,
                DECAY_INTERVAL, DECAY_INTERVAL);
    }

    private static void processBatchedToleranceDecay() {
        var online = Bukkit.getOnlinePlayers();
        if (online.isEmpty()) return;
        // Even on large servers, finish this snapshot before the next five-second pass.
        int batchSize = Math.max(MIN_BATCH_SIZE, Math.ceilDiv(online.size(), DECAY_INTERVAL / BATCH_INTERVAL));
        var remaining = new ArrayList<>(online).iterator();
        decayBatch(remaining, batchSize);
        if (!remaining.hasNext()) return;
        Bukkit.getScheduler().runTaskTimer(DrugsV2.getInstance(), task -> {
            decayBatch(remaining, batchSize);
            if (!remaining.hasNext()) task.cancel();
        }, BATCH_INTERVAL, BATCH_INTERVAL);
    }

    private static void decayBatch(Iterator<? extends Player> remaining, int batchSize) {
        for (int i = 0; i < batchSize && remaining.hasNext(); i++) {
            Player player = remaining.next();
            if (!player.isOnline()) continue;
            try {
                ToleranceTracker.processDecay(player);
            } catch (RuntimeException failure) {
                Bukkit.getLogger().log(Level.WARNING, "[LumiDrugs] Cannot process tolerance decay for "
                        + player.getUniqueId(), failure);
            }
        }
    }
    
    /**
     * Gets cached tolerance data for a player
     * 
     * @param uuid The player UUID
     * @return The tolerance data, or null if not cached
     */
    public static Map<String, Integer> getCachedToleranceData(UUID uuid) {
        return toleranceCache.get(uuid);
    }
    
    /**
     * Updates the tolerance cache for a player
     * 
     * @param uuid The player UUID
     * @param toleranceData The tolerance data to cache
     */
    public static void updateToleranceCache(UUID uuid, Map<String, Integer> toleranceData) {
        toleranceCache.put(uuid, new HashMap<>(toleranceData)); // Store a copy to prevent modification
        lastCacheSyncTime.put(uuid, System.currentTimeMillis());
    }
    
    /**
     * Invalidates the tolerance cache for a player
     * 
     * @param uuid The player UUID
     */
    public static void invalidateToleranceCache(UUID uuid) {
        toleranceCache.remove(uuid);
        lastCacheSyncTime.remove(uuid);
    }
    
    /**
     * Checks if a player's tolerance data is cached
     * 
     * @param uuid The player UUID
     * @return true if cached, false otherwise
     */
    public static boolean isToleranceCached(UUID uuid) {
        return toleranceCache.containsKey(uuid);
    }
    
    /**
     * Checks if a player's cache is expired
     * 
     * @param uuid The player UUID
     * @return true if expired, false otherwise
     */
    public static boolean isCacheExpired(UUID uuid) {
        Long lastSync = lastCacheSyncTime.get(uuid);
        if (lastSync == null) {
            return true;
        }
        
        return System.currentTimeMillis() - lastSync > CACHE_EXPIRY_TIME;
    }
} 