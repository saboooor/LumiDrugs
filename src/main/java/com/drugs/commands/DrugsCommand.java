package com.drugs.commands;

import com.drugs.tolerance.ToleranceConfigLoader;
import com.drugs.tolerance.ToleranceTracker;

import com.drugs.DrugsV2;
import com.drugs.achievements.AchievementSettingsLoader;
import com.drugs.achievements.CustomAchievementLoader;
import com.drugs.addiction.AddictionConfigLoader;
import com.drugs.addiction.AddictionManager;
import com.drugs.addiction.CureRegistry;
import com.drugs.bong.BongItemFactory;
import com.drugs.bong.BongRegistry;
import com.drugs.cartel.EnforcerGuide;
import com.drugs.drug.DrugEffectProfile;
import com.drugs.drug.DrugRegistry;
import com.drugs.growing.CannabisPlantRegistry;
import com.drugs.growing.DrugGrowing;
import com.drugs.overdose.OverdoseEffectManager;
import com.drugs.recipes.RecipeUpdates;
import com.drugs.strains.StrainConfigLoader;
import com.drugs.ui.DrugMenuGUI;

import com.drugs.farm.FarmItems;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Handles /drugs command and subcommands.
 */
public class DrugsCommand implements CommandExecutor {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {

        // /drugs
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(ChatColor.RED + "Only players can open the drug menu.");
                return true;
            }
            DrugMenuGUI.open(player, 0);
            return true;
        }

        if (args[0].equalsIgnoreCase("close")) {
            return true;
        }

        if (args[0].equalsIgnoreCase("farm")) {
            if (sender instanceof Player player && args.length == 2) {
                var controller = DrugsV2.getInstance().getFarmControllerListener();
                if (controller != null) controller.handleDialogAction(player, args[1]);
            }
            return true;
        }

        if (java.util.Set.of("learn", "journal", "contracts").contains(args[0].toLowerCase(java.util.Locale.ROOT))) {
            if (!(sender instanceof Player player)) { sender.sendMessage("Run this command in game."); return true; }
            var journal = DrugsV2.getInstance().getProductionJournal();
            if (journal == null) { player.sendMessage("§eThe production journal is unavailable. Check server startup logs."); return true; }
            switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
                case "learn" -> { if (args.length == 2) journal.learn(player, args[1]); else journal.open(player); }
                case "contracts" -> { if (args.length == 2) journal.accept(player, args[1].toLowerCase(java.util.Locale.ROOT)); else journal.contracts(player); }
                case "journal" -> {
                    if (args.length == 2 && args[1].equalsIgnoreCase("abandon-learning")) journal.abandon(player, com.drugs.quests.ProgressQuests.Kind.LEARNING);
                    else if (args.length == 2 && args[1].equalsIgnoreCase("abandon-supply")) journal.abandon(player, com.drugs.quests.ProgressQuests.Kind.SUPPLY);
                    else journal.open(player);
                }
            }
            return true;
        }

        // /drugs guide <drug> [page]
        if (args[0].equalsIgnoreCase("guide")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(ChatColor.RED + "Only players can view the enforcer guide.");
                return true;
            }
            if (args.length < 2 || args[1].equalsIgnoreCase("close")) {
                return true;
            }
            if (args.length >= 3 && args[2].equalsIgnoreCase("dialogue")) {
                DrugsV2.getInstance().executeUiCommand(player, "/lumifollow dialog");
                return true;
            }
            String drug = args[1];
            EnforcerGuide.Page page = EnforcerGuide.Page.RECIPE;
            if (args.length >= 3) {
                try {
                    page = EnforcerGuide.Page.valueOf(args[2].toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException ignored) {
                }
            }
            EnforcerGuide.openPage(DrugsV2.getInstance(), player, drug, page);
            return true;
        }

        if (args[0].equalsIgnoreCase("status")) {
            if (args.length != 1) {
                sender.sendMessage(ChatColor.RED + "Usage: /drugs status");
            } else {
                return DrugStatusCommand.show(sender);
            }
            return true;
        }

        if (args[0].equalsIgnoreCase("hud")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(ChatColor.RED + "Only players can toggle their drug HUD.");
                return true;
            }
            boolean enabled = com.drugs.effects.SensoryEffectManager.toggleHud(player);
            player.sendMessage(enabled
                    ? ChatColor.GREEN + "Drug Actionbar HUD enabled."
                    : ChatColor.YELLOW + "Drug Actionbar HUD disabled.");
            return true;
        }

        // Easter egg: /drugs schizo <player> [seconds|off]
        if (args[0].equalsIgnoreCase("schizo") || args[0].equalsIgnoreCase("schizophrenia") || args[0].equalsIgnoreCase("psychosis")) {
            if (!sender.hasPermission("drugs.admin") && !sender.hasPermission("drugs.give") && !sender.isOp()) {
                sender.sendMessage(ChatColor.DARK_GRAY + "" + ChatColor.ITALIC + "The voices do not answer you...");
                return true;
            }
            if (args.length < 2) {
                sender.sendMessage(ChatColor.RED + "Usage: /drugs schizo <player> [seconds|off]");
                return true;
            }
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(ChatColor.RED + "Player not found.");
                return true;
            }
            var sensory = DrugsV2.getInstance() != null ? DrugsV2.getInstance().getSensoryEffectManager() : null;
            if (sensory == null) return true;
            if (args.length >= 3 && (args[2].equalsIgnoreCase("off") || args[2].equalsIgnoreCase("stop") || args[2].equalsIgnoreCase("clear"))) {
                sensory.stopSchizophrenia(target.getUniqueId());
                sender.sendMessage(ChatColor.GREEN + "Cleared the voices from " + target.getName() + "'s head.");
                return true;
            }
            int duration = 0;
            if (args.length >= 3) {
                try {
                    duration = Math.max(5, Integer.parseInt(args[2]));
                } catch (NumberFormatException ignored) {
                }
            }
            boolean enabled = sensory.toggleSchizophrenia(target, duration);
            if (enabled) {
                sender.sendMessage(ChatColor.DARK_PURPLE + "👁 Awakened the voices in " + target.getName() + "'s mind"
                        + (duration > 0 ? " (" + duration + "s)." : " (120s)."));
            } else {
                sender.sendMessage(ChatColor.GREEN + "Cleared the voices from " + target.getName() + "'s head.");
            }
            return true;
        }

        // /drugs achievements
        if (args[0].equalsIgnoreCase("achievements") && args.length == 1) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(ChatColor.RED + "Only players can view achievements.");
                return true;
            }

            if (!player.hasPermission("drugs.achievements")) {
                player.sendMessage(ChatColor.RED + "You don't have permission to view achievements.");
                return true;
            }

            player.sendMessage(ChatColor.GREEN + "Open Minecraft’s Advancements screen (default key: L) and select the Drugs tab.");
            return true;
        }

        if (args[0].equalsIgnoreCase("recipe") && args.length == 2) {
            if (sender instanceof Player player) com.drugs.ui.DrugRecipeViewer.openRecipe(player, args[1]);
            return true;
        }

        // /drugs purity
        if (args[0].equalsIgnoreCase("purity")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Only players can open the purity guide.");
                return true;
            }
            com.drugs.ui.GrowingGuide.openPurity(player);
            return true;
        }

        // /drugs growing
        if (args[0].equalsIgnoreCase("growing")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Only players can open the growing guide.");
                return true;
            }
            String crop = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : null;
            if ("purity".equalsIgnoreCase(crop)) {
                com.drugs.ui.GrowingGuide.openPurity(player);
                return true;
            }
            if (crop != null && !DrugGrowing.cropIds().contains(crop)) {
                sender.sendMessage("§cUnknown crop. Use /drugs growing to choose a crop.");
                return true;
            }
            com.drugs.ui.GrowingGuide.open(player, crop, null);
            return true;
        }

        // /drugs help
        if (args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(ChatColor.GOLD + "-----[ LumiDrugs Help ]-----");
            sender.sendMessage(ChatColor.YELLOW + "/drugs" + ChatColor.GRAY + " - Open the drug selection GUI");
            if (sender.hasPermission("drugs.quests")) {
                sender.sendMessage("§e/drugs journal §7- Resume production quests or choose a supply contract");
                sender.sendMessage("§e/drugs learn <product> §7- Learn a production chain without a deadline");
                sender.sendMessage("§e/drugs contracts §7- Choose a voluntary supply contract");
            }
            if (sender.hasPermission("drugs.give")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs give <player> <drug|cure|bong|farm-controller|all> [amount]" + ChatColor.GRAY + " - Give drugs/cures to someone");
            }
            if (sender.hasPermission("drugs.tolerance")) {
                sender.sendMessage(ChatColor.YELLOW + "/tolerance" + ChatColor.GRAY + " - View your current drug tolerance");
            }
            if (sender.hasPermission("drugs.strains")) {
                sender.sendMessage(ChatColor.YELLOW + "/strains" + ChatColor.GRAY + " - Open the cannabis strain index");
            }
            if (sender.hasPermission("drugs.admin.purge")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs purge <player>" + ChatColor.GRAY + " - Reset a player's tolerance");
            }
            if (sender.hasPermission("drugs.admin.reload")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs reload" + ChatColor.GRAY + " - Reload all plugin configs");
            }
            if (sender.hasPermission("drugs.admin.list")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs list" + ChatColor.GRAY + " - Show all available drugs");
            }
            if (sender.hasPermission("drugs.status")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugstatus or /drugs status" + ChatColor.GRAY + " - Check whether you are sober");
            }
            if (sender.hasPermission("drugs.achievements")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs achievements" + ChatColor.GRAY + " - View your achievement progress");
            }
            if (sender.hasPermission("drugs.admin.achievements")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs achievements toggle" + ChatColor.GRAY + " - Enable/disable the achievement system");
            }
            if (sender.hasPermission("drugs.admin.overdose")) {
                sender.sendMessage(ChatColor.YELLOW + "/drugs overdose reload" + ChatColor.GRAY + " - Reload overdose configuration");
                sender.sendMessage(ChatColor.YELLOW + "/drugs overdose reset <player>" + ChatColor.GRAY + " - Reset a player's overdose counts");
            }
            sender.sendMessage(ChatColor.YELLOW + "/drugs growing" + ChatColor.GRAY + " - Learn how to grow crafting ingredients");
            sender.sendMessage(ChatColor.YELLOW + "/drugs purity" + ChatColor.GRAY + " - Learn how growing conditions and cauldron refining increase purity");
            sender.sendMessage(ChatColor.YELLOW + "/drugs hud" + ChatColor.GRAY + " - Toggle the live heart rate & high timer actionbar HUD");
            sender.sendMessage(ChatColor.YELLOW + "/drugs help" + ChatColor.GRAY + " - Show this help menu");
            sender.sendMessage("");
            sender.sendMessage(ChatColor.DARK_RED + "⚠ Using drugs too often causes tolerance. Max tolerance = no effects!");
            sender.sendMessage(ChatColor.RED + "💀 Use drugs at max tolerance multiple times and you may die of overdose!");
            return true;
        }

        // /drugs give
        if (args[0].equalsIgnoreCase("give")) {
            if (!sender.hasPermission("drugs.give")) {
                sender.sendMessage(ChatColor.RED + "You don't have permission to use this command.");
                return true;
            }

            if (args.length < 3) {
                sender.sendMessage(ChatColor.RED + "Usage: /drugs give <player> <drugId|cureId|bong|farm-controller|all> [amount]");
                return true;
            }

            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(ChatColor.RED + "Player not found.");
                return true;
            }

            String drugId = args[2];
            int amount = 1;

            if (args.length >= 4) {
                try {
                    amount = Integer.parseInt(args[3]);
                    if (amount <= 0) amount = 1;
                } catch (NumberFormatException e) {
                    sender.sendMessage(ChatColor.RED + "Invalid amount, defaulting to 1.");
                }
            }

            if (drugId.equalsIgnoreCase("all")) {
                List<ItemStack> items = new ArrayList<>();
                for (String id : DrugRegistry.getRegisteredDrugNames()) {
                    items.add(DrugRegistry.getDrugItem(id, amount));
                }
                for (String id : CureRegistry.getRegisteredCureNames()) {
                    items.add(CureRegistry.getCureItem(id, amount));
                }
                items.add(BongItemFactory.createBongItem(amount));
                items.add(FarmItems.createControllerItem().asQuantity(amount));
                giveItems(sender, target, drugId, items);
                return true;
            }

            ItemStack item = DrugRegistry.getDrugItem(drugId, amount);
            if (item == null && drugId.equalsIgnoreCase("bong")) {
                item = BongItemFactory.createBongItem(amount);
            }
            if (item == null && drugId.equalsIgnoreCase("farm-controller")) {
                item = FarmItems.createControllerItem().asQuantity(amount);
            }
            if (item == null) {
                item = CureRegistry.getCureItem(drugId, amount);
            }
            if (item == null) {
                sender.sendMessage(ChatColor.RED + "Drug or cure '" + drugId + "' not found.");
                return true;
            }

            giveItems(sender, target, drugId, List.of(item));
            return true;
        }

        // /drugs purge <player>
        if (args[0].equalsIgnoreCase("purge")) {
            if (!sender.hasPermission("drugs.admin.purge")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to purge tolerance.");
                return true;
            }

            if (args.length < 2) {
                sender.sendMessage(ChatColor.RED + "Usage: /drugs purge <player>");
                return true;
            }

            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(ChatColor.RED + "Player not found or not online.");
                return true;
            }

            ToleranceTracker.resetAllTolerance(target);
            OverdoseEffectManager.resetOverdoseCounts(target);
            sender.sendMessage(ChatColor.GREEN + "Reset all tolerance and overdose counts for " + target.getName());
            target.sendMessage(ChatColor.YELLOW + "Your drug tolerance levels and overdose counts have been purged by an admin.");
            return true;
        }

        // /drugs reload
        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("drugs.admin.reload")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to reload the plugin.");
                return true;
            }

            RecipeUpdates.begin();
            try {
                DrugsV2.getInstance().reloadConfig();
                DrugsV2.getInstance().reloadGrowing();
                DrugsV2.getInstance().saveRecipesConfig();
                DrugsV2.getInstance().saveAchievementsConfig();

                ToleranceConfigLoader.load(DrugsV2.getInstance().getDataFolder());
                AchievementSettingsLoader.load(DrugsV2.getInstance().getDataFolder());
                OverdoseEffectManager.load(DrugsV2.getInstance().getDataFolder());
                AddictionConfigLoader.load(DrugsV2.getInstance());
                // Production brewing reads cure outputs during DrugRegistry.init.
                CureRegistry.init(DrugsV2.getInstance());
                StrainConfigLoader.load(DrugsV2.getInstance().getDataFolder());
                DrugsV2.getInstance().reloadMechanics();
                CannabisPlantRegistry.cleanupInvalidPlants();
                if (DrugsV2.getInstance().getBongListener() != null) {
                    BongRegistry.respawnMissing(DrugsV2.getInstance().getBongListener());
                }
                DrugRegistry.init(DrugsV2.getInstance());
                CustomAchievementLoader.load(DrugsV2.getInstance().getDataFolder());
                AddictionManager.reload(DrugsV2.getInstance());
                DrugsV2.getInstance().reloadCartelConfig();
            } catch (IllegalArgumentException problem) {
                sender.sendMessage(ChatColor.RED + "LumiDrugs reload failed. " + problem.getMessage());
                return true;
            } finally { RecipeUpdates.end(); }

            sender.sendMessage(ChatColor.GREEN + "LumiDrugs configs reloaded successfully.");
            return true;
        }

        // /drugs list
        if (args[0].equalsIgnoreCase("list")) {
            if (!sender.hasPermission("drugs.admin.list")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to view the drug list.");
                return true;
            }

            sender.sendMessage(ChatColor.GOLD + "-----[ Registered Drugs ]-----");

            Set<String> all = new TreeSet<>(DrugRegistry.getRegisteredDrugNames());
            for (String drugId : all) {
                DrugEffectProfile profile = DrugRegistry.getProfileById(drugId);
                if (profile == null) continue;

                sender.sendMessage(ChatColor.YELLOW + "- " + ChatColor.translateAlternateColorCodes('&', profile.getDisplayName()));
                for (String lore : profile.getLore()) {
                    sender.sendMessage(ChatColor.GRAY + "  " + ChatColor.translateAlternateColorCodes('&', lore));
                }
            }
            return true;
        }
        
        // /drugs achievements toggle
        if (args[0].equalsIgnoreCase("achievements") && args.length > 1 && args[1].equalsIgnoreCase("toggle")) {
            if (!sender.hasPermission("drugs.admin.achievements")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to toggle achievements.");
                return true;
            }
            
            // We'd need to modify the config file directly to toggle achievements
            // For now, just inform the user to edit the config file
            sender.sendMessage(ChatColor.YELLOW + "To enable/disable achievements, edit the achievements.yml file");
            sender.sendMessage(ChatColor.YELLOW + "and set 'enabled' to true or false, then use /drugs reload.");
            return true;
        }
        
        // /drugs overdose reload
        if (args[0].equalsIgnoreCase("overdose")) {
            if (!sender.hasPermission("drugs.admin.overdose")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to manage overdose settings.");
                return true;
            }
            
            if (args.length < 2) {
                sender.sendMessage(ChatColor.RED + "Usage: /drugs overdose [reload/reset]");
                return true;
            }
            
            // /drugs overdose reload
            if (args[1].equalsIgnoreCase("reload")) {
                OverdoseEffectManager.load(DrugsV2.getInstance().getDataFolder());
                sender.sendMessage(ChatColor.GREEN + "Overdose configuration reloaded successfully.");
                return true;
            }
            
            // /drugs overdose reset <player>
            if (args[1].equalsIgnoreCase("reset")) {
                if (args.length < 3) {
                    sender.sendMessage(ChatColor.RED + "Usage: /drugs overdose reset <player>");
                    return true;
                }
                
                Player target = Bukkit.getPlayer(args[2]);
                if (target == null) {
                    sender.sendMessage(ChatColor.RED + "Player not found or not online.");
                    return true;
                }
                
                OverdoseEffectManager.resetOverdoseCounts(target);
                sender.sendMessage(ChatColor.GREEN + "Reset all overdose counts for " + target.getName());
                target.sendMessage(ChatColor.YELLOW + "Your overdose counts have been reset by an admin.");
                return true;
            }
            
            sender.sendMessage(ChatColor.RED + "Unknown overdose subcommand. Try reload or reset.");
            return true;
        }

        sender.sendMessage(ChatColor.RED + "Unknown subcommand. Try /drugs help");
        return true;
    }

    private void giveItems(CommandSender sender, Player target, String id, List<ItemStack> items) {
        int types = 0;
        long delivered = 0;
        long remaining = 0;
        for (ItemStack item : items) {
            if (item == null) continue; // Disabled cures have no item.
            int amount = item.getAmount(); // Some inventories mutate the input stack.
            int leftover = target.getInventory().addItem(item).values().stream().mapToInt(ItemStack::getAmount).sum();
            if (leftover < amount) types++;
            delivered += amount - leftover;
            remaining += leftover;
        }
        if (delivered == 0) {
            sender.sendMessage(ChatColor.RED + target.getName() + " has no space for these items.");
            return;
        }

        String description = id.equalsIgnoreCase("all")
                ? types + (types == 1 ? " item type" : " item types")
                : delivered + "x " + id;
        String warning = remaining == 0 ? "" : ChatColor.YELLOW + " (" + remaining + " did not fit)";
        sender.sendMessage(ChatColor.GREEN + "Gave " + description + " to " + target.getName() + warning);
        target.sendMessage(ChatColor.GOLD + "You received " + description + " from " + sender.getName() + warning);
    }
}
