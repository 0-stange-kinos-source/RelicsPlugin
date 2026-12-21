package de.relics;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * /relic [info] [player]                  your relics (other players: admin only)
 * /relic restore [player]                 give back missing relic items
 * /relic list                             all relics (admin)
 * /relic give <player> <relic>            (admin)
 * /relic take <player> <relic>            (admin)
 * /relic random <player>                  random relic from the automatic pool (admin)
 * /relic resetcooldown <player> [relic]   reset ability cooldowns (admin)
 * /relic set <relic> <setting> <value>    cooldown / damage / range / radius / bolts / duration (admin)
 * /relic reload                           (admin)
 */
public final class RelicCommand implements CommandExecutor, TabCompleter {

    private static final List<String> USER_SUBCOMMANDS = List.of("info", "restore");
    private static final List<String> ADMIN_SUBCOMMANDS =
            List.of("list", "give", "take", "random", "resetcooldown", "set", "reload");

    private final RelicsPlugin plugin;
    private final RelicManager manager;

    public RelicCommand(RelicsPlugin plugin, RelicManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "info" -> info(sender, args);
            case "restore" -> restore(sender, args);
            case "list", "give", "take", "random", "resetcooldown", "set", "reload" -> {
                if (!sender.hasPermission("relics.admin")) {
                    plugin.send(sender, "no-permission");
                    return true;
                }
                switch (sub) {
                    case "list" -> list(sender);
                    case "give" -> give(sender, args);
                    case "take" -> take(sender, args);
                    case "random" -> random(sender, args);
                    case "resetcooldown" -> resetCooldown(sender, args);
                    case "set" -> set(sender, args);
                    default -> {
                        plugin.reloadAll();
                        plugin.send(sender, "reloaded");
                    }
                }
            }
            default -> plugin.send(sender, "usage");
        }
        return true;
    }

    // ------------------------------------------------------------------

    /** /relic info [player] - looking at other players is for admins only. */
    private void info(CommandSender sender, String[] args) {
        if (!sender.hasPermission("relics.use")) {
            plugin.send(sender, "no-permission");
            return;
        }

        UUID uuid;
        String otherName = null;
        if (args.length >= 2) {
            if (!sender.hasPermission("relics.admin")) {
                plugin.send(sender, "no-permission");
                return;
            }
            Player online = Bukkit.getPlayerExact(args[1]);
            if (online != null) {
                uuid = online.getUniqueId();
                otherName = online.getName();
            } else {
                OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(args[1]);
                if (offline == null) {
                    plugin.send(sender, "player-not-found", "player", args[1]);
                    return;
                }
                uuid = offline.getUniqueId();
                otherName = offline.getName() != null ? offline.getName() : args[1];
            }
        } else {
            if (!(sender instanceof Player)) {
                plugin.send(sender, "player-only");
                return;
            }
            uuid = ((Player) sender).getUniqueId();
        }

        Set<String> ids = manager.getOwned(uuid);
        boolean any = false;
        for (String id : ids) {
            Relic relic = manager.get(id);
            if (relic == null || relic.secret()) {
                continue;
            }
            if (!any) {
                if (otherName == null) {
                    plugin.send(sender, "info-header");
                } else {
                    plugin.send(sender, "info-header-other", "player", otherName);
                }
                any = true;
            }
            plugin.send(sender, "info-entry", "relic", relic.displayName(), "ability", manager.describe(relic));
        }
        if (!any) {
            if (otherName == null) {
                plugin.send(sender, "info-none");
            } else {
                plugin.send(sender, "info-none-other", "player", otherName);
            }
        }
    }

    private void restore(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 2) {
            if (!sender.hasPermission("relics.admin")) {
                plugin.send(sender, "no-permission");
                return;
            }
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.send(sender, "player-not-found", "player", args[1]);
                return;
            }
        } else {
            if (!(sender instanceof Player)) {
                plugin.send(sender, "player-only");
                return;
            }
            if (!sender.hasPermission("relics.use")) {
                plugin.send(sender, "no-permission");
                return;
            }
            target = (Player) sender;
        }
        manager.applyEffects(target);
        manager.ensureItems(target, true);
        plugin.send(sender, "restored");
    }

    private void list(CommandSender sender) {
        plugin.send(sender, "list-header");
        for (Relic relic : manager.getVisibleRelics()) {
            String type = plugin.getConfig().getString(
                    relic.automatic() ? "messages.type-auto" : "messages.type-command", "?");
            plugin.send(sender, "list-entry", "id", relic.id(), "relic", relic.displayName(),
                    "type", type, "info", manager.describe(relic));
        }
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        Relic relic = manager.get(args[2]);
        if (relic == null) {
            plugin.send(sender, "unknown-relic", "name", args[2]);
            return;
        }
        if (!manager.give(target, relic)) {
            plugin.send(sender, "already-owned", "player", target.getName());
            return;
        }
        plugin.send(sender, "given", "player", target.getName(), "relic", relic.displayName());
        if (!relic.secret()) {
            plugin.send(target, "received", "relic", relic.displayName());
        }
    }

    private void take(CommandSender sender, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        Relic relic = manager.get(args[2]);
        if (relic == null) {
            plugin.send(sender, "unknown-relic", "name", args[2]);
            return;
        }
        if (!manager.take(target, relic)) {
            plugin.send(sender, "not-owned", "player", target.getName());
            return;
        }
        plugin.send(sender, "taken", "player", target.getName(), "relic", relic.displayName());
        if (!relic.secret()) {
            plugin.send(target, "lost", "relic", relic.displayName());
        }
    }

    private void random(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        int amount = Math.max(1, plugin.getConfig().getInt("first-join.amount", 1));
        List<Relic> given = manager.assignRandom(target, amount);
        if (given.isEmpty()) {
            plugin.send(sender, "random-none", "player", target.getName());
            return;
        }
        for (Relic relic : given) {
            plugin.send(sender, "given", "player", target.getName(), "relic", relic.displayName());
            plugin.send(target, "received", "relic", relic.displayName());
        }
    }

    /** /relic resetcooldown <player> [relic] */
    private void resetCooldown(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.send(sender, "player-not-found", "player", args[1]);
            return;
        }
        if (args.length >= 3) {
            Relic relic = manager.get(args[2]);
            if (relic == null) {
                plugin.send(sender, "unknown-relic", "name", args[2]);
                return;
            }
            manager.resetCooldown(target.getUniqueId(), relic.id());
            plugin.send(sender, "cooldown-reset", "player", target.getName(), "relic", relic.displayName());
        } else {
            manager.resetCooldown(target.getUniqueId(), null);
            plugin.send(sender, "cooldown-reset-all", "player", target.getName());
        }
    }

    // ------------------------------------------------------------------
    // /relic set <relic> <cooldown|damage|range|radius|bolts|duration> <value>
    // ------------------------------------------------------------------

    private static boolean supports(Ability ability, String setting) {
        return switch (setting) {
            case "cooldown" -> true;
            case "damage", "range" -> ability == Ability.SONIC_BOOM || ability == Ability.HEAVENLY_JUDGEMENT;
            case "radius", "bolts" -> ability == Ability.HEAVENLY_JUDGEMENT;
            case "duration" -> ability == Ability.LEVITATION;
            default -> false;
        };
    }

    private static List<String> settingsOf(Ability ability) {
        List<String> settings = new ArrayList<>();
        for (String setting : List.of("cooldown", "damage", "range", "radius", "bolts", "duration")) {
            if (supports(ability, setting)) {
                settings.add(setting);
            }
        }
        return settings;
    }

    private void set(CommandSender sender, String[] args) {
        if (args.length < 4) {
            plugin.send(sender, "usage");
            return;
        }
        Relic relic = manager.get(args[1]);
        if (relic == null) {
            plugin.send(sender, "unknown-relic", "name", args[1]);
            return;
        }
        String setting = args[2].toLowerCase(Locale.ROOT);
        Relic.ItemSpec item = relic.item();
        if (item == null || item.ability() == null || !supports(item.ability(), setting)) {
            plugin.send(sender, "set-unsupported", "relic", relic.displayName(), "setting", args[2]);
            return;
        }

        double value;
        try {
            value = Double.parseDouble(args[3].replace(',', '.'));
        } catch (NumberFormatException ex) {
            plugin.send(sender, "set-invalid");
            return;
        }

        double min;
        double max;
        boolean whole;
        switch (setting) {
            case "cooldown" -> {
                min = 0;
                max = 86400;
                whole = true;
            }
            case "damage" -> {
                min = 1;
                max = 1000;
                whole = false;
            }
            case "range" -> {
                min = 1;
                max = 100;
                whole = false;
            }
            case "radius" -> {
                min = 1;
                max = 30;
                whole = false;
            }
            case "bolts" -> {
                min = 1;
                max = 100;
                whole = true;
            }
            default -> {
                min = 1;
                max = 60;
                whole = true;
            }
        }

        if (Double.isNaN(value) || Double.isInfinite(value) || value < min || value > max) {
            plugin.send(sender, "set-invalid");
            return;
        }

        if (whole) {
            int number = (int) Math.round(value);
            manager.updateSetting(relic.id(), setting.equals("duration") ? "duration" : setting, number);
            value = number;
        } else {
            manager.updateSetting(relic.id(), setting, value);
        }
        plugin.send(sender, "set-done", "relic", relic.displayName(), "setting", setting,
                "value", RelicManager.formatNumber(value));
    }

    // ------------------------------------------------------------------
    // Tab completion (secret relics are never suggested)
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("relics.admin");
        List<String> options = new ArrayList<>();

        if (args.length == 1) {
            options.addAll(USER_SUBCOMMANDS);
            if (admin) {
                options.addAll(ADMIN_SUBCOMMANDS);
            }
            return filter(options, args[0]);
        }
        if (!admin) {
            return Collections.emptyList();
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            switch (sub) {
                case "info", "give", "take", "random", "restore", "resetcooldown" -> {
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        options.add(online.getName());
                    }
                    return filter(options, args[1]);
                }
                case "set" -> {
                    for (Relic relic : manager.getVisibleRelics()) {
                        if (relic.item() != null && relic.item().ability() != null) {
                            options.add(relic.id());
                        }
                    }
                    return filter(options, args[1]);
                }
                default -> {
                    return Collections.emptyList();
                }
            }
        }
        if (args.length == 3) {
            if (sub.equals("give") || sub.equals("take") || sub.equals("resetcooldown")) {
                for (Relic relic : manager.getVisibleRelics()) {
                    options.add(relic.id());
                }
                return filter(options, args[2]);
            }
            if (sub.equals("set")) {
                Relic relic = manager.get(args[1]);
                if (relic != null && relic.item() != null && relic.item().ability() != null) {
                    options.addAll(settingsOf(relic.item().ability()));
                }
                return filter(options, args[2]);
            }
        }
        return Collections.emptyList();
    }

    private List<String> filter(List<String> options, String typed) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                result.add(option);
            }
        }
        Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
        return result;
    }
}
