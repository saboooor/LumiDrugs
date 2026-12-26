package com.drugs.tolerance;

import com.drugs.DrugsV2;
import com.drugs.commands.DrugsCommand;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ToleranceConfigLoaderTest {
    @TempDir Path folder;

    @AfterEach void reset() {
        ToleranceConfigLoader.load(folder.resolve("empty").toFile());
    }

    @Test void missingDefaultCannotCrashEarlyOrUnconfiguredRequests() {
        ToleranceConfigLoader.load(folder.toFile());
        assertEquals(5, ToleranceConfigLoader.getMaxTolerance("test"));
        assertEquals(3, ToleranceConfigLoader.getDecayMinutes("test"));
        assertEquals(1.0, ToleranceConfigLoader.getEffectivenessMultiplier("test", 2));
    }

    @Test void partialFamilyOverridesInheritDefaultsForEachFieldAndLevel() throws IOException {
        Files.writeString(folder.resolve("config.yml"), """
                tolerance:
                  default:
                    max-tolerance: 8
                    decay-delay-minutes: 9
                    effectiveness-scaling: {1: 0.85, 2: 0.75}
                """);
        Path family = Files.createDirectories(folder.resolve("drugs")).resolve("custom.yml");
        Files.writeString(family, """
                drugs:
                  custom:
                    tolerance:
                      max-tolerance: 4
                      effectiveness-scaling: {2: 0.25}
                  second:
                    tolerance:
                      decay-delay-minutes: 7
                """);
        ToleranceConfigLoader.load(folder.toFile());
        assertEquals(4, ToleranceConfigLoader.getMaxTolerance("CUSTOM"));
        assertEquals(9, ToleranceConfigLoader.getDecayMinutes("custom"));
        assertEquals(0.85, ToleranceConfigLoader.getEffectivenessMultiplier("custom", 1));
        assertEquals(0.25, ToleranceConfigLoader.getEffectivenessMultiplier("custom", 2));
        assertEquals(8, ToleranceConfigLoader.getMaxTolerance("second"));
        assertEquals(7, ToleranceConfigLoader.getDecayMinutes("second"));
        assertEquals(0.75, ToleranceConfigLoader.getEffectivenessMultiplier("second", 2));
        Files.delete(family);
        ToleranceConfigLoader.load(folder.toFile());
        assertEquals(8, ToleranceConfigLoader.getMaxTolerance("custom"));
        assertEquals(0.75, ToleranceConfigLoader.getEffectivenessMultiplier("custom", 2));
    }

    @Test void reloadExplainsInvalidScalingWithoutReportingSuccess() throws IOException {
        Files.writeString(folder.resolve("config.yml"), "tolerance:\n  default: {effectiveness-scaling: {2: .NaN}}\n");
        var plugin = mock(DrugsV2.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var sender = mock(CommandSender.class);
        when(sender.hasPermission("drugs.admin.reload")).thenReturn(true);
        try (var plugins = mockStatic(DrugsV2.class)) {
            plugins.when(DrugsV2::getInstance).thenReturn(plugin);
            assertTrue(new DrugsCommand().onCommand(sender, null, "drugs", new String[]{"reload"}));
            verify(sender).sendMessage(contains("default.effectiveness-scaling.2"));
            verify(sender, never()).sendMessage(contains("successfully"));
        }
    }

    @Test void invalidScalingCannotReplaceAWorkingConfigurationWithHalfALoad() throws IOException {
        Path config = folder.resolve("config.yml");
        Files.writeString(config, "tolerance:\n  default: {max-tolerance: 9, effectiveness-scaling: {2: 0.6}}\n");
        ToleranceConfigLoader.load(folder.toFile());
        Files.writeString(config, "tolerance:\n  default: {max-tolerance: 1, effectiveness-scaling: {bad: 0.1}}\n");
        var problem = assertThrows(IllegalArgumentException.class, () -> ToleranceConfigLoader.load(folder.toFile()));
        assertTrue(problem.getMessage().contains("bad"));
        assertEquals(9, ToleranceConfigLoader.getMaxTolerance("custom"));
        assertEquals(0.6, ToleranceConfigLoader.getEffectivenessMultiplier("custom", 2));

        Files.writeString(config, "tolerance:\n  default: {max-tolerance: 1, effectiveness-scaling: [0.5, 0.1]}\n");
        problem = assertThrows(IllegalArgumentException.class, () -> ToleranceConfigLoader.load(folder.toFile()));
        assertTrue(problem.getMessage().contains("default.effectiveness-scaling"));
        assertEquals(9, ToleranceConfigLoader.getMaxTolerance("custom"));
        assertEquals(0.6, ToleranceConfigLoader.getEffectivenessMultiplier("custom", 2));
    }
}
