package com.drugs.recipes;

import com.drugs.DrugsV2;
import com.drugs.addiction.AddictionConfigLoader;
import com.drugs.addiction.CureRegistry;
import com.drugs.drug.DrugRegistry;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

class FamilyRecipeReloadTest {
    @TempDir Path folder;

    @AfterEach void reset() {
        RecipeUpdates.begin();
        DrugRecipeHelper.clear();
        RecipeUpdates.reset();
    }

    @Test void deletingOneFamilyKeepsSharedRecipesUntilShutdown() {
        var plugin = mock(DrugsV2.class);
        when(plugin.getName()).thenReturn("LumiDrugs");
        when(plugin.namespace()).thenReturn("lumidrugs");
        var recipe = new YamlConfiguration();
        recipe.set("shape", java.util.List.of(" A ", " A ", " A "));
        recipe.set("ingredients.A", "SUGAR");
        var output = mock(ItemStack.class);
        try (var bukkit = mockStatic(Bukkit.class); var shaped = mockConstruction(ShapedRecipe.class)) {
            DrugRecipeHelper.registerItemRecipe("bong", recipe, output, plugin);
            DrugRecipeHelper.registerItemRecipe("custom", recipe, output, plugin);
            bukkit.clearInvocations();
            DrugRecipeHelper.removeRecipes(plugin, java.util.Set.of("custom", "missing"));
            bukkit.verify(() -> Bukkit.removeRecipe(new NamespacedKey("lumidrugs", "custom"), false));
            bukkit.verify(() -> Bukkit.removeRecipe(any(), eq(false)), times(1));
            bukkit.clearInvocations();
            DrugRecipeHelper.clear();
            bukkit.verify(() -> Bukkit.removeRecipe(new NamespacedKey("lumidrugs", "bong"), false));
            bukkit.verify(() -> Bukkit.removeRecipe(any(), eq(false)), times(1));
        }
    }

    @Test void deletedDrugAndDisabledCureLoseTheirRecipesInOneUpdate() throws IOException {
        Path family = Files.createDirectories(folder.resolve("drugs")).resolve("custom.yml");
        Files.writeString(family, """
                drugs:
                  sample:
                    item: {material: SUGAR}
                cures:
                  remedy: {material: PAPER}
                """);
        var plugin = mock(DrugsV2.class);
        when(plugin.getName()).thenReturn("LumiDrugs");
        when(plugin.namespace()).thenReturn("lumidrugs");
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var recipes = new YamlConfiguration();
        for (String id : new String[]{"sample", "remedy"}) {
            recipes.set(id + ".shape", java.util.List.of(" A ", " A ", " A "));
            recipes.set(id + ".ingredients.A", "SUGAR");
        }
        when(plugin.getRecipesConfig()).thenReturn(recipes);

        try (var bukkit = mockStatic(Bukkit.class); var production = mockStatic(ProductionRecipes.class);
             var stacks = mockConstruction(ItemStack.class, (item, context) -> when(item.clone()).thenReturn(item));
             var shaped = mockConstruction(ShapedRecipe.class)) {
            bukkit.when(Bukkit::getLogger).thenReturn(Logger.getAnonymousLogger());
            reload(plugin);
            bukkit.verify(() -> Bukkit.addRecipe(any(), eq(false)), times(2));
            bukkit.clearInvocations();

            Files.writeString(family, "cures:\n  remedy: {material: PAPER, enabled: false}\n");
            reload(plugin);
            bukkit.verify(() -> Bukkit.removeRecipe(new NamespacedKey("lumidrugs", "sample"), false));
            bukkit.verify(() -> Bukkit.removeRecipe(new NamespacedKey("lumidrugs", "remedy"), false));
            bukkit.verify(() -> Bukkit.addRecipe(any(), anyBoolean()), never());
            bukkit.verify(Bukkit::updateRecipes);
            bukkit.clearInvocations();

            Files.delete(family);
            reload(plugin);
            bukkit.verify(() -> Bukkit.removeRecipe(any(), anyBoolean()), never());
            bukkit.verify(Bukkit::updateRecipes, never());

            // Reusing a former drug ID for a cure must publish the new recipe in the same reload.
            Files.writeString(family, "drugs:\n  sample:\n    item: {material: SUGAR}\n");
            reload(plugin);
            bukkit.clearInvocations();
            Files.writeString(family, "cures:\n  sample: {material: PAPER}\n");
            reload(plugin);
            bukkit.verify(() -> Bukkit.removeRecipe(new NamespacedKey("lumidrugs", "sample"), false));
            bukkit.verify(() -> Bukkit.addRecipe(shaped.constructed().getLast(), false));
            bukkit.verify(Bukkit::updateRecipes);
            bukkit.clearInvocations();
            Files.delete(family);
            reload(plugin);
            bukkit.verify(() -> Bukkit.removeRecipe(new NamespacedKey("lumidrugs", "sample"), false));
            bukkit.verify(() -> Bukkit.addRecipe(any(), anyBoolean()), never());
        }
    }

    private void reload(DrugsV2 plugin) {
        RecipeUpdates.begin();
        try {
            AddictionConfigLoader.load(plugin);
            CureRegistry.init(plugin);
            DrugRegistry.init(plugin);
        } finally {
            RecipeUpdates.end();
        }
    }
}
