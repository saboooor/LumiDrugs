package com.drugs.effects;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.UUID;

import static org.mockito.Mockito.*;

class PortalVisualTest {
    private final World world = mock(World.class);
    private final UUID worldId = UUID.randomUUID();
    private final Player player = mock(Player.class);
    private final BlockData real = mock(BlockData.class);
    private final BlockData portal = mock(BlockData.class);
    private final PortalVisual visual = new PortalVisual(portal);
    private final Location start = new Location(world, -1, 64, 2);
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach void setup() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        when(world.getUID()).thenReturn(worldId);
        when(world.isChunkLoaded(-1, 0)).thenReturn(true);
        var block = mock(Block.class);
        when(block.getBlockData()).thenReturn(real);
        when(world.getBlockAt(any(Location.class))).thenReturn(block);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, -0.1, 64.5, 2.1));
        visual.update(player, 0);
    }

    @AfterEach void close() { bukkit.close(); }

    @Test void subBlockMotionAndTurningOnlyRefreshOnceASecond() {
        when(player.getLocation()).thenReturn(new Location(world, -0.9, 64, 2.8, 120, 65));
        for (int tick = 2; tick < 20; tick += 2) visual.update(player, tick);
        verify(player).sendBlockChange(start, portal);
        visual.update(player, 20);
        verify(player, times(2)).sendBlockChange(start, portal);
        verify(player, never()).sendBlockChange(any(Location.class), eq(real));
        verify(world, never()).getBlockAt(any(Location.class));
    }

    @Test void movementRestoresTheOldBlockBeforeSendingTheNewOne() {
        var next = start.clone().add(0, 1, 0);
        when(player.getLocation()).thenReturn(next);
        visual.update(player, 2);
        visual.clear(player);
        visual.clear(player);
        var order = inOrder(player);
        order.verify(player).sendBlockChange(start, portal);
        order.verify(player).sendBlockChange(start, real);
        order.verify(player).sendBlockChange(next, portal);
        order.verify(player).sendBlockChange(next, real);
        verify(world, times(2)).getBlockAt(any(Location.class));
    }

    @Test void sameCoordinatesInAnotherWorldStillMoveThePortal() {
        var destination = mock(World.class);
        var next = new Location(destination, -1, 64, 2);
        when(player.getWorld()).thenReturn(destination);
        when(player.getLocation()).thenReturn(next);
        visual.update(player, 2);
        verify(player).sendBlockChange(next, portal);
        verify(world, never()).getBlockAt(any(Location.class));
        verify(player, never()).sendBlockChange(any(Location.class), eq(real));
    }

    @Test void cleanupSkipsUnloadedChunksAndWorlds() {
        when(world.isChunkLoaded(-1, 0)).thenReturn(false);
        visual.clear(player);
        visual.update(player, 2);
        when(world.isChunkLoaded(-1, 0)).thenReturn(true);
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(null);
        visual.clear(player);
        verify(world, never()).getBlockAt(any(Location.class));
        verify(player, never()).sendBlockChange(any(Location.class), eq(real));
    }
}
