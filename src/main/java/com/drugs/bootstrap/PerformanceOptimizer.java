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

    private record CachedTolerance(Map<String, Integer> levels, long updatedAt) {
        boolean expired(long now) { return now - updatedAt > CACHE_EXPIRY_TIME; }
    }

    private static final Map<UUID, CachedTolerance> toleranceCache = new ConcurrentHashMap<>();
    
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
                expireToleranceCache(System.currentTimeMillis());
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