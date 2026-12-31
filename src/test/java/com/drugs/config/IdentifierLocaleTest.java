package com.drugs.config;

import com.drugs.DrugsV2;
import com.drugs.addiction.AddictionManager;
import com.drugs.commands.DrugsTabCompleter;
import com.drugs.growing.CannabisPlantRegistry;
import com.drugs.items.DrugItemMetadata;
import com.drugs.strains.StrainConfigLoader;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ResourceLock(Resources.LOCALE)
class IdentifierLocaleTest {
    @TempDir Path directory;
    private final Player player = mock(Player.class);
    private final UUID id = UUID.randomUUID();
    private Locale original;

    @BeforeEach void switchLanguage() {
        original = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        when(player.getUniqueId()).thenReturn(id);
    }

    @AfterEach void reset() {
        Locale.setDefault(original);
        ToleranceTracker.resetAllTolerance(player);
    }

    @Test void theSamePlayerAndItemUseOneCounterAcrossLocales() {
        ToleranceTracker.onDrugUse(player, "MINT");
        assertEquals(1, ToleranceTracker.getToleranceLevel(player, "mint"));
        Locale.setDefault(Locale.ENGLISH);
        ToleranceTracker.onDrugUse(player, "mint");
        assertEquals(2, ToleranceTracker.getToleranceLevel(player, "MINT"));
        assertEquals(java.util.Set.of("mint"), ToleranceTracker.getTrackedDrugs(player));
    }

    @Test void itemMetadataUsesTheSameKeysAsTheRegistry() {
        var plugin = mock(DrugsV2.class);
        when(plugin.getName()).thenReturn("LumiDrugs");
        when(plugin.namespace()).thenReturn("lumidrugs");
        var meta = mock(ItemMeta.class);
        var data = mock(PersistentDataContainer.class);
        when(meta.getPersistentDataContainer()).thenReturn(data);
        try (var plugins = mockStatic(DrugsV2.class)) {
            plugins.when(DrugsV2::getInstance).thenReturn(plugin);
            DrugItemMetadata.setDrugId(meta, "MINT");
            DrugItemMetadata.setStrainId(meta, "LIME");
            verify(data).set(new NamespacedKey("lumidrugs", "drug_id"), PersistentDataType.STRING, "mint");
            verify(data).set(new NamespacedKey("lumidrugs", "strain_id"), PersistentDataType.STRING, "lime");
        }
    }

    @Test void persistedRecordsCanBeReadBackAfterChangingServerLanguage() throws Exception {
        var file = directory.resolve("addiction_data.yml");
        Files.writeString(file, "players:\n  " + id + ":\n    MINT:\n      points: 3.5\n");
        var plugin = mock(DrugsV2.class);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getScheduler).thenReturn(mock(BukkitScheduler.class));
            AddictionManager.init(plugin);
            try {
                assertNotNull(AddictionManager.getState(player, "mint"));
                assertEquals(3.5, AddictionManager.getState(player, "mint").getPoints());
            } finally {
                AddictionManager.shutdown();
            }
            Locale.setDefault(Locale.ENGLISH);
            assertEquals(3.5, YamlFileLoader.read(file).getDouble("players." + id + ".mint.points"));
        }
    }

    @Test void plantIdentifiersStayStableOnDiskAndInLookups() {
        var world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        var location = new Location(world, -8, 63, 8);
        CannabisPlantRegistry.init(directory.toFile());
        CannabisPlantRegistry.setPlant(location, "LIME");
        CannabisPlantRegistry.save();
        Locale.setDefault(Locale.ENGLISH);
        CannabisPlantRegistry.load();
        assertEquals("lime", CannabisPlantRegistry.getPlant(location));
    }

    @Test void upperCasePrefixesAndCategoryIdsMatch() {
        var matches = new DrugsTabCompleter().onTabComplete(player, null, "drugs", new String[]{"GI"});
        assertTrue(matches.contains("give"));
        assertTrue(StrainConfigLoader.isCannabisDrug("EDIBLE"));
    }
}
