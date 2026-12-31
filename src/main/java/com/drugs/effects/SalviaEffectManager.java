package com.drugs.effects;

import com.drugs.DrugsV2;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Handles Salvia's block-disguise effect.
 */
public class SalviaEffectManager implements Listener {

    private final DrugsV2 plugin;
    private final Map<UUID, String> sources = new HashMap<>();
    private final Map<UUID, BlockDisplay> activeDisplays = new HashMap<>();
    private final Map<UUID, BukkitTask> movementTasks = new HashMap<>();
    private final Map<UUID, BukkitTask> endTasks = new HashMap<>();
    private final Map<UUID, BukkitTask> activationDelayTasks = new HashMap<>();
    private final Map<UUID, Integer> activationTicks = new HashMap<>();
    private final Map<UUID, Integer> completionTicks = new HashMap<>();
    private final Map<UUID, Player> hiddenPlayers = new HashMap<>();

    public SalviaEffectManager(DrugsV2 plugin) {
        this.plugin = plugin;
    }

    public void startEffect(Player player, int delayTicksConfigured, int durationTicksConfigured, Material block) {
        startEffect(player, "salvia", delayTicksConfigured, durationTicksConfigured, block);
    }

    public void startEffect(Player player, String drugId, int delayTicksConfigured, int durationTicksConfigured, Material block) {
        UUID uuid = player.getUniqueId();
        cleanupPlayer(uuid);

        long delayTicks = delayTicksConfigured;
        long durationTicks = durationTicksConfigured;
        int now = Bukkit.getCurrentTick();
        activationTicks.put(uuid, now + (int) delayTicks);
        completionTicks.put(uuid, now + (int) (delayTicks + durationTicks));

        BukkitTask activationTask = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player online = plugin.getServer().getPlayer(uuid);
            if (online == null || !online.isOnline() || online.isDead()) {
                cleanupPlayer(uuid);
                return;
            }

            activationDelayTasks.remove(uuid);
            try {
                activate(online, block, durationTicks);
            } catch (RuntimeException failure) {
                cleanupPlayer(uuid);
                plugin.getLogger().log(Level.WARNING, "Could not start block disguise for " + uuid, failure);
            }
        }, delayTicks);

        sources.put(uuid, drugId);
        activationDelayTasks.put(uuid, activationTask);
    }

    private void activate(Player player, Material block, long durationTicks) {
        UUID uuid = player.getUniqueId();
        BlockDisplay display = player.getWorld().spawn(player.getLocation(), BlockDisplay.class, spawned -> {
            spawned.setPersistent(false);
            spawned.setBlock(block.createBlockData());
            spawned.setTeleportDuration(1);
        });
        if (!display.isValid()) {
            cleanupPlayer(uuid);
            return;
        }
        activeDisplays.put(uuid, display);
        if (!player.isInvisible()) {
            hiddenPlayers.put(uuid, player);
            player.setInvisible(true);
        }
        DrugChatEffects.trackSalvia(player, durationTicks);

        BukkitTask movementTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Player current = plugin.getServer().getPlayer(uuid);
            if (current == null || !current.isOnline() || current.isDead() || !display.isValid()) {
                cleanupPlayer(uuid);
                return;
            }
            try {
                if (display.teleport(current.getLocation())) return;
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not move block disguise for " + uuid, failure);
            }
            cleanupPlayer(uuid);
        }, 2L, 2L);
        movementTasks.put(uuid, movementTask);

        BukkitTask stopTask = plugin.getServer().getScheduler().runTaskLater(plugin, () -> cleanupPlayer(uuid), durationTicks);
        endTasks.put(uuid, stopTask);
    }

    public boolean hasEffect(Player player) {
        UUID uuid = player.getUniqueId();
        return activationDelayTasks.containsKey(uuid) || activeDisplays.containsKey(uuid);
    }

    public String getDrugId(Player player) {
        return sources.get(player.getUniqueId());
    }

    public boolean isPending(Player player) {
        return activationDelayTasks.containsKey(player.getUniqueId());
    }

    public int getDelayTicks(Player player) {
        if (!isPending(player)) return 0;
        return Math.max(0, activationTicks.getOrDefault(player.getUniqueId(), Bukkit.getCurrentTick()) - Bukkit.getCurrentTick());
    }

    public int getRemainingTicks(Player player) {
        int total = Math.max(0, completionTicks.getOrDefault(player.getUniqueId(), Bukkit.getCurrentTick()) - Bukkit.getCurrentTick());
        return Math.max(0, total - getDelayTicks(player));
    }

    public void cleanupAll() {
        for (UUID uuid : activeDisplays.keySet().toArray(new UUID[0])) {
            cleanupPlayer(uuid);
        }

        for (BukkitTask task : activationDelayTasks.values()) {
            task.cancel();
        }
        activationDelayTasks.clear();
        sources.clear();
        activationTicks.clear();
        completionTicks.clear();
    }

    private void cleanupPlayer(UUID uuid) {
        sources.remove(uuid);
        DrugChatEffects.clearSalvia(uuid);
        activationTicks.remove(uuid);
        completionTicks.remove(uuid);
        BukkitTask movementTask = movementTasks.remove(uuid);
        if (movementTask != null) {
            movementTask.cancel();
        }

        BukkitTask endTask = endTasks.remove(uuid);
        if (endTask != null) {
            endTask.cancel();
        }

        BukkitTask activationDelayTask = activationDelayTasks.remove(uuid);
        if (activationDelayTask != null) {
            activationDelayTask.cancel();
        }

        // The player may already be disconnecting. Only undo invisibility we applied,
        // and leave any invisibility potion acquired during the disguise intact.
        Player hidden = hiddenPlayers.remove(uuid);
        if (hidden != null && hidden.getActivePotionEffects().stream()
                .noneMatch(effect -> effect.getType().equals(PotionEffectType.INVISIBILITY))) {
            hidden.setInvisible(false);
        }
        BlockDisplay display = activeDisplays.remove(uuid);
        if (display != null && display.isValid()) display.remove();
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        cleanupPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        cleanupPlayer(event.getEntity().getUniqueId());
    }
}
