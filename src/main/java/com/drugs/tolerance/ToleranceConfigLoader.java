package com.drugs.tolerance;

import com.drugs.config.DrugFamilyConfigs;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class ToleranceConfigLoader {
    private record Settings(int max, int decayMinutes, Map<Integer, Double> scaling) {}

    private static final Settings FALLBACK = new Settings(5, 3, Map.of());
    private static volatile Map<String, Settings> profiles = Map.of("default", FALLBACK);

    public static void load(File dataFolder) {
        var config = DrugFamilyConfigs.view(dataFolder, "tolerance");
        Settings defaults = read(config.getConfigurationSection("default"), FALLBACK);
        Map<String, Settings> loaded = new HashMap<>();
        loaded.put("default", defaults);
        for (String drug : config.getKeys(false)) {
            if ("default".equals(drug)) continue;
            loaded.put(drug.toLowerCase(Locale.ROOT), read(config.getConfigurationSection(drug), defaults));
        }
        // Placeholder requests may run during a reload. Publish only a complete configuration.
        profiles = Map.copyOf(loaded);
    }

    private static Settings read(ConfigurationSection section, Settings defaults) {
        if (section == null) return defaults;
        Map<Integer, Double> levels = new HashMap<>(defaults.scaling());
        ConfigurationSection scale = section.getConfigurationSection("effectiveness-scaling");
        if (scale == null && section.isSet("effectiveness-scaling")) {
            throw new IllegalArgumentException("Expected a level map at " + section.getCurrentPath() + ".effectiveness-scaling");
        }
        if (scale != null) {
            for (String key : scale.getKeys(false)) {
                int level;
                try {
                    level = Integer.parseInt(key);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Invalid tolerance level '" + key + "' in " + scale.getCurrentPath(), ex);
                }
                if (level < 0 || !(scale.get(key) instanceof Number value)
                        || !Double.isFinite(value.doubleValue()) || value.doubleValue() < 0) {
                    throw new IllegalArgumentException("Invalid tolerance scaling at " + scale.getCurrentPath() + "." + key);
                }
                levels.put(level, value.doubleValue());
            }
        }
        return new Settings(section.getInt("max-tolerance", defaults.max()),
                section.getInt("decay-delay-minutes", defaults.decayMinutes()), Map.copyOf(levels));
    }

    private static Settings settings(String drugId) {
        Map<String, Settings> current = profiles;
        return current.getOrDefault(drugId.toLowerCase(Locale.ROOT), current.get("default"));
    }

    public static int getMaxTolerance(String drugId) {
        return settings(drugId).max();
    }

    public static int getDecayMinutes(String drugId) {
        return settings(drugId).decayMinutes();
    }

    public static double getEffectivenessMultiplier(String drugId, int toleranceLevel) {
        return settings(drugId).scaling().getOrDefault(toleranceLevel, 1.0);
    }
}
