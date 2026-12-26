package com.drugs.commands;

import com.drugs.addiction.CureRegistry;
import com.drugs.bong.BongItemFactory;
import com.drugs.drug.DrugRegistry;
import com.drugs.farm.FarmItems;
import com.drugs.growing.CannabisPlantListener;
import com.drugs.strains.StrainConfigLoader;
import com.drugs.strains.StrainProfile;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Set;

import static org.mockito.Mockito.*;

class ItemGrantTest {
    private final CommandSender sender = mock(CommandSender.class);
    private final Player target = mock(Player.class);
    private final PlayerInventory inventory = mock(PlayerInventory.class);

    @BeforeEach void setUp() {
        when(sender.hasPermission(anyString())).thenReturn(true);
        when(sender.getName()).thenReturn("Admin");
        when(target.getName()).thenReturn("Test");
        when(target.getInventory()).thenReturn(inventory);
    }

    @Test void completeDeliveryKeepsTheNormalSuccessMessage() {
        var stack = stack(5, 0);
        try (var bukkit = mockStatic(Bukkit.class); var registry = mockStatic(DrugRegistry.class)) {
            bukkit.when(() -> Bukkit.getPlayer("Test")).thenReturn(target);
            registry.when(() -> DrugRegistry.getDrugItem("coffee", 5)).thenReturn(stack);
            give("coffee", "5");
        }
        verify(sender).sendMessage(endsWith("Gave 5x coffee to Test"));
        verify(target).sendMessage(endsWith("You received 5x coffee from Admin"));
    }

    @Test void partialGrantReportsActualCountEvenWhenInventoryMutatesTheInputStack() {
        var stack = stack(10, 3);
        try (var bukkit = mockStatic(Bukkit.class); var registry = mockStatic(DrugRegistry.class)) {
            bukkit.when(() -> Bukkit.getPlayer("Test")).thenReturn(target);
            registry.when(() -> DrugRegistry.getDrugItem("coffee", 10)).thenReturn(stack);
            give("coffee", "10");
        }
        verify(sender).sendMessage(contains("Gave 7x coffee"));
        verify(target).sendMessage(contains("received 7x coffee"));
        verify(sender).sendMessage(contains("3 did not fit"));
    }

    @Test void bulkGrantCountsOnlyTypesThatFitAndSkipsDisabledCures() {
        var coffee = stack(4, 0);
        var bong = stack(4, 4);
        var controller = stack(4, 1);
        when(controller.asQuantity(4)).thenReturn(controller);
        try (var bukkit = mockStatic(Bukkit.class); var registry = mockStatic(DrugRegistry.class);
             var cures = mockStatic(CureRegistry.class); var bongs = mockStatic(BongItemFactory.class);
             var farms = mockStatic(FarmItems.class)) {
            bukkit.when(() -> Bukkit.getPlayer("Test")).thenReturn(target);
            registry.when(DrugRegistry::getRegisteredDrugNames).thenReturn(Set.of("coffee"));
            registry.when(() -> DrugRegistry.getDrugItem("coffee", 4)).thenReturn(coffee);
            cures.when(CureRegistry::getRegisteredCureNames).thenReturn(Set.of("disabled"));
            bongs.when(() -> BongItemFactory.createBongItem(4)).thenReturn(bong);
            farms.when(FarmItems::createControllerItem).thenReturn(controller);
            give("all", "4");
        }
        verify(sender).sendMessage(contains("2 item types"));
        verify(target).sendMessage(contains("5 did not fit"));
    }

    @Test void fullInventoryDoesNotReportDeliveryOrDropItems() {
        var stack = stack(1, 1);
        try (var bukkit = mockStatic(Bukkit.class); var registry = mockStatic(DrugRegistry.class)) {
            bukkit.when(() -> Bukkit.getPlayer("Test")).thenReturn(target);
            registry.when(() -> DrugRegistry.getDrugItem("coffee", 1)).thenReturn(stack);
            give("coffee", "1");
        }
        verify(sender).sendMessage(contains("no space"));
        verify(target, never()).sendMessage(anyString());
        verify(target, never()).getWorld();
    }

    @Test void fullInventoryRejectsStrainPlant() {
        var plant = stack(1, 1);
        var strain = mock(StrainProfile.class);
        when(strain.getId()).thenReturn("example");
        try (var bukkit = mockStatic(Bukkit.class); var strains = mockStatic(StrainConfigLoader.class);
             var plants = mockStatic(CannabisPlantListener.class)) {
            bukkit.when(() -> Bukkit.getPlayerExact("Test")).thenReturn(target);
            strains.when(() -> StrainConfigLoader.getStrain("example")).thenReturn(strain);
            plants.when(() -> CannabisPlantListener.createStrainFern("example")).thenReturn(plant);
            new StrainsCommand().onCommand(sender, null, "strains", new String[]{"give", "Test", "example"});
        }
        verify(sender).sendMessage(contains("no space"));
        verify(target, never()).sendMessage(anyString());
    }

    private void give(String id, String amount) {
        new DrugsCommand().onCommand(sender, null, "drugs", new String[]{"give", "Test", id, amount});
    }

    private ItemStack stack(int amount, int remaining) {
        var stack = mock(ItemStack.class);
        when(stack.getAmount()).thenReturn(amount);
        when(inventory.addItem(stack)).thenAnswer(invocation -> {
            var result = new HashMap<Integer, ItemStack>();
            if (remaining > 0) {
                when(stack.getAmount()).thenReturn(remaining);
                result.put(0, stack);
            }
            return result;
        });
        return stack;
    }
}
