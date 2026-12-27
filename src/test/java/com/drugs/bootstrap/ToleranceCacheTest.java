package com.drugs.bootstrap;

import com.drugs.tolerance.ToleranceConfigLoader;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ToleranceCacheTest {
    private final UUID id = UUID.randomUUID();
    private final Player player = mock(Player.class);

    @BeforeEach void setup() {
        when(player.getUniqueId()).thenReturn(id);
    }

    @AfterEach void cleanup() {
        ToleranceTracker.resetAllTolerance(player);
    }

    @Test void changingAnInputOrReturnedMapCannotChangeLiveTolerance() {
        var original = new HashMap<>(Map.of("custom", 4));
        PerformanceOptimizer.updateToleranceCache(id, original);
        original.clear();
        var result = PerformanceOptimizer.getCachedToleranceData(id);
        assertEquals(Map.of("custom", 4), result);
        result.put("custom", 0);
        assertEquals(4, ToleranceTracker.getToleranceLevel(player, "CUSTOM"));
        try (var config = mockStatic(ToleranceConfigLoader.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("custom")).thenReturn(4);
            assertTrue(ToleranceTracker.isAtMaxTolerance(id, "custom"));
        }
    }

    @Test void invalidationFallsBackToTrackedStateForBothReadPaths() {
        try (var config = mockStatic(ToleranceConfigLoader.class)) {
            config.when(() -> ToleranceConfigLoader.getMaxTolerance("custom")).thenReturn(2);
            ToleranceTracker.onDrugUse(player, "custom");
            PerformanceOptimizer.updateToleranceCache(id, Map.of("custom", 2));
            assertTrue(ToleranceTracker.isAtMaxTolerance(id, "custom"));
            PerformanceOptimizer.invalidateToleranceCache(id);
            assertTrue(PerformanceOptimizer.isCacheExpired(id));
            assertFalse(PerformanceOptimizer.isToleranceCached(id));
            assertNull(PerformanceOptimizer.getCachedToleranceData(id));
            assertFalse(ToleranceTracker.isAtMaxTolerance(id, "custom"));
            assertEquals(1, ToleranceTracker.getToleranceLevel(player, "custom"));
        }
    }

    @Test void expiryAndRefreshApplyToTheSameSnapshot() {
        long now = System.currentTimeMillis();
        PerformanceOptimizer.updateToleranceCache(id, Map.of("custom", 1), now - 301_000L);
        assertTrue(PerformanceOptimizer.isCacheExpired(id));
        assertNull(PerformanceOptimizer.getFreshToleranceLevel(id, "custom"));
        assertEquals(0, ToleranceTracker.getToleranceLevel(player, "custom"));
        PerformanceOptimizer.updateToleranceCache(id, Map.of("custom", 3), now);
        PerformanceOptimizer.expireToleranceCache(now);
        assertFalse(PerformanceOptimizer.isCacheExpired(id));
        assertEquals(3, ToleranceTracker.getToleranceLevel(player, "custom"));
        assertEquals(0, PerformanceOptimizer.getFreshToleranceLevel(id, "missing"));
        PerformanceOptimizer.updateToleranceCache(id, Map.of("custom", 4), now - 300_001L);
        PerformanceOptimizer.expireToleranceCache(now);
        assertFalse(PerformanceOptimizer.isToleranceCached(id));
    }
}
