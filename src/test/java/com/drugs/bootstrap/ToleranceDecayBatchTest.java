package com.drugs.bootstrap;

import com.drugs.DrugsV2;
import com.drugs.tolerance.ToleranceTracker;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.mockito.Mockito.*;

class ToleranceDecayBatchTest {
    private final DrugsV2 plugin = mock(DrugsV2.class);
    private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    private final List<Player> online = new ArrayList<>();
    private final MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
    private final MockedStatic<DrugsV2> plugins = mockStatic(DrugsV2.class);
    private final MockedStatic<ToleranceTracker> tolerance = mockStatic(ToleranceTracker.class);
    private Runnable pass;

    @BeforeEach void setup() {
        plugins.when(DrugsV2::getInstance).thenReturn(plugin);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        bukkit.when(Bukkit::getLogger).thenReturn(mock(Logger.class));
        bukkit.when(Bukkit::getOnlinePlayers).thenReturn(online);
        PerformanceOptimizer.initialize();
        var timer = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).runTaskTimer(eq(plugin), timer.capture(), eq(100L), eq(100L));
        pass = timer.getValue();
        clearInvocations(scheduler);
    }

    @AfterEach void close() {
        tolerance.close();
        plugins.close();
        bukkit.close();
    }

    private Player player() {
        var player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        return player;
    }

    private Consumer<BukkitTask> continuation() {
        ArgumentCaptor<Consumer<BukkitTask>> action = ArgumentCaptor.captor();
        verify(scheduler).runTaskTimer(eq(plugin), action.capture(), eq(2L), eq(2L));
        verifyNoMoreInteractions(scheduler);
        return action.getValue();
    }

    @Test void aSmallServerNeedsNoFollowUpTasks() {
        pass.run();
        var single = player();
        online.add(single);
        pass.run();
        tolerance.verify(() -> ToleranceTracker.processDecay(single));
        verifyNoInteractions(scheduler);
    }

    @Test void delayedBatchesSkipPlayersWhoDisconnectedAndFinishExactlyOnce() {
        online.addAll(Collections.nCopies(10, player()));
        var leaving = player();
        var remaining = player();
        online.add(leaving);
        online.add(remaining);
        pass.run();
        var process = continuation();
        when(leaving.isOnline()).thenReturn(false);
        online.clear();
        var handle = mock(BukkitTask.class);
        process.accept(handle);
        tolerance.verify(() -> ToleranceTracker.processDecay(leaving), never());
        tolerance.verify(() -> ToleranceTracker.processDecay(remaining), times(1));
        verify(handle).cancel();
    }

    @Test void oneFailureDoesNotDropTheRestOfThePass() {
        var broken = player();
        var next = player();
        online.addAll(List.of(broken, next));
        tolerance.when(() -> ToleranceTracker.processDecay(broken)).thenThrow(new IllegalStateException("failed"));
        pass.run();
        tolerance.verify(() -> ToleranceTracker.processDecay(next));
        verifyNoInteractions(scheduler);
    }

    @Test void aLargePassUsesOneTimerAndCompletesBeforeTheNextPass() {
        var sample = player();
        online.addAll(Collections.nCopies(501, sample));
        pass.run();
        var process = continuation();
        var handle = mock(BukkitTask.class);
        // With 50 available slices the first 11 players are processed immediately.
        tolerance.verify(() -> ToleranceTracker.processDecay(sample), times(11));
        for (int i = 0; i < 44; i++) process.accept(handle);
        verify(handle, never()).cancel();
        process.accept(handle);
        verify(handle).cancel();
        tolerance.verify(() -> ToleranceTracker.processDecay(sample), times(501));
    }
}
