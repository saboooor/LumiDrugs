package com.drugs.farm;

import com.drugs.growing.DrugGrowing;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FarmWorkerScanTest {
    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final FarmManager manager = mock(FarmManager.class);
    private final Villager worker = mock(Villager.class);
    private final Block block = mock(Block.class);
    private final FarmWorkerService service = new FarmWorkerService(manager, mock(DrugGrowing.class));
    private Farm farm;

    @BeforeEach void setup() {
        when(world.getUID()).thenReturn(worldId);
        var player = mock(Player.class);
        when(player.isOnline()).thenReturn(true);
        when(world.getPlayers()).thenReturn(List.of(player));
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(worker.getUniqueId()).thenReturn(UUID.randomUUID());
        when(worker.getWorld()).thenReturn(world);
        when(worker.isValid()).thenReturn(true);
        when(block.getType()).thenReturn(Material.STONE);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(block);
        farm = new Farm("sample", new Location(world, 0, 64, 0));
        farm.getAssignedVillagers().add(worker.getUniqueId());
        when(manager.getFarms()).thenReturn(List.of(farm));
    }

    @Test void emptyTallRegionHasBoundedWorkAndResumesWithoutGaps() {
        farm.setRegion(world, new Location(world, 0, 60, 0), new Location(world, 15, 75, 15));
        BitSet visited = new BitSet();
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
            int x = call.getArgument(0), y = call.getArgument(1), z = call.getArgument(2);
            visited.set(x + (y - 60) * 16 + z * 256);
            return block;
        });
        for (int pass = 1; pass <= 4; pass++) {
            runCycle();
            assertEquals(1024 * pass, visited.cardinality());
            assertEquals(1024 * pass % 4096, farm.getScanCursor());
        }
        verify(world, times(4096)).getBlockAt(anyInt(), anyInt(), anyInt());
    }

    @Test void anUnloadedPartOfTheRegionIsSkippedAndRevisitedOnceLoaded() {
        farm.setRegion(world, new Location(world, -1, 64, 0), new Location(world, 1, 64, 0));
        runCycle();
        verify(world, never()).getBlockAt(-1, 64, 0);
        verify(world).getBlockAt(0, 64, 0);
        verify(world).getBlockAt(1, 64, 0);
        when(world.isChunkLoaded(-1, 0)).thenReturn(true);
        runCycle();
        verify(world).getBlockAt(-1, 64, 0);
    }

    @Test void unloadedControllerDoesNotForceOutputChunkToLoad() {
        farm.setRegion(world, new Location(world, -1, 64, 0), new Location(world, -1, 64, 0));
        when(world.isChunkLoaded(-1, 0)).thenReturn(true);
        when(world.isChunkLoaded(0, 0)).thenReturn(false);
        runCycle();
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
    }

    private void runCycle() {
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            bukkit.when(() -> Bukkit.getEntity(worker.getUniqueId())).thenReturn(worker);
            service.run();
        }
    }
}
