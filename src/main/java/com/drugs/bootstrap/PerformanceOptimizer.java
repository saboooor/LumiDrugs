package com.drugs.bootstrap;

import com.drugs.tolerance.ToleranceTracker;

import com.drugs.DrugsV2;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles performance optimizations for the plugin
 */
public class PerformanceOptimizer {

    private record CachedTolerance(Map<String, Integer> levels, long updatedAt) {
        boolean expired(long now) { return now - updatedAt > CACHE_EXPIRY_TIME; }
    }

    private static final Map<UUID, CachedTolerance> toleranceCache = new ConcurrentHashMap<>();
    
    // Cache expiry time in milliseconds (5 minutes)
    private static final long CACHE_EXPIRY_TIME = 5 * 60 * 1000;
    
    // Batch size for processing players
    private static final int BATCH_SIZE = 10;
    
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
                expireToleranceCache(System.currentTimeMillis());
            }
        }.runTaskTimerAsynchronously(DrugsV2.getInstance(), 20 * 60, 20 * 60); // Run every minute
    }
    
    /**
     * Starts a task to process players in batches
     */
    private static void startBatchedProcessingTask() {
        new BukkitRunnable() {
            @Override
            public void run() {
                // Process tolerance decay in batches
                processBatchedToleranceDecay();
            }
        }.runTaskTimer(DrugsV2.getInstance(), 20 * 5, 20 * 5); // Run every 5 seconds
    }
    
    /**
     * Process tolerance decay in batches to avoid lag spikes
     */
    private static void processBatchedToleranceDecay() {
        // Get all online players
        Player[] players = Bukkit.getOnlinePlayers().toArray(new Player[0]);
        
        // Process in batches
        for (int i = 0; i < players.length; i += BATCH_SIZE) {
            final int startIndex = i;
            
            // Process this batch after a delay based on batch number
            new BukkitRunnable() {
                @Override
                public void run() {
                    for (int j = startIndex; j < startIndex + BATCH_SIZE && j < players.length; j++) {
                        ToleranceTracker.processDecay(players[j]);
                    }
                }
            }.runTaskLater(DrugsV2.getInstance(), (i / BATCH_SIZE) * 2); // 2 tick delay between batches
        }
    }
    
    /**
     * Gets a copy of the cached tolerance data for a player
     * 
     * @param uuid The player UUID
     * @return The tolerance data, or null if not cached
     */
    public static Map<String, Integer> getCachedToleranceData(UUID uuid) {
        CachedTolerance entry = toleranceCache.get(uuid);
        return entry == null ? null : new HashMap<>(entry.levels());
    }

    static void expireToleranceCache(long now) {
        toleranceCache.forEach((id, entry) -> {
            // A refresh on the server thread may replace this entry during the scan.
            if (entry.expired(now)) toleranceCache.remove(id, entry);
        });
    }

    /** A single lookup for a normalized drug ID. Null means to fall back to live state. */
    public static Integer getFreshToleranceLevel(UUID uuid, String drugId) {
        CachedTolerance entry = toleranceCache.get(uuid);
        if (entry == null || entry.expired(System.currentTimeMillis())) return null;
        return entry.levels().getOrDefault(drugId, 0);
    }
    
    /**
     * Updates the tolerance cache for a player
     * 
     * @param uuid The player UUID
     * @param toleranceData The tolerance data to cache
     */
    public static void updateToleranceCache(UUID uuid, Map<String, Integer> toleranceData) {
        updateToleranceCache(uuid, toleranceData, System.currentTimeMillis());
    }

    static void updateToleranceCache(UUID uuid, Map<String, Integer> toleranceData, long now) {
        toleranceCache.put(uuid, new CachedTolerance(new HashMap<>(toleranceData), now));
    }
    
    /**
     * Invalidates the tolerance cache for a player
     * 
     * @param uuid The player UUID
     */
    public static void invalidateToleranceCache(UUID uuid) {
        toleranceCache.remove(uuid);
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
        CachedTolerance entry = toleranceCache.get(uuid);
        return entry == null || entry.expired(System.currentTimeMillis());
    }
} 