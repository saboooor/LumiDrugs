package com.drugs.overdose;

import com.drugs.achievements.AchievementManager;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.util.Map;

public class OverdoseTracker {

    public static void handleOveruse(Player player, String drugId) {
        if (player.isDead() || !ToleranceTracker.isAtMaxTolerance(player.getUniqueId(), drugId)) return;
        if (!OverdoseEffectManager.isEnabled()) {
            player.sendMessage(ChatColor.RED + "You're too tolerant to feel anything.");
            return;
        }

        int count = ToleranceTracker.incrementOverdoseCount(player, drugId);
        if (OverdoseEffectManager.processOverdose(player, drugId, count)) {
            AchievementManager.processTrigger(player, "overdose_death", Map.of("drug_id", drugId));
        } else {
            AchievementManager.processTrigger(player, "overdose_survive", Map.of("drug_id", drugId, "attempt", count));
            if (count < OverdoseEffectManager.getThreshold()) {
                player.sendMessage(ChatColor.RED + "You're too tolerant to feel anything.");
            }
        }
    }
}
