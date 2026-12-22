package de.relics;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Relics: permanent potion effects plus soulbound items with abilities.
 * Works next to NickPlugin and Deathban (everything is bound to the real UUID).
 */
public final class RelicsPlugin extends JavaPlugin {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private RelicManager manager;
    private NamespacedKey fireballKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        fireballKey = new NamespacedKey(this, "fireball");

        manager = new RelicManager(this);
        manager.loadRelics();
        manager.loadData();

        getServer().getPluginManager().registerEvents(new RelicListener(this, manager), this);

        PluginCommand command = getCommand("relic");
        if (command != null) {
            RelicCommand handler = new RelicCommand(this, manager);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        } else {
            getLogger().severe("Command /relic is missing in plugin.yml!");
        }

        long interval = Math.max(10L, getConfig().getLong("effect-refresh-ticks", 40L));
        getServer().getScheduler().runTaskTimer(this, manager::refreshAll, interval, interval);

        getLogger().info("Relics enabled with " + manager.getRelics().size() + " relics.");
    }

    @Override
    public void onDisable() {
        if (manager != null) {
            manager.save();
        }
    }

    public RelicManager getManager() {
        return manager;
    }

    /** Marks the fireballs shot by relic items (value: "relic:item"). */
    public NamespacedKey fireballKey() {
        return fireballKey;
    }

    /** Reloads config.yml and the relic definitions (player data stays). */
    public void reloadAll() {
        reloadConfig();
        manager.loadRelics();
    }

    /**
     * Reads messages.&lt;key&gt; from the config. Placeholders are key/value pairs.
     * The placeholder "relic" and "list" may contain MiniMessage and are parsed, all others are plain text.
     */
    public Component msg(String key, String... placeholders) {
        String raw = getConfig().getString("messages." + key, "<red>Missing message: " + key + "</red>");

        List<TagResolver> resolvers = new ArrayList<>();
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            String name = placeholders[i];
            if (name.equals("relic") || name.equals("list")) {
                resolvers.add(Placeholder.parsed(name, placeholders[i + 1]));
            } else {
                resolvers.add(Placeholder.unparsed(name, placeholders[i + 1]));
            }
        }
        return MINI.deserialize(raw, TagResolver.resolver(resolvers));
    }

    public void send(CommandSender receiver, String key, String... placeholders) {
        receiver.sendMessage(msg(key, placeholders));
    }
}
