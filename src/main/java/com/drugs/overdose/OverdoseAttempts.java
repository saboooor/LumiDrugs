package com.drugs.overdose;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Max-tolerance attempts are separate from the number of overdoses that reached a stage. */
public final class OverdoseAttempts {
    private record Window(int count, long lastAttempt, String drug) {}

    private static final Map<UUID, Map<String, Window>> windows = new HashMap<>();
    private static boolean enabled = true;
    private static boolean perDrug = true;
    private static long expiryMillis = 30 * 60_000L;

    private OverdoseAttempts() {}

    static synchronized void configure(boolean active, boolean separate, int expiryMinutes) {
        if (!active || separate != perDrug) windows.clear();
        enabled = active;
        perDrug = separate;
        expiryMillis = expiryMinutes * 60_000L;
    }

    private static boolean expired(Window window, long now) {
        return expiryMillis > 0 && now - window.lastAttempt() >= expiryMillis;
    }

    public static synchronized int increment(UUID player, String drug, long now) {
        if (!enabled) return 0;
        String id = drug.toLowerCase(Locale.ROOT);
        return windows.computeIfAbsent(player, ignored -> new HashMap<>())
                .compute(perDrug ? id : "", (key, old) -> new Window(
                        old == null || expired(old, now) ? 1 : old.count() + 1, now, id))
                .count();
    }

    public static synchronized int count(UUID player, String drug, long now) {
        var attempts = windows.get(player);
        if (attempts == null) return 0;
        String key = perDrug ? drug.toLowerCase(Locale.ROOT) : "";
        var window = attempts.get(key);
        if (window == null) return 0;
        if (!expired(window, now)) return window.count();
        attempts.remove(key);
        if (attempts.isEmpty()) windows.remove(player);
        return 0;
    }

    public static synchronized Set<String> trackedDrugs(UUID player, long now) {
        var tracked = new HashSet<String>();
        var attempts = windows.get(player);
        if (attempts != null) {
            attempts.values().removeIf(window -> expired(window, now));
            for (Window window : attempts.values()) tracked.add(window.drug());
            if (attempts.isEmpty()) windows.remove(player);
        }
        return tracked;
    }

    /** A normal use below the cap on one drug must not clear a shared counter. */
    public static synchronized void resetDrug(UUID player, String drug) {
        var attempts = windows.get(player);
        if (!perDrug || attempts == null) return;
        attempts.remove(drug.toLowerCase(Locale.ROOT));
        if (attempts.isEmpty()) windows.remove(player);
    }

    public static synchronized void reset(UUID player) {
        windows.remove(player);
    }
}
