package com.drugs.farm;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.UUID;

/** A saved position remains meaningful while Bukkit has no World for its UUID. */
final class FarmLocation {
    private final UUID worldId;
    private final Location position;

    FarmLocation(Location location) {
        this(location.getWorld() == null ? null : location.getWorld().getUID(), location.clone());
    }

    private FarmLocation(UUID worldId, Location position) {
        this.worldId = worldId;
        this.position = position;
    }

    UUID worldId() { return worldId; }

    World world() {
        return worldId == null ? position.getWorld() : Bukkit.getWorld(worldId);
    }

    Location resolve() {
        Location result = position.clone();
        result.setWorld(world());
        return result;
    }

    String key() {
        return key(worldId, position);
    }

    static String key(UUID worldId, Location position) {
        if (worldId == null) return null;
        return worldId + ":" + position.getBlockX() + ":" + position.getBlockY() + ":" + position.getBlockZ();
    }

    static FarmLocation parse(String raw) {
        if (raw == null) return null;
        String[] fields = raw.split(":", -1);
        if (fields.length != 4) return null;
        try {
            return new FarmLocation(UUID.fromString(fields[0]), new Location(null,
                    Integer.parseInt(fields[1]), Integer.parseInt(fields[2]), Integer.parseInt(fields[3])));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
