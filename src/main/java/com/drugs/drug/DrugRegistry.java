package com.drugs.drug;

import com.drugs.DrugsV2;
import com.drugs.bootstrap.PluginStartup;
import com.drugs.effects.EffectUtils;
import com.drugs.items.DrugItemMetadata;
import com.drugs.recipes.DrugRecipeHelper;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads all drug definitions and recipes from config files.
 * Provides access to drug profiles and item matching.
 */
public class DrugRegistry {

    // Stores all loaded drug profiles, keyed by their ID
    private static FileConfiguration itemSettings = new org.bukkit.configuration.file.YamlConfiguration();

    public static int setting(String path, int defaultValue) { return itemSettings.getInt(path, defaultValue); }

    private static final Map<String, DrugEffectProfile> drugProfiles = new ConcurrentHashMap<>();

    /**
     * Initializes all drug profiles and registers their recipes.
     *
     * @param plugin The plugin instance (for loading configs and namespaced keys)
     */
    public static void init(Plugin plugin) {
        FileConfiguration config = com.drugs.config.DrugFamilyConfigs.view(plugin.getDataFolder(), "items");
        com.drugs.effects.HallucinationSettings.load(plugin.getDataFolder());
        itemSettings = config;
        FileConfiguration recipes = plugin instanceof DrugsV2 dp ? dp.getRecipesConfig() : null;

        // Clear existing data
        DrugRecipeHelper.removeRecipes(plugin, drugProfiles.keySet());
        drugProfiles.clear();

        for (String key : new ArrayList<>(config.getKeys(false))) loadDrug(plugin, config, recipes, key);
        com.drugs.recipes.ProductionRecipes.register();
        Bukkit.getLogger().info("[LumiDrugs] Loaded " + drugProfiles.size() + " drugs");
    }

    public static List<PluginStartup.Step> startupSteps(Plugin plugin) {
        FileConfiguration config = com.drugs.config.DrugFamilyConfigs.view(plugin.getDataFolder(), "items");
        com.drugs.effects.HallucinationSettings.load(plugin.getDataFolder());
        itemSettings = config;
        FileConfiguration recipes = plugin instanceof DrugsV2 dp ? dp.getRecipesConfig() : null;
        DrugRecipeHelper.removeRecipes(plugin, drugProfiles.keySet());
        drugProfiles.clear();
        return config.getKeys(false).stream().map(key -> new PluginStartup.Step("drug recipe: " + key,
                () -> loadDrug(plugin, config, recipes, key))).toList();
    }

    private static void loadDrug(Plugin plugin, FileConfiguration config, FileConfiguration recipes, String key) {
        Bukkit.getLogger().info("[LumiDrugs] Loading drug config: " + key);

        ConfigurationSection section = config.getConfigurationSection(key);
        if (section == null) {
            Bukkit.getLogger().warning("[LumiDrugs] Skipping '" + key + "': config section is null.");
            return;
        }

        try {
            String name = key;
            Material configuredMaterial = Material.matchMaterial(section.getString("material", "SUGAR"));
            Material material = DrugItemMetadata.sanitizeMaterial(key, configuredMaterial, Material.SUGAR);
            String displayName = section.getString("display-name", "&fUnknown Drug");
            List<String> lore = section.getStringList("lore");
            List<PotionEffect> effects = EffectUtils.parsePotionEffects(section.getConfigurationSection("effects"));

            DrugEffectProfile profile = new DrugEffectProfile(name, effects, material, displayName, lore);
            drugProfiles.put(key.toLowerCase(Locale.ROOT), profile);
            Bukkit.getLogger().info("[LumiDrugs] Registered drug: " + key);

            // Register crafting recipe if it exists
            if (recipes != null) {
                ConfigurationSection recipeSection = recipes.getConfigurationSection(key);
                if (recipeSection != null) {
                    Bukkit.getLogger().info("[LumiDrugs] Registering recipe for: " + key);
                    DrugRecipeHelper.registerDrugRecipe(key, recipeSection, plugin);
                } else {
                    Bukkit.getLogger().warning("[LumiDrugs] No recipe found for: " + key);
                }
            }

        } catch (Exception e) {
            Bukkit.getLogger().severe("[LumiDrugs] Failed to load drug '" + key + "': " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Retrieves a profile by internal drug ID.
     */
    public static DrugEffectProfile getProfileById(String id) {
        return id == null ? null : drugProfiles.get(id.toLowerCase(Locale.ROOT));
    }

    public static boolean isDrugRegistered(String id) {
        return getProfileById(id) != null;
    }

    /**
     * Creates a drug item with specified amount.
     */
    public static ItemStack getDrugItem(String id, int amount) {
        DrugEffectProfile profile = getProfileById(id);
        if (profile == null) return null;
        return profile.createItem(amount);
    }

    public static ItemStack getDrugItem(String id, int amount, String strainId) {
        DrugEffectProfile profile = getProfileById(id);
        if (profile == null) return null;
        return profile.createItem(amount, strainId);
    }

    /** Match the persistent ID and material independently of display name and strain. */
    public static DrugEffectProfile getProfileFromItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = DrugItemMetadata.getDrugId(item.getItemMeta());
        DrugEffectProfile profile = getProfileById(id);
        return profile != null && profile.getMaterial() == item.getType() ? profile : null;
    }

    /**
     * Lists all registered drug IDs (for GUI or command use).
     */
    public static Set<String> getRegisteredDrugNames() {
        return new HashSet<>(drugProfiles.keySet()); // Return a copy to prevent modification
    }
    
    /**
     * Gets the number of registered drugs
     */
    public static int getDrugCount() {
        return drugProfiles.size();
    }
}
