package com.drugs.growing;

import org.bukkit.block.Block;

import java.util.UUID;

/** Persist coordinates without retaining a World or loading a chunk. */
record CropPosition(UUID worldId, int x, int y, int z) {
    CropPosition(Block block) {
        this(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    static CropPosition parse(String key) {
        String[] parts = key.split(":", -1);
        if (parts.length != 4) return null;
        try {
            return new CropPosition(UUID.fromString(parts[0]), Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    String key() {
        return key(worldId, x, y, z);
    }

    static String key(UUID worldId, int x, int y, int z) {
        return worldId + ":" + x + ":" + y + ":" + z;
    }
}
