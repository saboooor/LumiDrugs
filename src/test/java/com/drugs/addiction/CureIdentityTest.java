package com.drugs.addiction;

import com.drugs.items.DrugItemMetadata;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CureIdentityTest {
    @TempDir Path folder;
    private final Plugin plugin = mock(Plugin.class);
    private final ItemStack item = mock(ItemStack.class);
    private final ItemMeta meta = mock(ItemMeta.class);

    @BeforeEach void load() throws IOException {
        Files.writeString(Files.createDirectories(folder.resolve("drugs")).resolve("test.yml"), """
                cures:
                  first: {material: PAPER, display-name: Remedy}
                  second: {material: PAPER, display-name: Remedy}
                  disabled: {material: PAPER, enabled: false}
                  action: {material: PAPER, item_enabled: false}
                """);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        try (var items = mockConstruction(ItemStack.class)) {
            AddictionConfigLoader.load(plugin);
            CureRegistry.init(plugin);
        }
        when(item.getType()).thenReturn(Material.PAPER);
        when(item.hasItemMeta()).thenReturn(true);
        when(item.getItemMeta()).thenReturn(meta);
        when(meta.hasDisplayName()).thenReturn(true);
        when(meta.getDisplayName()).thenReturn("Remedy");
    }

    @AfterEach void reset() {
        when(plugin.getDataFolder()).thenReturn(folder.resolve("empty").toFile());
        AddictionConfigLoader.load(plugin);
        CureRegistry.init(plugin);
    }

    @Test void aMatchingNameOnPlainPaperIsNotACure() {
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            assertNull(CureRegistry.getProfileFromItem(item));
            assertFalse(CureRegistry.getProfileById("first").matches(item));
        }
    }

    @Test void tagDisambiguatesIdenticalNamesAndSurvivesRenaming() {
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn("second");
            var second = CureRegistry.getProfileById("second");
            assertSame(second, CureRegistry.getProfileFromItem(item));
            when(meta.getDisplayName()).thenReturn("Renamed");
            assertTrue(second.matches(item));
            assertSame(second, CureRegistry.getProfileFromItem(item));
            when(item.getType()).thenReturn(Material.SUGAR);
            assertNull(CureRegistry.getProfileFromItem(item));
            assertFalse(second.matches(item));
        }
    }

    @Test void actionOnlyDisabledAndUnknownTagsAreRejected() {
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            for (String id : new String[]{"action", "disabled", "unknown"}) {
                metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn(id);
                assertNull(CureRegistry.getProfileFromItem(item));
            }
        }
    }

    @Test void aDrugWithTheSameIdAndMaterialCannotAlsoActAsACure() {
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            metadata.when(() -> DrugItemMetadata.getItemType(meta)).thenReturn("first");
            metadata.when(() -> DrugItemMetadata.getDrugId(meta)).thenReturn("first");
            assertNull(CureRegistry.getProfileFromItem(item));
            assertFalse(CureRegistry.getProfileById("first").matches(item));
        }
    }
}
