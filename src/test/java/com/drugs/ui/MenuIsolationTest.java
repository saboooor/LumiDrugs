package com.drugs.ui;

import com.drugs.recipes.FlavorVariants;
import com.drugs.recipes.ProductionRecipes;
import com.drugs.strains.StrainConfigLoader;
import com.drugs.strains.StrainsMenuGUI;
import com.drugs.strains.StrainsMenuListener;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MenuIsolationTest {
    private final Player player = mock(Player.class);
    private final InventoryView view = mock(InventoryView.class);
    private final BukkitScheduler scheduler = mock(BukkitScheduler.class);
    private final DrugMenuListener menus = new DrugMenuListener();
    private final StrainsMenuListener strains = new StrainsMenuListener();
    private final List<Runnable> tasks = new ArrayList<>();
    private MockedStatic<Bukkit> bukkit;
    private Inventory top;
    private String title;

    @BeforeEach void setup() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        bukkit.when(() -> Bukkit.createInventory(nullable(InventoryHolder.class), anyInt(), anyString()))
                .thenAnswer(call -> {
                    top = mock(Inventory.class);
                    when(top.getHolder(false)).thenReturn(call.getArgument(0));
                    when(top.getSize()).thenReturn(call.getArgument(1));
                    title = call.getArgument(2);
                    return top;
                });
        doAnswer(call -> { tasks.add(call.getArgument(1)); return null; })
                .when(scheduler).runTask(any(), any(Runnable.class));
        doAnswer(call -> { tasks.add(call.getArgument(1)); return null; })
                .when(scheduler).runTaskLater(any(), any(Runnable.class), anyLong());
        when(player.getOpenInventory()).thenReturn(view);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission(anyString())).thenReturn(true);
        when(view.getTopInventory()).thenAnswer(call -> top);
        when(view.getTitle()).thenAnswer(call -> title);
    }

    @AfterEach void cleanup() { bukkit.close(); }

    private void tick() {
        var pending = List.copyOf(tasks);
        tasks.clear();
        pending.forEach(Runnable::run);
    }

    private InventoryClickEvent click(int slot, String name) {
        var event = mock(InventoryClickEvent.class);
        var item = mock(ItemStack.class);
        var meta = mock(ItemMeta.class);
        when(meta.getDisplayName()).thenReturn(name);
        when(item.getItemMeta()).thenReturn(meta);
        when(item.getType()).thenReturn(Material.ARROW);
        when(item.clone()).thenReturn(item);
        when(event.getInventory()).thenReturn(top);
        when(event.getCurrentItem()).thenReturn(item);
        when(event.getRawSlot()).thenReturn(slot);
        when(event.getWhoClicked()).thenReturn(player);
        when(event.getView()).thenReturn(view);
        return event;
    }

    private InventoryDragEvent drag() {
        var drag = mock(InventoryDragEvent.class);
        when(drag.getView()).thenReturn(view);
        when(drag.getInventory()).thenReturn(top);
        menus.onMenuDrag(drag);
        return drag;
    }

    private void close(InventoryCloseEvent.Reason reason) {
        var event = mock(InventoryCloseEvent.class);
        when(event.getView()).thenReturn(view);
        when(event.getInventory()).thenReturn(top);
        when(event.getPlayer()).thenReturn(player);
        when(event.getReason()).thenReturn(reason);
        menus.onRecipeClose(event);
    }

    private void openRecipe() {
        try (var items = mockConstruction(ItemStack.class, (item, context) ->
                when(item.getItemMeta()).thenReturn(mock(ItemMeta.class)));
             var variants = mockStatic(FlavorVariants.class);
             var recipes = mockStatic(ProductionRecipes.class)) {
            DrugRecipeViewer.openRecipe(player, "processed_resin");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Drugs Menu", "Drugs Menu: Nicotine (Page 1)", "Recipe: tools",
            "Flavors: supplies", "§2Strains - Common (Page 1/1)"})
    void unrelatedInventoriesRemainUsableEvenWithMatchingTitles(String chestName) {
        title = chestName;
        top = mock(Inventory.class);
        when(top.getSize()).thenReturn(54);
        var click = click(31, "Close");
        try (var catalog = mockStatic(DrugMenuGUI.class)) { menus.onMenuClick(click); }
        strains.onMenuClick(click);
        close(InventoryCloseEvent.Reason.PLAYER);
        verify(click, never()).setCancelled(anyBoolean());
        verify(drag(), never()).setCancelled(anyBoolean());
        verify(player, never()).closeInventory();
        assertTrue(tasks.isEmpty());
    }

    @Test void strainsBlockDraggingAndIgnoreNavigationLabelsInPlayerStorage() {
        try (var loader = mockStatic(StrainConfigLoader.class); var buttons = mockStatic(MenuUtils.class)) {
            StrainsMenuGUI.open(player, 0);
            assertAll(
                    () -> verify(drag()).setCancelled(true),
                    () -> {
                        var bottom = click(55, "Next Page");
                        strains.onMenuClick(bottom);
                        tick();
                        verify(bottom).setCancelled(true);
                        verify(player).openInventory(any(Inventory.class));
                    });
        }
    }

    @Test void renamedPluginMenuStillProtectsItemsAndDefersNavigation() {
        try (var buttons = mockStatic(MenuUtils.class)) { DrugMenuGUI.open(player, 0); }
        title = "Translated title";
        try (var catalog = mockStatic(DrugMenuGUI.class)) {
            var click = click(DrugCategory.EQUIPMENT.ordinal(), "Tools");
            menus.onMenuClick(click);
            verify(click).setCancelled(true);
            verify(drag()).setCancelled(true);
            catalog.verifyNoInteractions();
            tick();
            catalog.verify(() -> DrugMenuGUI.openCategory(player, DrugCategory.EQUIPMENT, 0));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPEN_NEW", "PLUGIN", "DISCONNECT", "DEATH", "CANT_USE", "UNLOADED", "UNKNOWN"})
    void onlyPlayerCloseReturnsToTheCatalog(String reason) {
        openRecipe();
        close(InventoryCloseEvent.Reason.valueOf(reason));
        assertTrue(tasks.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"permission", "dead", "offline"})
    void recipeReturnRespectsSubsequentChanges(String change) {
        openRecipe();
        close(InventoryCloseEvent.Reason.PLAYER);
        assertEquals(1, tasks.size());
        if (change.equals("permission")) when(player.hasPermission("drugs.menu")).thenReturn(false);
        if (change.equals("dead")) when(player.isDead()).thenReturn(true);
        if (change.equals("offline")) when(player.isOnline()).thenReturn(false);
        try (var catalog = mockStatic(DrugMenuGUI.class)) {
            tick();
            catalog.verifyNoInteractions();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"replacement", "permission", "dead", "offline"})
    void delayedIngredientCannotOverrideTheNewView(String change) {
        openRecipe();
        var click = click(10, "Component");
        try (var recipes = mockStatic(DrugRecipeViewer.class)) {
            recipes.when(() -> DrugRecipeViewer.recipeFor(click.getCurrentItem())).thenReturn("example");
            menus.onMenuClick(click);
            verify(click).setCancelled(true);
            if (change.equals("replacement")) openSameTitleChest();
            if (change.equals("permission")) when(player.hasPermission("drugs.menu")).thenReturn(false);
            if (change.equals("dead")) when(player.isDead()).thenReturn(true);
            if (change.equals("offline")) when(player.isOnline()).thenReturn(false);
            tick();
            recipes.verify(() -> DrugRecipeViewer.openRecipe(player, "example"), never());
        }
    }

    @Test void guideUsesTheRecipeKeyEvenWhenTheLabelDiffers() {
        openRecipe();
        var click = click(10, "Component");
        try (var guides = mockStatic(GrowingGuide.class)) {
            guides.when(() -> GrowingGuide.cropFromIngredient(click.getCurrentItem())).thenReturn("example");
            menus.onMenuClick(click);
            verify(player, never()).closeInventory();
            tick();
            verify(player).closeInventory();
            guides.verify(() -> GrowingGuide.open(player, "example", "processed_resin"));
        }
    }

    @Test void strainsNavigationRechecksItsOwnPermission() {
        try (var loader = mockStatic(StrainConfigLoader.class); var buttons = mockStatic(MenuUtils.class)) {
            StrainsMenuGUI.open(player, 0);
            strains.onMenuClick(click(53, "Next Page"));
            verify(player).openInventory(any(Inventory.class));
            when(player.hasPermission("drugs.strains")).thenReturn(false);
            tick();
            verify(player).openInventory(any(Inventory.class));
        }
    }

    private void openSameTitleChest() {
        top = mock(Inventory.class);
        when(top.getSize()).thenReturn(27);
    }
}
