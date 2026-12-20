package de.relics;

import org.bukkit.Bukkit;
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

/**
 * /relic                                  your relics
 * /relic restore [player]                 give back missing relic items
 * /relic list                             all relics (admin)
 * /relic give <player> <relic>            (admin)
 * /relic take <player> <relic>            (admin)
 * /relic random <player>                  random relic from the automatic pool (admin)
 * /relic set <relic> <setting> <value>    cooldown / damage / range of an item ability (admin)
 * /relic reload                           (admin)
 */
public final class RelicCommand implements CommandExecutor, TabCompleter {

    private static final List<String> USER_SUBCOMMANDS = List.of("info", "restore");
    private static final List<String> ADMIN_SUBCOMMANDS = List.of("list", "give", "take", "random", "set", "reload");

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
            case "info" -> info(sender);
            case "restore" -> restore(sender, args);
            case "list", "give", "take", "random", "set", "reload" -> {
                if (!sender.hasPermission("relics.admin")) {
                    plugin.send(sender, "no-permission");
                    return true;
                }
                switch (sub) {
                    case "list" -> list(sender);
                    case "give" -> give(sender, args);
                    case "take" -> take(sender, args);
                    case "random" -> random(sender, args);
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

    private void info(CommandSender sender) {
        if (!(sender instanceof Player)) {
            plugin.send(sender, "player-only");
            return;
        }
        if (!sender.hasPermission("relics.use")) {
            plugin.send(sender, "no-permission");
            return;
        }
        Player player = (Player) sender;
        Set<String> ids = manager.getOwned(player.getUniqueId());

        boolean any = false;
        for (String id : ids) {
            Relic relic = manager.get(id);
            if (relic == null || relic.secret()) {
                continue;
            }
            if (!any) {
                plugin.send(sender, "info-header");
                any = true;
            }
            plugin.send(sender, "info-entry", "relic", relic.displayName(), "ability", manager.describe(relic));
        }
        if (!any) {
            plugin.send(sender, "info-none");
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

    /** /relic set <relic> <cooldown|damage|range> <value> */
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
        boolean hasAbility = item != null && item.ability() != null;
        boolean sonic = hasAbility && item.ability() == Ability.SONIC_BOOM;

        boolean supported = switch (setting) {
            case "cooldown" -> hasAbility;
            case "damage", "range" -> sonic;
            default -> false;
        };
        if (!supported) {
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
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            plugin.send(sender, "set-invalid");
            return;
        }

        switch (setting) {
            case "cooldown" -> {
                if (value < 0 || value > 86400) {
                    plugin.send(sender, "set-invalid");
                    return;
                }
                value = Math.round(value);
                manager.updateSetting(relic.id(), "cooldown", (int) value);
            }
            case "damage" -> {
                if (value < 0 || value > 1000) {
                    plugin.send(sender, "set-invalid");
                    return;
                }
                manager.updateSetting(relic.id(), "damage", value);
            }
            default -> {
                if (value < 1 || value > 100) {
                    plugin.send(sender, "set-invalid");
                    return;
                }
                manager.updateSetting(relic.id(), "range", value);
            }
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
                case "give", "take", "random", "restore" -> {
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
            if (sub.equals("give") || sub.equals("take")) {
                for (Relic relic : manager.getVisibleRelics()) {
                    options.add(relic.id());
                }
                return filter(options, args[2]);
            }
            if (sub.equals("set")) {
                Relic relic = manager.get(args[1]);
                if (relic != null && relic.item() != null && relic.item().ability() != null) {
                    options.add("cooldown");
                    if (relic.item().ability() == Ability.SONIC_BOOM) {
                        options.add("damage");
                        options.add("range");
                    }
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
