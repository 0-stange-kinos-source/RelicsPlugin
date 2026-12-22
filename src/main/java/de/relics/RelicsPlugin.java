package de.relics;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.NamespacedKey;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
        updateOldConfig();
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

    /** Updates a config.yml from 1.2.0: new Satan, Nether and Aether plus new messages. Saves a backup first. */
    private void updateOldConfig() {
        FileConfiguration config = getConfig();
        if (config.isSet("config-version")) {
            // 1.3.0 called the Nether item "Old Satan's Fireball"
            String path = "relics.nether.item.name";
            if ("<gold>Old Satan's Fireball".equals(config.getString(path))) {
                config.set(path, "<gold>Fireball");
                saveConfig();
            }
            return;
        }
        File file = new File(getDataFolder(), "config.yml");
        try (InputStreamReader reader = new InputStreamReader(getResource("config.yml"), StandardCharsets.UTF_8)) {
            Files.copy(file.toPath(), new File(getDataFolder(), "config-backup-1.2.yml").toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            YamlConfiguration fresh = YamlConfiguration.loadConfiguration(reader);

            replaceRelic(config, fresh, "nether", "nether");
            replaceRelic(config, fresh, "satan", "satan");
            replaceRelic(config, fresh, "cloud", "aether");

            for (String key : fresh.getConfigurationSection("messages").getKeys(false)) {
                String path = "messages." + key;
                if (!config.isSet(path) || key.equals("usage") || key.startsWith("set-")) {
                    config.set(path, fresh.getString(path));
                }
            }
            config.set("config-version", 2);
            saveConfig();
            getLogger().info("Updated config.yml, the old one is saved as config-backup-1.2.yml.");
        } catch (IOException ex) {
            getLogger().severe("Could not update config.yml: " + ex.getMessage());
        }
    }

    private static void replaceRelic(FileConfiguration config, YamlConfiguration fresh, String oldId, String newId) {
        if (!config.isSet("relics." + oldId)) {
            return;
        }
        config.set("relics." + oldId, null);
        ConfigurationSection section = fresh.getConfigurationSection("relics." + newId);
        for (Map.Entry<String, Object> entry : section.getValues(true).entrySet()) {
            if (!(entry.getValue() instanceof ConfigurationSection)) {
                config.set("relics." + newId + "." + entry.getKey(), entry.getValue());
            }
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
