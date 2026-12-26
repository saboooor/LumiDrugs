package com.drugs.addiction;

import com.drugs.DrugsV2;
import com.drugs.items.DrugItemMetadata;
import com.drugs.recipes.DrugRecipeHelper;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Loads and registers cure items from drug family files and recipes.
 */
public class CureRegistry {

    private static final Map<String, CureProfile> cureProfiles = new HashMap<>();

    public static void init(Plugin plugin) {
        cureProfiles.clear();
        cureProfiles.putAll(AddictionConfigLoader.getCureProfiles());

        FileConfiguration recipes = plugin instanceof DrugsV2 dp ? dp.getRecipesConfig() : null;
        if (recipes == null) return;

        for (Map.Entry<String, CureProfile> entry : cureProfiles.entrySet()) {
            String cureId = entry.getKey();
            CureProfile profile = entry.getValue();
            if (!profile.isEnabled() || !profile.isItemEnabled()) {
                continue;
            }

            ConfigurationSection recipeSection = recipes.getConfigurationSection(cureId);
            if (recipeSection != null) {
                Bukkit.getLogger().info("[LumiDrugs] Registering cure recipe for: " + cureId);
                DrugRecipeHelper.registerItemRecipe(cureId, recipeSection, profile.createItem(1), plugin);
            }
        }
    }

    public static CureProfile getProfileById(String id) {
        if (id == null) return null;
        CureProfile profile = cureProfiles.get(id.toLowerCase(Locale.ROOT));
        return profile != null ? profile : AddictionConfigLoader.getCureProfile(id);
    }

    public static ItemStack getCureItem(String id, int amount) {
        CureProfile profile = getProfileById(id);
        if (profile == null || !profile.isEnabled() || !profile.isItemEnabled()) return null;
        return profile.createItem(amount);
    }

    public static CureProfile getProfileFromItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String type = DrugItemMetadata.getItemType(item.getItemMeta());
        if (type == null) return null;
        CureProfile profile = cureProfiles.get(type.toLowerCase(Locale.ROOT));
        if (profile == null || !profile.isEnabled() || !profile.isItemEnabled()) return null;
        return item.getType() == profile.getMaterial() ? profile : null;
    }

    public static Set<String> getRegisteredCureNames() {
        return new HashSet<>(cureProfiles.keySet());
    }
}
