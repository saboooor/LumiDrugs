package com.drugs.config;

import com.drugs.DrugsV2;
import com.drugs.addiction.AddictionManager;
import com.drugs.bong.BongRegistry;
import com.drugs.farm.FarmManager;
import com.drugs.growing.CannabisPlantRegistry;
import com.drugs.growing.DrugGrowing;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SavedDataLoadingTest {
    @TempDir Path folder;
    private static final String INVALID = "unclosed: [\n";

    private void reject(String filename, Runnable load, Runnable save) throws Exception {
        Path path = Files.writeString(folder.resolve(filename), INVALID);
        var error = assertThrows(IllegalStateException.class, load::run);
        assertTrue(error.getMessage().contains(filename));
        assertNotNull(error.getCause());
        save.run();
        assertEquals(INVALID, Files.readString(path));
    }

    @Test void failedReadsNeverBecomeEmptySaves() throws Exception {
        var farm = new FarmManager(folder.toFile());
        var plugin = mock(DrugsV2.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getLogger).thenReturn(Logger.getAnonymousLogger());
            reject("farms.yml", farm::load, farm::save);
            reject("bongs.yml", () -> BongRegistry.init(folder.toFile()), BongRegistry::save);
            reject("cannabis_plants.yml", () -> CannabisPlantRegistry.init(folder.toFile()), CannabisPlantRegistry::save);
            reject("addiction_data.yml", () -> AddictionManager.init(plugin), AddictionManager::saveData);
            reject("ingredient_plants.yml", () -> new DrugGrowing(plugin), () -> {});
            verify(plugin, never()).getServer();
            bukkit.verify(Bukkit::getScheduler, never());
        }
    }

    @Test void failedReloadKeepsLiveDataAndCorrectedFileCanBeReadAgain() throws Exception {
        World world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        Location location = new Location(world, 4, 65, -1);
        CannabisPlantRegistry.init(folder.toFile());
        CannabisPlantRegistry.setPlant(location, "reggie");
        CannabisPlantRegistry.save();
        Path path = folder.resolve("cannabis_plants.yml");
        String valid = Files.readString(path);
        reject("cannabis_plants.yml", CannabisPlantRegistry::load, CannabisPlantRegistry::save);
        assertEquals("reggie", CannabisPlantRegistry.getPlant(location));
        Files.writeString(path, valid);
        CannabisPlantRegistry.load();
        assertEquals("reggie", CannabisPlantRegistry.getPlant(location));
        CannabisPlantRegistry.removePlant(location);
        CannabisPlantRegistry.save();
        assertFalse(Files.readString(path).contains("reggie"));
    }

    @Test void incorrectRootCannotSilentlyWipeExistingFarms() throws Exception {
        Path path = folder.resolve("farms.yml");
        Files.writeString(path, "farms: [broken]\n");
        var farm = new FarmManager(folder.toFile());
        assertThrows(IllegalStateException.class, farm::load);
        farm.save();
        assertEquals("farms: [broken]\n", Files.readString(path));
        Files.writeString(path, "farms: {}\n");
        farm.load();
        farm.save();
        assertTrue(farm.getFarms().isEmpty());
    }

    @Test void anExistingDirectoryIsNotAMissingSave() throws Exception {
        Files.createDirectory(folder.resolve("farms.yml"));
        var farm = new FarmManager(folder.toFile());
        assertThrows(IllegalStateException.class, farm::load);
        assertTrue(Files.isDirectory(folder.resolve("farms.yml")));
    }

    @Test void invalidUtf8CannotBeSilentlyReplacedAndWrittenBack() throws Exception {
        Path path = folder.resolve("cannabis_plants.yml");
        byte[] bytes = "world:1:2:3: reggie\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        bytes[bytes.length - 2] = (byte) 0xff;
        Files.write(path, bytes);
        assertThrows(IllegalStateException.class, () -> CannabisPlantRegistry.init(folder.toFile()));
        CannabisPlantRegistry.save();
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }

    @Test void anExistingSnapshotIsNeverTruncatedInPlace() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.getFileStore(folder).supportsFileAttributeView("posix"));
        var farms = new FarmManager(folder.toFile());
        var file = Files.writeString(folder.resolve("farms.yml"), "farms: {}\n");
        var before = Files.createLink(folder.resolve("before.yml"),file);
        farms.load();
        farms.save();
        assertFalse(Files.isSameFile(before,file));
        assertEquals("farms: {}\n", Files.readString(before));
        farms.load();
        assertTrue(farms.getFarms().isEmpty());
    }

    @Test void aDanglingDataLinkIsNotEquivalentToAnUnusedFilename() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.getFileStore(folder).supportsFileAttributeView("posix"));
        var target = folder.resolve("missing.yml");
        var link = Files.createSymbolicLink(folder.resolve("farms.yml"),target);
        var farms = new FarmManager(folder.toFile());
        assertThrows(IllegalStateException.class,farms::load);
        farms.save();
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.notExists(target));
    }
}
