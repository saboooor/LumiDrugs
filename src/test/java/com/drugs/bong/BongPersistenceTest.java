package com.drugs.bong;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BongPersistenceTest {
    @TempDir Path folder;

    @Test void lateWorldSurvivesStartupChecksAndAnotherSaveBeforeChunkRestoration() {
        UUID worldId = UUID.randomUUID();
        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        var anchor = new Location(world, -17, 64, 31);
        UUID display = UUID.randomUUID(), interaction = UUID.randomUUID();
        var listener = mock(BongListener.class);
        try (var bukkit = mockStatic(Bukkit.class)) {
            BongRegistry.init(folder.toFile());
            BongRegistry.put(anchor, new BongRegistry.BongData(anchor, 45, List.of(display), interaction, 7));
            BongRegistry.save();
            BongRegistry.load();
            BongRegistry.respawnMissing(listener);
            verifyNoInteractions(listener);
            BongRegistry.save();
            BongRegistry.load();

            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            var restored = BongRegistry.get(anchor);
            assertNotNull(restored);
            assertEquals(7, restored.getDurability());
            assertSame(restored, BongRegistry.findByInteraction(interaction));
            assertSame(restored, BongRegistry.findByEntity(display));
            var chunk = mock(Chunk.class);
            when(chunk.getWorld()).thenReturn(world);
            when(chunk.getX()).thenReturn(-2);
            when(chunk.getZ()).thenReturn(1);
            BongRegistry.restoreChunk(chunk, listener);
            verify(listener).spawnOrReplace(anchor, 45, 7);
            BongRegistry.remove(anchor);
        }
    }

    @Test void supportChecksDoNotReadBlocksInAnUnloadedChunk() throws Exception {
        UUID worldId = UUID.randomUUID();
        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        var anchor = new Location(world, 48, 64, -1);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            BongRegistry.init(folder.toFile());
            var placed = new BongRegistry.BongData(anchor, 0, List.of(), null, 5);
            BongRegistry.put(anchor, placed);
            var cleanup = BongListener.class.getDeclaredMethod("cleanupUnsupportedBongs");
            cleanup.setAccessible(true);
            cleanup.invoke(mock(BongListener.class, CALLS_REAL_METHODS));
            verify(world).isChunkLoaded(3, -1);
            verify(world, never()).getBlockAt(any(Location.class));
            assertSame(placed, BongRegistry.get(anchor));
            BongRegistry.remove(anchor);
        }
    }

    @Test void restorationAndCleanupWaitForPersistedEntities() throws Exception {
        var world = mock(World.class);
        var id = UUID.randomUUID();
        when(world.getUID()).thenReturn(id);
        var anchor = new Location(world, 1, 65, -1);
        var chunk = mock(Chunk.class);
        when(world.isChunkLoaded(0, -1)).thenReturn(true);
        when(world.getChunkAt(anchor)).thenReturn(chunk);
        var listener = mock(BongListener.class);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            BongRegistry.init(folder.toFile());
            var placed = new BongRegistry.BongData(anchor, 90, List.of(UUID.randomUUID()), UUID.randomUUID(), 4);
            BongRegistry.put(anchor, placed);

            BongRegistry.respawnMissing(listener);
            verifyNoInteractions(listener);
            var cleanup = BongListener.class.getDeclaredMethod("cleanupUnsupportedBongs");
            cleanup.setAccessible(true);
            cleanup.invoke(mock(BongListener.class, CALLS_REAL_METHODS));
            verify(world, never()).getBlockAt(any(Location.class));
            assertSame(placed, BongRegistry.get(anchor));

            when(chunk.isEntitiesLoaded()).thenReturn(true);
            BongRegistry.respawnMissing(listener);
            verify(listener).spawnOrReplace(anchor, 90, 4);
            BongRegistry.remove(anchor);
        }
    }
}
