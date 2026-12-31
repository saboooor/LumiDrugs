package com.drugs.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;

/** YAML configuration and saved data files. */
public class YamlFileLoader {

    /** Only a missing save is empty. A failed read must abort startup before autosaves begin. */
    public static YamlConfiguration loadData(File file) {
        try {
            return readData(file.toPath());
        } catch (IOException | InvalidConfigurationException ex) {
            throw new IllegalStateException("Cannot load saved data from " + file + ": " + ex.getMessage(), ex);
        }
    }

    /** Preserve the checked exceptions for callers that handle their own recovery. */
    public static YamlConfiguration readData(Path file) throws IOException, InvalidConfigurationException {
        // A dangling link or an inaccessible save is not a new data file.
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return new YamlConfiguration();
        return read(file);
    }

    public static YamlConfiguration read(Path file) throws IOException, InvalidConfigurationException {
        // Bukkit's File overload silently replaces malformed UTF-8 before parsing.
        if (!Files.isRegularFile(file)) throw new IOException("Expected a readable file at " + file);
        var yaml = new YamlConfiguration();
        try (var reader = Files.newBufferedReader(file)) {
            yaml.load(reader);
        }
        return yaml;
    }

    /** Finish writing a sibling file before replacing the last complete snapshot. */
    public static void saveData(Path file, FileConfiguration data) throws IOException {
        // Keep links used by server operators and stage on the destination's filesystem.
        Path target = Files.isSymbolicLink(file) ? file.toRealPath() : file.toAbsolutePath();
        Path directory = target.getParent();
        Files.createDirectories(directory);
        boolean replacing = !Files.notExists(target, LinkOption.NOFOLLOW_LINKS);
        if (replacing && (!Files.isRegularFile(target) || !Files.isWritable(target))) {
            throw new IOException("Expected a writable file at " + target);
        }
        Path staged = Files.createTempFile(directory, ".lumidrugs-", ".tmp");
        try {
            Files.writeString(staged, data.saveToString());
            if (replacing && Files.getFileAttributeView(target, PosixFileAttributeView.class) != null) {
                Files.setPosixFilePermissions(staged, Files.getPosixFilePermissions(target));
            }
            try {
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staged);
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
