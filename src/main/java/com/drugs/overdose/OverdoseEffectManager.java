package com.drugs.overdose;

import com.drugs.DrugsV2;
import com.drugs.status.DrugStatusTracker;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles configurable overdose effects
 */
public class OverdoseEffectManager {

    private static boolean enabled = true;
    private static int threshold = 3;
    private static boolean trackPerDrug = true;
    private static boolean broadcastMessages = true;
    
    private static boolean stagedEnabled = false;
    private static boolean randomEnabled = false;
    
    // Store overdose effects
    private static final List<OverdoseEffect> defaultEffects = new ArrayList<>();
    private static final Map<String, List<OverdoseEffect>> drugSpecificEffects = new ConcurrentHashMap<>();
    private static final Map<String, List<OverdoseEffect>> stagedEffects = new ConcurrentHashMap<>();
    private static final List<OverdoseEffect> randomEffects = new ArrayList<>();
    
    // Track player overdose counts for staged effects
    private static final Map<UUID, Map<String, Integer>> drugOverdoseCounts = new ConcurrentHashMap<>();
    
    /**
     * Loads overdose configuration
     */
    public static void load(File dataFolder) {
        FileConfiguration config = com.drugs.config.DrugFamilyConfigs.view(dataFolder, "overdose");

        // Clear existing data
        defaultEffects.clear();
        drugSpecificEffects.clear();
        stagedEffects.clear();
        randomEffects.clear();
        
        enabled = config.getBoolean("settings.enabled", true);
        threshold = Math.max(1, config.getInt("settings.threshold", 3));
        boolean separate = config.getBoolean("settings.track-per-drug", true);
        if (!enabled || separate != trackPerDrug) drugOverdoseCounts.clear();
        trackPerDrug = separate;
        OverdoseAttempts.configure(enabled, trackPerDrug, config.getInt("settings.attempt-expiry", 30));
        broadcastMessages = config.getBoolean("settings.broadcast-messages", true);
        stagedEnabled = config.getBoolean("staged.enabled", false);
        randomEnabled = config.getBoolean("random_effects.enabled", false);

        // Load default effects
        ConfigurationSection defaultSection = config.getConfigurationSection("default");
        if (defaultSection != null) {
            defaultEffects.addAll(loadEffectsFromParent(defaultSection));
        }
        
        // Load drug-specific effects
        ConfigurationSection drugSpecificSection = config.getConfigurationSection("drug_specific");
        if (drugSpecificSection != null) {
            for (String drugId : drugSpecificSection.getKeys(false)) {
                ConfigurationSection drugSection = drugSpecificSection.getConfigurationSection(drugId);
                if (drugSection != null) {
                    drugSpecificEffects.put(drugId.toLowerCase(Locale.ROOT),
                            loadEffectsFromParent(drugSection));
                }
            }
        }
        
        // Load staged effects
        ConfigurationSection stagedSection = config.getConfigurationSection("staged");
        if (stagedSection != null) {
            for (String stage : stagedSection.getKeys(false)) {
                if (stage.equals("enabled")) continue;
                
                ConfigurationSection stageSection = stagedSection.getConfigurationSection(stage);
                if (stageSection != null) {
                    stagedEffects.put(stage.toLowerCase(Locale.ROOT),
                            loadEffectsFromParent(stageSection));
                }
            }
        }
        
        // Load random effects
        ConfigurationSection randomSection = config.getConfigurationSection("random_effects");
        if (randomSection != null) {
            randomEffects.addAll(loadEffectsFromParent(randomSection));
        }
        
        Bukkit.getLogger().info("[LumiDrugs] Loaded overdose effects configuration. Enabled: " + enabled);
    }
    
    /**
     * Helper method to load a list of effects from a parent configuration section
     */
    private static List<OverdoseEffect> loadEffectsFromParent(ConfigurationSection parent) {
        if (parent == null) return List.of();
        ConfigurationSection section = parent.getConfigurationSection("effects");
        if (section != null) return loadEffectList(section);
        List<OverdoseEffect> effects = new ArrayList<>();
        for (Map<?, ?> entry : parent.getMapList("effects")) {
            String type = entry.get("type") != null ? String.valueOf(entry.get("type")).toLowerCase(Locale.ROOT) : "";
            switch (type) {
                case "death" -> effects.add(new DeathEffect(entry.get("message") != null ? String.valueOf(entry.get("message")) : ""));
                case "effects" -> {
                    List<PotionEffect> potionEffects = new ArrayList<>();
                    Object rawPotions = entry.get("potion_effects");
                    if (rawPotions instanceof List<?> list) {
                        for (Object item : list) {
                            if (!(item instanceof Map<?, ?> map)) continue;
                            String effectName = map.get("effect") != null ? String.valueOf(map.get("effect")) : "";
                            int duration = map.get("duration") instanceof Number n ? n.intValue() : 200;
                            int amplifier = map.get("amplifier") instanceof Number n ? n.intValue() : 0;
                            PotionEffectType effectType = PotionEffectType.getByName(effectName);
                            if (effectType == null && "NAUSEA".equalsIgnoreCase(effectName)) {
                                effectType = PotionEffectType.getByName("CONFUSION");
                            }
                            if (effectType != null) {
                                potionEffects.add(new PotionEffect(effectType, duration, amplifier));
                            }
                        }
                    }
                    effects.add(new PotionEffectsEffect(potionEffects));
                }
                case "damage" -> {
                    double amount = entry.get("amount") instanceof Number n ? n.doubleValue() : 10;
                    String message = entry.get("message") != null ? String.valueOf(entry.get("message")) : "";
                    effects.add(new DamageEffect(amount, message));
                }
                case "message" -> {
                    String text = entry.get("text") != null ? String.valueOf(entry.get("text")) : "";
                    boolean broadcast = entry.get("broadcast") instanceof Boolean b && b;
                    effects.add(new MessageEffect(text, broadcast));
                }
                case "sound" -> {
                    String soundName = entry.get("sound") != null ? String.valueOf(entry.get("sound")) : "ENTITY_PLAYER_HURT";
                    float volume = entry.get("volume") instanceof Number n ? n.floatValue() : 1.0f;
                    float pitch = entry.get("pitch") instanceof Number n ? n.floatValue() : 1.0f;
                    addSound(effects, soundName, volume, pitch);
                }
                case "command" -> {
                    String command = entry.get("command") != null ? String.valueOf(entry.get("command")) : "";
                    boolean asConsole = !(entry.get("as_console") instanceof Boolean b) || b;
                    effects.add(new CommandEffect(command, asConsole));
                }
            }
        }
        return effects;
    }

    private static void addSound(List<OverdoseEffect> effects, String name, float volume, float pitch) {
        Sound sound = resolveSound(name);
        if (sound == null || !Float.isFinite(volume) || !Float.isFinite(pitch)) {
            Bukkit.getLogger().warning("[LumiDrugs] Invalid sound settings for " + name);
            return;
        }
        effects.add(new SoundEffect(sound, volume, pitch));
    }

    private static Sound resolveSound(String name) {
        String normalized = name.strip().toLowerCase(Locale.ROOT);
        NamespacedKey key = NamespacedKey.fromString(normalized);
        if (key == null) return null;
        Sound sound = Registry.SOUND_EVENT.get(key);
        if (sound != null || normalized.contains(":") || normalized.contains(".")) return sound;
        return LegacySounds.byName.get(normalized);
    }

    // Build the compatibility index only for configurations using old Bukkit constants.
    // Replacing every underscore with a dot would break names such as block.note_block.harp.
    private static final class LegacySounds {
        private static final Map<String, Sound> byName = new HashMap<>();

        static {
            for (Sound sound : Registry.SOUND_EVENT) {
                NamespacedKey key = Registry.SOUND_EVENT.getKey(sound);
                if (key != null && key.getNamespace().equals(NamespacedKey.MINECRAFT)) {
                    byName.put(key.getKey().replace('.', '_'), sound);
                }
            }
        }
    }

    private static List<OverdoseEffect> loadEffectList(ConfigurationSection section) {
        List<OverdoseEffect> effects = new ArrayList<>();
        
        if (section == null) return effects;
        
        for (String key : section.getKeys(false)) {
            ConfigurationSection effectSection = section.getConfigurationSection(key);
            if (effectSection == null) continue;
            
            String type = effectSection.getString("type", "").toLowerCase(Locale.ROOT);
            
            switch (type) {
                case "death":
                    effects.add(new DeathEffect(effectSection.getString("message", "")));
                    break;
                    
                case "effects":
                    List<PotionEffect> potionEffects = new ArrayList<>();
                    ConfigurationSection potionSection = effectSection.getConfigurationSection("potion_effects");
                    if (potionSection != null) {
                        for (String potionKey : potionSection.getKeys(false)) {
                            ConfigurationSection effectConfig = potionSection.getConfigurationSection(potionKey);
                            if (effectConfig == null) continue;
                            
                            String effectName = effectConfig.getString("effect", "");
                            int duration = effectConfig.getInt("duration", 200);
                            int amplifier = effectConfig.getInt("amplifier", 0);
                            
                            try {
                                PotionEffectType effectType = PotionEffectType.getByName(effectName);
                                if (effectType != null) {
                                    potionEffects.add(new PotionEffect(effectType, duration, amplifier));
                                }
                            } catch (Exception e) {
                                Bukkit.getLogger().warning("[LumiDrugs] Invalid potion effect: " + effectName);
                            }
                        }
                    }
                    effects.add(new PotionEffectsEffect(potionEffects));
                    break;
                    
                case "damage":
                    double amount = effectSection.getDouble("amount", 10);
                    String message = effectSection.getString("message", "");
                    effects.add(new DamageEffect(amount, message));
                    break;
                    
                case "message":
                    String text = effectSection.getString("text", "");
                    boolean broadcast = effectSection.getBoolean("broadcast", false);
                    effects.add(new MessageEffect(text, broadcast));
                    break;
                    
                case "sound":
                    String soundName = effectSection.getString("sound", "ENTITY_PLAYER_HURT");
                    float volume = (float) effectSection.getDouble("volume", 1.0);
                    float pitch = (float) effectSection.getDouble("pitch", 1.0);
                    addSound(effects, soundName, volume, pitch);
                    break;
                    
                case "command":
                    String command = effectSection.getString("command", "");
                    boolean asConsole = effectSection.getBoolean("as_console", true);
                    effects.add(new CommandEffect(command, asConsole));
                    break;
            }
        }
        
        return effects;
    }
    
    /**
     * Processes an overdose for a player
     * 
     * @param player The player who overdosed
     * @param drugId The drug that caused the overdose
     * @param attemptCount How many times they've tried to use at max tolerance
     * @return true if the overdose killed the player
     */
    public static boolean processOverdose(Player player, String drugId, int attemptCount) {
        if (!enabled || attemptCount < threshold) return false;

        // Determine which effects to apply
        List<OverdoseEffect> effectsToApply = new ArrayList<>();
        
        // Check for drug-specific effects first
        String id = drugId.toLowerCase(Locale.ROOT);
        var specific = drugSpecificEffects.get(id);
        if (specific != null) {
            effectsToApply.addAll(specific);
        }
        // Check for staged effects if enabled
        else if (stagedEnabled) {
            String key = trackPerDrug ? id : "";
            int relevantCount = drugOverdoseCounts.computeIfAbsent(player.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                    .merge(key, 1, Integer::sum);
            String stage;
            
            if (relevantCount == 1) {
                stage = "first";
            } else if (relevantCount == 2) {
                stage = "second";
            } else {
                stage = "third";
            }
            
            if (stagedEffects.containsKey(stage)) {
                effectsToApply.addAll(stagedEffects.get(stage));
            }
        }
        // Check for random effects if enabled
        else if (randomEnabled && !randomEffects.isEmpty()) {
            // Pick a random effect
            effectsToApply.add(randomEffects.get(new Random().nextInt(randomEffects.size())));
        }
        // Fall back to default effects
        else if (!defaultEffects.isEmpty()) {
            effectsToApply.addAll(defaultEffects);
        }
        // No configured overdose effects means no fatal result.
        else {
            return false;
        }
        
        // Run configured messages and other effects even when death is listed first.
        boolean shouldDie = false;
        for (OverdoseEffect effect : effectsToApply) {
            if (effect.apply(player, drugId)) {
                shouldDie = true;
            }
        }
        if (shouldDie && !player.isDead()) player.setHealth(0);
        if (player.isDead()) return true; // Damage effects can also be fatal.

        var plugin = DrugsV2.getInstance();
        if (plugin != null && plugin.getSensoryEffectManager() != null) {
            plugin.getSensoryEffectManager().triggerVomit(player);
        }
        return false;
    }
    
    static boolean isEnabled() {
        return enabled;
    }

    public static int getThreshold() {
        return threshold;
    }

    /**
     * Resets overdose counts for a player
     */
    public static void resetOverdoseCounts(Player player) {
        UUID uuid = player.getUniqueId();
        OverdoseAttempts.reset(uuid);
        drugOverdoseCounts.remove(uuid);
    }
    
    /**
     * Base interface for overdose effects
     */
    private interface OverdoseEffect {
        /**
         * Applies the effect to a player
         * @param player The player
         * @param drugId The drug ID
         * @return true if this effect should kill the player
         */
        boolean apply(Player player, String drugId);
    }
    
    /**
     * Effect that kills the player
     */
    private static class DeathEffect implements OverdoseEffect {
        private final String message;
        
        public DeathEffect(String message) {
            this.message = message;
        }
        
        @Override
        public boolean apply(Player player, String drugId) {
            if (broadcastMessages && !message.isEmpty()) {
                String formattedMsg = ChatColor.translateAlternateColorCodes('&', 
                        message.replace("%player%", player.getName())
                               .replace("%drug%", drugId));
                Bukkit.broadcastMessage(formattedMsg);
            }
            
            return true;
        }
    }
    
    /**
     * Effect that applies potion effects
     */
    private static class PotionEffectsEffect implements OverdoseEffect {
        private final List<PotionEffect> effects;
        
        public PotionEffectsEffect(List<PotionEffect> effects) {
            this.effects = effects;
        }
        
        @Override
        public boolean apply(Player player, String drugId) {
            for (PotionEffect effect : effects) {
                DrugStatusTracker.applyEffect(player, drugId, effect);
            }
            return false;
        }
    }
    
    /**
     * Effect that damages the player
     */
    private static class DamageEffect implements OverdoseEffect {
        private final double amount;
        private final String message;
        
        public DamageEffect(double amount, String message) {
            this.amount = amount;
            this.message = message;
        }
        
        @Override
        public boolean apply(Player player, String drugId) {
            if (!message.isEmpty()) {
                String formattedMsg = ChatColor.translateAlternateColorCodes('&', 
                        message.replace("%player%", player.getName())
                               .replace("%drug%", drugId));
                player.sendMessage(formattedMsg);
            }
            
            player.damage(amount);
            return false;
        }
    }
    
    /**
     * Effect that sends a message
     */
    private static class MessageEffect implements OverdoseEffect {
        private final String text;
        private final boolean broadcast;
        
        public MessageEffect(String text, boolean broadcast) {
            this.text = text;
            this.broadcast = broadcast;
        }
        
        @Override
        public boolean apply(Player player, String drugId) {
            String formattedMsg = ChatColor.translateAlternateColorCodes('&', 
                    text.replace("%player%", player.getName())
                         .replace("%drug%", drugId));
            
            if (broadcast) {
                Bukkit.broadcastMessage(formattedMsg);
            } else {
                player.sendMessage(formattedMsg);
            }
            
            return false;
        }
    }
    
    /**
     * Effect that plays a sound
     */
    private static class SoundEffect implements OverdoseEffect {
        private final Sound sound;
        private final float volume;
        private final float pitch;
        
        public SoundEffect(Sound sound, float volume, float pitch) {
            this.sound = sound;
            this.volume = volume;
            this.pitch = pitch;
        }
        
        @Override
        public boolean apply(Player player, String drugId) {
            player.playSound(player.getLocation(), sound, volume, pitch);
            return false;
        }
    }
    
    /**
     * Effect that executes a command
     */
    private static class CommandEffect implements OverdoseEffect {
        private final String command;
        private final boolean asConsole;
        
        public CommandEffect(String command, boolean asConsole) {
            this.command = command;
            this.asConsole = asConsole;
        }
        
        @Override
        public boolean apply(Player player, String drugId) {
            String formattedCmd = command.replace("%player%", player.getName())
                                        .replace("%drug%", drugId);
            
            if (asConsole) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), formattedCmd);
            } else {
                player.performCommand(formattedCmd);
            }
            
            return false;
        }
    }
} 