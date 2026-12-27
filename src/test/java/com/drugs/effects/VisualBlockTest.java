package com.drugs.effects;

import com.drugs.DrugsV2;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VisualBlockTest {
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final Block block = mock(Block.class);
    private final BlockData fake = mock(BlockData.class);
    private final BlockData real = mock(BlockData.class);
    private final Location location = new Location(world, 8, 64, 8);
    private final List<Runnable> restores = new ArrayList<>();
    private Runnable tick;
    private Runnable finish;

    @BeforeEach void setup() {
        var plugin = mock(DrugsV2.class);
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        // Make every random sample hit the same block to exercise overlapping requests.
        when(world.getBlockAt(any(Location.class))).thenReturn(block);
        when(block.getLocation()).thenAnswer(call -> location.clone());
        when(block.getBlockData()).thenReturn(real);
        var solid = mock(Material.class);
        when(solid.isSolid()).thenReturn(true);
        when(block.getType()).thenReturn(solid);
        var palette = mock(Material.class);
        when(palette.createBlockData()).thenReturn(fake);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenAnswer(call -> location.clone());
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), anyLong(), anyLong())).thenReturn(mock(BukkitTask.class));
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenAnswer(call -> {
            if (call.<Long>getArgument(2) == 60L) restores.add(call.getArgument(1));
            else finish = call.getArgument(1);
            return mock(BukkitTask.class);
        });
        var effect = new HallucinationSettings.Effect(HallucinationSettings.Type.PSYCHEDELIC,
                200, 0, 20, 1, false, false, List.of(palette), List.of(), 40, 0.3, 0, 0);
        try (var definitions = mockStatic(HallucinationSettings.class)) {
            definitions.when(() -> HallucinationSettings.forDrug("custom")).thenReturn(List.of(effect));
            new SensoryEffectManager(plugin).onDrugUse(player, "custom", 1);
        }
        var loop = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTaskTimer(eq(plugin), loop.capture(), eq(20L), eq(20L));
        tick = loop.getValue();
    }

    @Test void overlappingSamplesRestoreOnceAndTheLocationCanBeReused() {
        try (var bukkit = mockStatic(Bukkit.class)) {
            UUID id = world.getUID();
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            tick.run();
            tick.run();
            assertEquals(1, restores.size());
            verify(player).sendBlockChange(location, fake);
            restores.getFirst().run();
            verify(player).sendBlockChange(location, real);
            tick.run();
            assertEquals(2, restores.size());
            finish.run();
            restores.getLast().run();
            verify(player, times(2)).sendBlockChange(location, real);
        }
    }

    @Test void expiredLocationsAreNotReplayedAtEffectEnd() {
        try (var bukkit = mockStatic(Bukkit.class)) {
            UUID id = world.getUID();
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            tick.run();
            restores.forEach(Runnable::run);
            clearInvocations(player);
            finish.run();
            verify(player, never()).sendBlockChange(any(Location.class), any(BlockData.class));
        }
    }

    @Test void unloadedChunksAreNeverSampled() {
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        tick.run();
        verify(world, never()).getBlockAt(any(Location.class));
        assertTrue(restores.isEmpty());
    }

    @Test void teleportDoesNotReadTheOldWorldOrSendItsBlocks() {
        tick.run();
        assertFalse(restores.isEmpty());
        when(player.getWorld()).thenReturn(mock(World.class));
        clearInvocations(world);
        try (var bukkit = mockStatic(Bukkit.class)) {
            UUID id = world.getUID();
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            restores.forEach(Runnable::run);
        }
        verify(world, never()).getBlockAt(any(Location.class));
        verify(player, never()).sendBlockChange(any(Location.class), eq(real));
    }

    @Test void aChunkCanUnloadBeforeRestoration() {
        tick.run();
        assertFalse(restores.isEmpty());
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        clearInvocations(world);
        try (var bukkit = mockStatic(Bukkit.class)) {
            UUID id = world.getUID();
            bukkit.when(() -> Bukkit.getWorld(id)).thenReturn(world);
            restores.forEach(Runnable::run);
            finish.run();
        }
        verify(world, never()).getBlockAt(any(Location.class));
        verify(player, never()).sendBlockChange(any(Location.class), eq(real));
    }
}
