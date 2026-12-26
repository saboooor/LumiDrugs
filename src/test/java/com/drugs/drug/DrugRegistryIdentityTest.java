package com.drugs.drug;

import com.drugs.items.DrugItemMetadata;
import org.bukkit.Bukkit;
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
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DrugRegistryIdentityTest {
    @TempDir Path directory;
    private final Plugin plugin = mock(Plugin.class);

    @BeforeEach void register() throws IOException {
        Files.writeString(Files.createDirectories(directory.resolve("drugs")).resolve("test.yml"), """
                drugs:
                  an:
                    item: {material: SUGAR}
                  c0:
                    item: {material: SUGAR}
                """);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        try (var bukkit = mockStatic(Bukkit.class); var items = mockConstruction(ItemStack.class)) {
            bukkit.when(Bukkit::getLogger).thenReturn(Logger.getAnonymousLogger());
            DrugRegistry.startupSteps(plugin).forEach(step -> step.action().run());
        }
        assertEquals(2, DrugRegistry.getDrugCount());
    }

    @AfterEach void reset() {
        when(plugin.getDataFolder()).thenReturn(directory.resolve("empty").toFile());
        DrugRegistry.startupSteps(plugin);
    }

    @Test void collidingIdsRemainDistinct() {
        assertEquals("an".hashCode(), "c0".hashCode());
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            var first = item(Material.SUGAR);
            var second = item(Material.SUGAR);
            metadata.when(() -> DrugItemMetadata.getDrugId(first.getItemMeta())).thenReturn("an");
            metadata.when(() -> DrugItemMetadata.getDrugId(second.getItemMeta())).thenReturn("c0");
            assertSame(DrugRegistry.getProfileById("an"), DrugRegistry.getProfileFromItem(first));
            assertSame(DrugRegistry.getProfileById("c0"), DrugRegistry.getProfileFromItem(second));
        }
    }

    @Test void matchingDisplayNameCannotImpersonateTaggedItemOrHideIt() {
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            var tagged = item(Material.SUGAR);
            metadata.when(() -> DrugItemMetadata.getDrugId(tagged.getItemMeta())).thenReturn("an");
            var renamed = item(Material.SUGAR);
            var meta = renamed.getItemMeta();
            when(meta.hasDisplayName()).thenReturn(true);
            when(meta.getDisplayName()).thenReturn("an");
            assertNotNull(DrugRegistry.getProfileFromItem(tagged));
            assertNull(DrugRegistry.getProfileFromItem(renamed));
            when(meta.getDisplayName()).thenReturn("c0");
            assertNull(DrugRegistry.getProfileFromItem(renamed));
            metadata.when(() -> DrugItemMetadata.getDrugId(tagged.getItemMeta())).thenReturn("c0");
            assertSame(DrugRegistry.getProfileById("c0"), DrugRegistry.getProfileFromItem(tagged));
        }
    }

    @Test void readsMetadataOnceAndRequiresTheRegisteredMaterial() {
        try (var metadata = mockStatic(DrugItemMetadata.class)) {
            var stack = item(Material.SUGAR);
            var meta = stack.getItemMeta();
            metadata.when(() -> DrugItemMetadata.getDrugId(meta)).thenReturn("AN");
            clearInvocations(stack);
            assertNotNull(DrugRegistry.getProfileFromItem(stack));
            verify(stack).getItemMeta();
            verify(meta, never()).getDisplayName();
            when(stack.getType()).thenReturn(Material.PAPER);
            assertNull(DrugRegistry.getProfileFromItem(stack));
            assertNull(DrugRegistry.getProfileFromItem(null));
            assertNull(DrugRegistry.getProfileFromItem(mock(ItemStack.class)));
        }
    }

    private ItemStack item(Material type) {
        var stack = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        when(stack.getType()).thenReturn(type);
        when(stack.hasItemMeta()).thenReturn(true);
        when(stack.getItemMeta()).thenReturn(meta);
        return stack;
    }
}
