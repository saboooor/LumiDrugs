package com.drugs.effects;

import com.drugs.DrugsV2;
import com.drugs.status.DrugStatusTracker;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HallucinationSourceTest {
    private final Player player = mock(Player.class);
    private final Server server = mock(Server.class);
    private final DrugsV2 plugin = mock(DrugsV2.class);
    private final LsdEffectManager portal = new LsdEffectManager(plugin);
    private final SalviaEffectManager disguise = new SalviaEffectManager(plugin);

    @BeforeEach void setup() {
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(plugin.getLsdEffectManager()).thenReturn(portal);
        when(plugin.getSalviaEffectManager()).thenReturn(disguise);
        when(plugin.getServer()).thenReturn(server);
        var scheduler = mock(BukkitScheduler.class);
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenReturn(mock(BukkitTask.class));
    }

    @Test void configuredEffectsShareTheActualSourceAndKeepTheirOwnTiming() {
        var block = mock(Material.class);
        var sensory = new SensoryEffectManager(plugin);
        try (var plugins = mockStatic(DrugsV2.class); var bukkit = mockStatic(Bukkit.class);
             var settings = mockStatic(HallucinationSettings.class)) {
            plugins.when(DrugsV2::getInstance).thenReturn(plugin);
            bukkit.when(Bukkit::getCurrentTick).thenReturn(100);
            settings.when(() -> HallucinationSettings.forDrug("custom")).thenReturn(List.of(
                    effect(HallucinationSettings.Type.PORTAL, 40, 140, block),
                    effect(HallucinationSettings.Type.BLOCK_DISGUISE, 30, 180, block)));
            sensory.onDrugUse(player, "custom", 1);
            bukkit.when(Bukkit::getCurrentTick).thenReturn(110);
            var status = DrugStatusTracker.getStatus(player);
            assertEquals(Set.of("custom"), status.keySet());
            assertEquals(30, status.get("custom").delayTicks());
            assertEquals(180, status.get("custom").remainingTicks());
            assertEquals(List.of("hallucinations pending", "block disguise pending"), status.get("custom").effects());

            portal.startEffect(player, "other", 10, 80, block);
            assertEquals(Set.of("custom", "other"), DrugStatusTracker.getStatus(player).keySet());
            portal.cleanupAll();
            disguise.cleanupAll();
            assertTrue(DrugStatusTracker.getStatus(player).isEmpty());
            disguise.startEffect(player, 10, 80, block);
            assertEquals(Set.of("salvia"), DrugStatusTracker.getStatus(player).keySet());
            disguise.cleanupAll();
        }
    }

    @Test void unrelatedDisconnectDoesNotRemoveAnotherSourcesNausea() {
        when(server.getPlayer(player.getUniqueId())).thenReturn(player);
        var quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(player);
        portal.onPlayerQuit(quit);
        verify(player, never()).removePotionEffect(any());
    }

    @Test void sameDrugCanReplaceThePortalsNauseaWithAnIndependentEffect() {
        var nausea = mock(PotionEffect.class);
        when(nausea.getDuration()).thenReturn(40);
        assertTrue(LsdEffectManager.matchesPortalNausea(nausea, 40));
        assertTrue(LsdEffectManager.matchesPortalNausea(nausea, 39));
        when(nausea.getAmplifier()).thenReturn(10);
        assertFalse(LsdEffectManager.matchesPortalNausea(nausea, 40));
        when(nausea.getAmplifier()).thenReturn(0);
        when(nausea.getDuration()).thenReturn(2400);
        assertFalse(LsdEffectManager.matchesPortalNausea(nausea, 40));
        when(nausea.getDuration()).thenReturn(-1);
        assertFalse(LsdEffectManager.matchesPortalNausea(nausea, 0));
        assertFalse(LsdEffectManager.matchesPortalNausea(null, 0));
    }

    private HallucinationSettings.Effect effect(HallucinationSettings.Type type, int delay, int duration, Material block) {
        return new HallucinationSettings.Effect(type, duration, delay, 20, 1, false, false,
                List.of(block), List.of(), 20, 1, 0, 0);
    }
}
