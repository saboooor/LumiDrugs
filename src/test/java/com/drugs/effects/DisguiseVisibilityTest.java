package com.drugs.effects;

import com.drugs.DrugsV2;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DisguiseVisibilityTest {
    private final DrugsV2 plugin = mock(DrugsV2.class);
    private final Server server = mock(Server.class);
    private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final BlockDisplay display = mock(BlockDisplay.class);
    private final SalviaEffectManager disguises = new SalviaEffectManager(plugin);

    @BeforeEach void setUp() {
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 5, 64, 0));
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        when(server.getPlayer(id)).thenReturn(player);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenReturn(mock(BukkitTask.class));
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), anyLong(), anyLong())).thenReturn(mock(BukkitTask.class));
        when(world.spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any()))
                .thenAnswer(call -> {
                    Consumer<BlockDisplay> initialize = call.getArgument(2);
                    initialize.accept(display);
                    return display;
                });
        when(display.isValid()).thenReturn(true);
    }

    @AfterEach void cleanUp() {
        disguises.cleanupAll();
    }

    @Test void unrelatedQuitAndCancelledPendingDisguiseLeaveVisibilityAlone() {
        var event = mock(PlayerQuitEvent.class);
        when(event.getPlayer()).thenReturn(player);
        disguises.onPlayerQuit(event);
        schedule();
        disguises.onPlayerQuit(event);
        assertFalse(disguises.hasEffect(player));
        verify(player, never()).setInvisible(anyBoolean());
    }

    @Test void anAlreadyInvisiblePlayerStaysInvisible() {
        when(player.isInvisible()).thenReturn(true);
        schedule().run();
        disguises.cleanupAll();
        verify(display).remove();
        verify(player, never()).setInvisible(anyBoolean());
    }

    @Test void hideOnlyForTheActiveLifetimeAndRestoreOnDisconnect() {
        Runnable start = schedule();
        verify(player, never()).setInvisible(anyBoolean());
        start.run();
        verify(display).setPersistent(false);
        verify(player).setInvisible(true);
        var event = mock(PlayerQuitEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(player.isOnline()).thenReturn(false);
        disguises.onPlayerQuit(event);
        verify(player).setInvisible(false);
        verify(display).remove();
        assertFalse(disguises.hasEffect(player));
    }

    @Test void schedulerFailureAfterHidingAlsoRollsBackTheDisplay() {
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), anyLong(), anyLong()))
                .thenThrow(new IllegalStateException("scheduler stopped"));
        assertDoesNotThrow(schedule()::run);
        verify(player).setInvisible(true);
        verify(player).setInvisible(false);
        verify(display).remove();
        assertFalse(disguises.hasEffect(player));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedMovementDoesNotLeaveThePlayerInvisibleAwayFromTheDisplay(boolean throwsException) {
        var movementResult = when(display.teleport(any(Location.class))).thenReturn(true);
        if (throwsException) movementResult.thenThrow(new IllegalStateException("cannot move display"));
        else movementResult.thenReturn(false);
        schedule().run();
        var movement = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTaskTimer(eq(plugin), movement.capture(), eq(2L), eq(2L));
        movement.getValue().run();
        assertTrue(disguises.hasEffect(player));
        movement.getValue().run();
        assertFalse(disguises.hasEffect(player));
        verify(player).setInvisible(false);
        verify(display).remove();
    }

    @Test void failedSpawnLeavesNoPendingEffectOrVisibilityChange() {
        doThrow(new IllegalStateException("spawn cancelled")).when(world)
                .spawn(any(Location.class), eq(BlockDisplay.class), ArgumentMatchers.<Consumer<BlockDisplay>>any());
        assertDoesNotThrow(schedule()::run);
        assertFalse(disguises.hasEffect(player));
        verify(player, never()).setInvisible(anyBoolean());
    }

    private Runnable schedule() {
        try (var bukkit = mockStatic(Bukkit.class)) {
            disguises.startEffect(player, 40, 100, mock(Material.class));
        }
        var task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTaskLater(eq(plugin), task.capture(), eq(40L));
        return task.getValue();
    }
}
