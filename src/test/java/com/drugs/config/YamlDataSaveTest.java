package com.drugs.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

class YamlDataSaveTest {
    @TempDir Path folder;

    private void only(Path file) throws IOException {
        try (var files = Files.list(folder)) {
            assertEquals(List.of(file), files.toList());
        }
    }

    @Test void firstSaveCreatesParentsAndRoundTripsUnicode() throws Exception {
        var file = folder.resolve("one/two/data.yml");
        var data = new YamlConfiguration();
        data.set("name", " Montréal 🗺️ Киев ");
        data.set("balance", 9_007_199_254_740_993L);
        YamlFileLoader.saveData(file, data);
        var loaded = YamlFileLoader.readData(file);
        assertEquals(data.getValues(true), loaded.getValues(true));
    }

    @Test void replacingAPreviousSavePreservesPosixMode() throws Exception {
        assumeTrue(Files.getFileStore(folder).supportsFileAttributeView("posix"));
        var file = Files.writeString(folder.resolve("data.yml"), "version: 1\n");
        var mode = PosixFilePermissions.fromString("rw-r-----");
        Files.setPosixFilePermissions(file, mode);
        var data = new YamlConfiguration();
        data.set("version", 2);
        YamlFileLoader.saveData(file, data);
        assertEquals(2, YamlFileLoader.readData(file).getInt("version"));
        assertEquals(mode, Files.getPosixFilePermissions(file));
        only(file);
    }

    @Test void serializationAndEncodingFailuresKeepTheOriginalAndAllowRetry() throws Exception {
        String original = "version: 1\n";
        var file = Files.writeString(folder.resolve("data.yml"), original);
        var data = mock(FileConfiguration.class);
        when(data.saveToString()).thenThrow(new IllegalStateException("encoding failed"))
                .thenReturn("version: " + (char) 0xd800)
                .thenReturn("version: 3\n");
        assertThrows(IllegalStateException.class, () -> YamlFileLoader.saveData(file, data));
        assertEquals(original, Files.readString(file));
        only(file);
        assertThrows(IOException.class, () -> YamlFileLoader.saveData(file, data));
        assertEquals(original, Files.readString(file));
        only(file);
        YamlFileLoader.saveData(file, data);
        assertEquals(3, YamlFileLoader.readData(file).getInt("version"));
        only(file);
    }

    @Test void anUnexpectedDirectoryCannotBeReplacedAndNoTemporaryFileSurvives() throws Exception {
        var file = folder.resolve("data.yml");
        var data = mock(FileConfiguration.class);
        when(data.saveToString()).thenAnswer(call -> {
            Files.createDirectory(file);
            Files.writeString(file.resolve("existing"), "keep");
            return "version: 2\n";
        });
        assertThrows(IOException.class, () -> YamlFileLoader.saveData(file, data));
        assertEquals("keep", Files.readString(file.resolve("existing")));
        only(file);
    }
}
