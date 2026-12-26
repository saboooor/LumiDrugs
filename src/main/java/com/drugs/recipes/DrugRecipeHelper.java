package com.drugs.recipes;

import com.drugs.drug.DrugEffectProfile;
import com.drugs.drug.DrugRegistry;
import com.drugs.growing.DrugGrowing;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.*;
import org.bukkit.plugin.Plugin;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Loads crafting and block processing recipes from a family file’s recipe section
 */
public class DrugRecipeHelper {
    private static final Set<NamespacedKey> registered = new LinkedHashSet<>();

    private static void register(NamespacedKey key, Recipe recipe) {
        RecipeUpdates.replace(key, recipe);
        registered.add(key);
    }

    /** Remove only keys actually registered for the previous family definitions. */
    public static void removeRecipes(Plugin plugin, Set<String> ids) {
        if (ids.isEmpty()) return;
        // Another registry may already have replaced a retired ID in this reload batch.
        removeMatching(key -> key.getNamespace().equals(plugin.namespace()) && ids.contains(key.getKey())
                && !RecipeUpdates.hasPendingReplacement(key));
    }

    public static void clear() {
        removeMatching(key -> true);
    }

    private static void removeMatching(Predicate<NamespacedKey> matches) {
        RecipeUpdates.begin();
        try {
            registered.removeIf(key -> {
                if (!matches.test(key)) return false;
                RecipeUpdates.remove(key);
                return true;
            });
        } finally {
            RecipeUpdates.end();
        }
    }

    /**
     * Registers a crafting or processing recipe from config for a given drug.
     *
     * Expected format in a family file’s recipe section:
     *   drug_id:
     *     shape:
     *       - " A "
     *       - "BCB"
     *       - " D "
     *     ingredients:
     *       A: SUGAR
     *       B: BONE
     *       C: GHAST_TEAR
     *       D: APPLE
     *
     * @param id     The internal drug ID (e.g. "heroin")
     * @param section The section for this drug in a family file’s recipe section
     * @param plugin The plugin instance for key registration
     */
    public static void registerDrugRecipe(String id, ConfigurationSection section, Plugin plugin) {
        if (section == null || ProductionRecipes.manages(id)) return;

        Bukkit.getLogger().info("[LumiDrugs] Attempting to register recipe for: " + id);

        // Build the result item
        DrugEffectProfile profile = DrugRegistry.getProfileById(id);
        if (profile == null) return;

        ItemStack result = profile.createItem(1);
        registerItemRecipe(id, section, result, plugin);
    }

    public static void registerItemRecipe(String id, ConfigurationSection section, ItemStack result, Plugin plugin) {
        if (section == null || result == null || ProductionRecipes.manages(id)) return;

        String type = section.getString("type", "crafting").toLowerCase(java.util.Locale.ROOT);
        if (type.equals("production")) return;
        NamespacedKey key = new NamespacedKey(plugin, id.toLowerCase(Locale.ROOT));
        if (!type.equals("crafting")) {
            String crop = section.getString("input-crop", DrugGrowing.requirement(id));
            if (crop == null || DrugGrowing.crop(crop) == null) return;
            RecipeChoice input = com.drugs.drug.DrugPurity.exactChoice(DrugGrowing.harvest(crop, null));
            int ticks = Math.max(1, section.getInt("cooking-time", 200));
            float experience = Math.max(0, (float) section.getDouble("experience", 0.1));
            Recipe processing = switch (type) {
                case "furnace" -> new FurnaceRecipe(key, result, input, experience, ticks);
                case "smoker" -> new SmokingRecipe(key, result, input, experience, ticks);
                case "blast-furnace" -> new BlastingRecipe(key, result, input, experience, ticks);
                case "campfire" -> new CampfireRecipe(key, result, input, experience, ticks);
                case "stonecutter" -> new StonecuttingRecipe(key, result, input);
                default -> throw new IllegalArgumentException("Unknown recipe type: " + type);
            };
            register(key, processing);
            return;
        }
        var shape = section.getStringList("shape");
        if (shape.size() != 3) return;

        ShapedRecipe recipe = new ShapedRecipe(key, result);
        recipe.shape(shape.toArray(new String[0]));

        // Set each character as a material
        ConfigurationSection ingredients = section.getConfigurationSection("ingredients");
        if (ingredients == null) return;

        for (String symbol : ingredients.getKeys(false)) {
            String matName = ingredients.getString(symbol);
            Material mat = Material.matchMaterial(matName);
            if (mat != null) {
                recipe.setIngredient(symbol.charAt(0), mat);
            }
        }

        String crop = DrugGrowing.requirement(id);
        if (crop != null) {
            // Require the configured harvested crop ingredient.
            char required = 0;
            for (String symbol : ingredients.getKeys(false)) {
                if (shape.stream().noneMatch(row -> row.indexOf(symbol.charAt(0)) >= 0)) continue;
                if (Material.matchMaterial(ingredients.getString(symbol)) == DrugGrowing.material(crop)) {
                    required = symbol.charAt(0);
                    break;
                }
            }
            if (required == 0) return;
            recipe.setIngredient(required, DrugGrowing.material(crop));
        }
        if (id.equals("vape")) {
            ItemStack nicotine = DrugRegistry.getDrugItem("nicotine", 1);
            if (nicotine == null) return;
            recipe.setIngredient('S', new RecipeChoice.ExactChoice(nicotine));
        }
        register(key, recipe);
    }
}
