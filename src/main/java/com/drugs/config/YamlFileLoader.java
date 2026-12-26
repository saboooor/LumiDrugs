package com.drugs.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Utility for loading external YAML config files like a family file’s recipe section
 */
public class YamlFileLoader {

    /** Only a missing save is empty. A failed read must abort startup before autosaves begin. */
    public static YamlConfiguration loadData(File file) {
        var yaml = new YamlConfiguration();
        if (Files.notExists(file.toPath())) return yaml;
        // Bukkit's File overload silently replaces malformed UTF-8 before parsing.
        try (var reader = Files.newBufferedReader(file.toPath())) {
            yaml.load(reader);
            return yaml;
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException("Cannot load saved data from " + file + ": " + ex.getMessage(), ex);
        }
    }

    public static YamlConfiguration loadData(File file, String root) {
        var yaml = loadData(file);
        if (!yaml.getKeys(false).isEmpty() && !yaml.isConfigurationSection(root)) {
            throw new IllegalStateException("Expected a '" + root + "' section in " + file);
        }
        return yaml;
    }

    /**
     * Loads a YAML file from the plugin's data folder.
     *
     * @param filename The name of the file to load (e.g. "a family file’s recipe section")
     * @param plugin   The plugin instance
     * @return The loaded FileConfiguration
     */
    public static FileConfiguration load(String filename, Plugin plugin) {
        File file = new File(plugin.getDataFolder(), filename);
        if (!file.exists()) {
            plugin.saveResource(filename, false);
        }
        return YamlConfiguration.loadConfiguration(file);
    }
}
