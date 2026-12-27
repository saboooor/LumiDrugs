package com.drugs.effects;

import com.drugs.DrugsV2;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SensoryTaskTest {
    private record Scheduled(Runnable action, BukkitTask handle) {}
    private final List<Scheduled> delayed = new ArrayList<>();
    private final BukkitTask loop = mock(BukkitTask.class);
    private final DrugsV2 plugin = mock(DrugsV2.class);
    private final SensoryEffectManager effects = new SensoryEffectManager(plugin);
    private final Player player = mock(Player.class);

    @BeforeEach void setup() {
        var server = mock(Server.class);
        var scheduler = mock(BukkitScheduler.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), anyLong(), anyLong())).thenReturn(loop);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenAnswer(call -> {
            var task = new Scheduled(call.getArgument(1), mock(BukkitTask.class));
            delayed.add(task);
            return task.handle();
        });
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
    }

    private void startDelayedEffect() {
        var effect = new HallucinationSettings.Effect(HallucinationSettings.Type.PARANOIA,
                100, 10, 40, 1, false, false, List.of(), List.of(), 40, 0.3, 0, 0);
        try (var settings = mockStatic(HallucinationSettings.class)) {
            settings.when(() -> HallucinationSettings.forDrug("custom")).thenReturn(List.of(effect));
            effects.onDrugUse(player, "custom", 1);
        }
    }

    @Test void completedTimersAreReleasedBeforeTheNextEffect() {
        startDelayedEffect();
        delayed.getFirst().action().run();
        assertEquals(2, delayed.size());
        delayed.get(1).action().run();
        startDelayedEffect();
        effects.cleanupAll();
        verify(loop, times(1)).cancel();
        verify(delayed.getFirst().handle(), never()).cancel();
        verify(delayed.get(1).handle(), never()).cancel();
        verify(delayed.getLast().handle()).cancel();
    }

    @Test void cleanupCancelsTheActiveLoopAndItsExpiryExactlyOnce() {
        startDelayedEffect();
        delayed.getFirst().action().run();
        effects.cleanupPlayer(player.getUniqueId());
        effects.cleanupAll();
        verify(delayed.getFirst().handle(), never()).cancel();
        verify(loop, times(1)).cancel();
        verify(delayed.getLast().handle(), times(1)).cancel();
    }

    @Test void aFailedCallbackDoesNotRemainRegistered() {
        startDelayedEffect();
        when(player.isDead()).thenThrow(new IllegalStateException("disconnected"));
        assertThrows(IllegalStateException.class, delayed.getFirst().action()::run);
        effects.cleanupPlayer(player.getUniqueId());
        verify(delayed.getFirst().handle(), never()).cancel();
    }

    @Test void aCancelledDelayCannotStartAnEffectAfterReconnect() {
        startDelayedEffect();
        effects.cleanupPlayer(player.getUniqueId());
        startDelayedEffect();
        delayed.getFirst().action().run();
        assertEquals(2, delayed.size());
        effects.cleanupAll();
        for (var task : delayed) verify(task.handle()).cancel();
    }

    @Test void failingToScheduleExpiryStopsTheLoop() {
        startDelayedEffect();
        var scheduler = plugin.getServer().getScheduler();
        doThrow(new IllegalStateException("scheduler stopped")).when(scheduler)
                .runTaskLater(eq(plugin), any(Runnable.class), eq(105L));
        assertThrows(IllegalStateException.class, delayed.getFirst().action()::run);
        verify(loop).cancel();
        effects.cleanupAll();
        verify(loop, times(1)).cancel();
    }
}
