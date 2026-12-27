package com.drugs.effects;

import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

/** One client-side portal, following the block occupied by its viewer. */
final class PortalVisual {
    private static final int REFRESH_TICKS = 20;
    private final BlockData portal;
    private Location shown;
    private int lastSent;

    PortalVisual(BlockData portal) {
        this.portal = portal;
    }

    void update(Player player, int now) {
        Location here = player.getLocation();
        if (shown != null && shown.isWorldLoaded() && shown.getWorld() == here.getWorld()
                && shown.getBlockX() == here.getBlockX() && shown.getBlockY() == here.getBlockY()
                && shown.getBlockZ() == here.getBlockZ()) {
            // A real block update can overwrite the illusion. Refresh it occasionally without
            // alternating the fake and real blocks on every movement check.
            if (now - lastSent < REFRESH_TICKS) return;
        } else {
            clear(player);
            shown = new Location(here.getWorld(), here.getBlockX(), here.getBlockY(), here.getBlockZ());
        }
        player.sendBlockChange(shown, portal);
        lastSent = now;
    }

    void clear(Player player) {
        Location previous = shown;
        shown = null;
        if (previous == null || !previous.isWorldLoaded() || previous.getWorld() != player.getWorld()) return;
        if (!previous.getWorld().isChunkLoaded(previous.getBlockX() >> 4, previous.getBlockZ() >> 4)) return;
        player.sendBlockChange(previous, previous.getBlock().getBlockData());
    }
}
