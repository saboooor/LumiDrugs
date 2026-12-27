package com.drugs.integration;

import com.drugs.tolerance.ToleranceConfigLoader;
import com.drugs.tolerance.ToleranceTracker;

import com.drugs.DrugsV2;
import com.drugs.drug.DrugRegistry;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

public class DrugsPlaceholderExpansion extends PlaceholderExpansion {
    private static final String MAX_SUFFIX = "_max";
    private static final String EFFECTIVENESS_SUFFIX = "_effectiveness";

    private final DrugsV2 plugin;

    public DrugsPlaceholderExpansion(DrugsV2 plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "drugs";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", plugin.getDescription().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null || !player.isOnline()) {
            return "";
        }

        Player onlinePlayer = player.getPlayer();
        if (onlinePlayer == null) {
            return "";
        }

        // Handle tolerance placeholders: %drugs_<drugname>%
        String drugId = params.toLowerCase(Locale.ROOT);
        if (DrugRegistry.isDrugRegistered(drugId)) {
            int tolerance = ToleranceTracker.getToleranceLevel(onlinePlayer, drugId);
            return String.valueOf(tolerance);
        }

        // Handle max tolerance placeholders: %drugs_<drugname>_max%
        if (drugId.endsWith(MAX_SUFFIX)) {
            String drug = drugId.substring(0, drugId.length() - MAX_SUFFIX.length());
            if (DrugRegistry.isDrugRegistered(drug)) {
                int maxTolerance = ToleranceConfigLoader.getMaxTolerance(drug);
                return String.valueOf(maxTolerance);
            }
        }

        // Handle effectiveness placeholders: %drugs_<drugname>_effectiveness%
        if (drugId.endsWith(EFFECTIVENESS_SUFFIX)) {
            String drug = drugId.substring(0, drugId.length() - EFFECTIVENESS_SUFFIX.length());
            if (DrugRegistry.isDrugRegistered(drug)) {
                int tolerance = ToleranceTracker.getToleranceLevel(onlinePlayer, drug);
                double effectiveness = ToleranceConfigLoader.getEffectivenessMultiplier(drug, tolerance) * 100;
                return String.format(Locale.ROOT, "%.1f", effectiveness);
            }
        }

        return null;
    }
} 