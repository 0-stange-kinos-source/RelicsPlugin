package de.relics;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Holds the relic definitions and who owns which relic. Main thread only. */
public final class RelicManager {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final RelicsPlugin plugin;
    private final NamespacedKey itemKey;
    private final File dataFile;

    private final Map<String, Relic> relics = new LinkedHashMap<>();
    /** relic id (lowercase) -> the key as written in config.yml */
    private final Map<String, String> configKeys = new LinkedHashMap<>();
    /** player -> ids of owned relics. A key with an empty set means "already got the first-join relics". */
    private final Map<UUID, Set<String>> owned = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();

    public RelicManager(RelicsPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "relic");
        this.dataFile = new File(plugin.getDataFolder(), "data.yml");
    }

    // ------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------

    public void loadRelics() {
        relics.clear();
        configKeys.clear();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("relics");
        if (section == null) {
            plugin.getLogger().warning("No 'relics' section in config.yml!");
            return;
        }

        for (String rawId : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(rawId);
            if (entry == null) {
                continue;
            }
            String id = rawId.toLowerCase(Locale.ROOT);
            String display = entry.getString("display-name", rawId);
            boolean automatic = entry.getBoolean("automatic", false);
            boolean secret = entry.getBoolean("secret", false);

            List<Relic.EffectSpec> effects = new ArrayList<>();
            for (String line : entry.getStringList("effects")) {
                String[] parts = line.split(":");
                PotionEffectType type = lookupEffect(parts[0].trim());
                if (type == null) {
                    plugin.getLogger().warning("Relic '" + id + "': unknown effect '" + line + "'");
                    continue;
                }
                int level = 1;
                if (parts.length > 1) {
                    try {
                        level = Integer.parseInt(parts[1].trim());
                    } catch (NumberFormatException ex) {
                        plugin.getLogger().warning("Relic '" + id + "': invalid level in '" + line + "'");
                    }
                }
                // Config levels start at 1 (1 = level I), potion amplifiers start at 0
                effects.add(new Relic.EffectSpec(type, Math.max(0, level - 1)));
            }

            List<Passive> passives = new ArrayList<>();
            for (String name : entry.getStringList("passives")) {
                Passive passive = Passive.fromString(name);
                if (passive == null) {
                    plugin.getLogger().warning("Relic '" + id + "': unknown passive '" + name + "'");
                } else {
                    passives.add(passive);
                }
            }

            Relic.ItemSpec item = null;
            ConfigurationSection itemSection = entry.getConfigurationSection("item");
            if (itemSection != null) {
                Material material = Material.matchMaterial(itemSection.getString("material", "STICK"));
                if (material == null || material.isAir() || !material.isItem()) {
                    plugin.getLogger().warning("Relic '" + id + "': invalid item material, using STICK");
                    material = Material.STICK;
                }
                Ability ability = Ability.fromString(itemSection.getString("ability"));
                if (ability == null) {
                    plugin.getLogger().warning("Relic '" + id + "': no valid ability, the item will have no right-click effect");
                }
                List<Relic.EnchantSpec> enchantments = new ArrayList<>();
                for (String line : itemSection.getStringList("enchantments")) {
                    String[] parts = line.split(":");
                    NamespacedKey enchantKey = NamespacedKey.fromString(parts[0].trim().toLowerCase(Locale.ROOT));
                    Enchantment enchantment = enchantKey == null ? null : Registry.ENCHANTMENT.get(enchantKey);
                    if (enchantment == null) {
                        plugin.getLogger().warning("Relic '" + id + "': unknown enchantment '" + line + "'");
                        continue;
                    }
                    int level = 1;
                    if (parts.length > 1) {
                        try {
                            level = Integer.parseInt(parts[1].trim());
                        } catch (NumberFormatException ex) {
                            plugin.getLogger().warning("Relic '" + id + "': invalid level in '" + line + "'");
                        }
                    }
                    enchantments.add(new Relic.EnchantSpec(enchantment, Math.max(1, level)));
                }
                item = new Relic.ItemSpec(
                        material,
                        itemSection.getString("name", id),
                        itemSection.getStringList("lore"),
                        ability,
                        Math.max(0, itemSection.getInt("cooldown", 30)),
                        Math.max(0.0, itemSection.getDouble("damage", 10.0)),
                        Math.min(100.0, Math.max(1.0, itemSection.getDouble("range", 15.0))),
                        Math.min(60, Math.max(1, itemSection.getInt("duration", 5))),
                        Math.min(30.0, Math.max(1.0, itemSection.getDouble("radius", 5.0))),
                        Math.min(100, Math.max(1, itemSection.getInt("bolts", 30))),
                        itemSection.getBoolean("unbreakable", false),
                        enchantments);
            }

            relics.put(id, new Relic(id, display, automatic, secret, effects, passives, item));
            configKeys.put(id, rawId);
        }
    }

    private PotionEffectType lookupEffect(String name) {
        NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
        return key == null ? null : Registry.EFFECT.get(key);
    }

    public void loadData() {
        owned.clear();
        if (!dataFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String key : players.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                Set<String> ids = new LinkedHashSet<>();
                for (String relicId : players.getStringList(key)) {
                    ids.add(relicId.toLowerCase(Locale.ROOT));
                }
                owned.put(id, ids);
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Skipped invalid UUID in data.yml: " + key);
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Set<String>> entry : owned.entrySet()) {
            yaml.set("players." + entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(dataFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save data.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Queries
    // ------------------------------------------------------------------

    public Collection<Relic> getRelics() {
        return Collections.unmodifiableCollection(relics.values());
    }

    /** All relics that are not secret (for /relic list and tab completion). */
    public List<Relic> getVisibleRelics() {
        List<Relic> visible = new ArrayList<>();
        for (Relic relic : relics.values()) {
            if (!relic.secret()) {
                visible.add(relic);
            }
        }
        return visible;
    }

    /**
     * Changes a numeric item setting (cooldown, damage, range) of a relic, saves config.yml and reloads the relics.
     */
    public void updateSetting(String relicId, String setting, Object value) {
        String key = configKeys.getOrDefault(relicId, relicId);
        plugin.getConfig().set("relics." + key + ".item." + setting, value);
        plugin.saveConfig();
        loadRelics();
    }

    public Relic get(String id) {
        return id == null ? null : relics.get(id.toLowerCase(Locale.ROOT));
    }

    public Set<String> getOwned(UUID uuid) {
        Set<String> ids = owned.get(uuid);
        return ids == null ? Collections.emptySet() : Collections.unmodifiableSet(ids);
    }

    public boolean owns(Player player, String relicId) {
        return getOwned(player.getUniqueId()).contains(relicId);
    }

    /** @return true if the player owns a relic that has the given passive. */
    public boolean hasPassive(Player player, Passive passive) {
        for (String id : getOwned(player.getUniqueId())) {
            Relic relic = relics.get(id);
            if (relic != null && relic.passives().contains(passive)) {
                return true;
            }
        }
        return false;
    }

    public static String formatNumber(double value) {
        return value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    /** Short text for /relic: abilities and passives of a relic. */
    public String describe(Relic relic) {
        List<String> parts = new ArrayList<>();
        if (relic.item() != null && relic.item().ability() != null) {
            Relic.ItemSpec spec = relic.item();
            String text = spec.ability().prettyName() + ", " + spec.cooldownSeconds() + "s cooldown";
            switch (spec.ability()) {
                case SONIC_BOOM -> text += ", " + formatNumber(spec.damage()) + " damage, "
                        + formatNumber(spec.range()) + " range";
                case LEVITATION -> text += ", " + spec.durationSeconds() + "s levitation";
                case HEAVENLY_JUDGEMENT -> text += ", " + formatNumber(spec.damage()) + " damage, "
                        + formatNumber(spec.radius()) + " radius, " + spec.bolts() + " bolts, "
                        + formatNumber(spec.range()) + " range";
                default -> {
                }
            }
            parts.add(text);
        }
        for (Passive passive : relic.passives()) {
            parts.add(passive.prettyName());
        }
        if (parts.isEmpty() && relic.item() != null) {
            parts.add("item");
        }
        return parts.isEmpty() ? "effects only" : String.join(", ", parts);
    }

    // ------------------------------------------------------------------
    // Giving and taking
    // ------------------------------------------------------------------

    /** @return false if the player already owns the relic. */
    public boolean give(Player player, Relic relic) {
        Set<String> ids = owned.computeIfAbsent(player.getUniqueId(), k -> new LinkedHashSet<>());
        if (!ids.add(relic.id())) {
            return false;
        }
        save();
        applyEffects(player);
        ensureItems(player, true);
        return true;
    }

    /** @return false if the player does not own the relic. */
    public boolean take(Player player, Relic relic) {
        Set<String> ids = owned.get(player.getUniqueId());
        if (ids == null || !ids.remove(relic.id())) {
            return false;
        }
        save();

        // Remove the items of this relic
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (relic.id().equals(relicIdOf(inventory.getItem(slot)))) {
                inventory.setItem(slot, null);
            }
        }
        // Remove the permanent effects of this relic, then re-apply those of the remaining relics
        for (Relic.EffectSpec spec : relic.effects()) {
            PotionEffect current = player.getPotionEffect(spec.type());
            if (current != null && current.getDuration() == PotionEffect.INFINITE_DURATION) {
                player.removePotionEffect(spec.type());
            }
        }
        applyEffects(player);
        return true;
    }

    /**
     * Gives up to {@code amount} random relics from the automatic pool that the player does not own yet.
     *
     * @return the relics that were given (may be empty)
     */
    public List<Relic> assignRandom(Player player, int amount) {
        Set<String> ids = owned.computeIfAbsent(player.getUniqueId(), k -> new LinkedHashSet<>());

        List<Relic> pool = new ArrayList<>();
        for (Relic relic : relics.values()) {
            if (relic.automatic() && !ids.contains(relic.id())) {
                pool.add(relic);
            }
        }
        Collections.shuffle(pool, ThreadLocalRandom.current());

        List<Relic> given = new ArrayList<>();
        for (int i = 0; i < Math.min(amount, pool.size()); i++) {
            Relic relic = pool.get(i);
            ids.add(relic.id());
            given.add(relic);
        }
        save();
        if (!given.isEmpty()) {
            applyEffects(player);
            ensureItems(player, true);
        }
        return given;
    }

    // ------------------------------------------------------------------
    // Join handling
    // ------------------------------------------------------------------

    public void handleJoin(Player player) {
        UUID id = player.getUniqueId();

        if (!owned.containsKey(id) && !player.hasPlayedBefore()
                && plugin.getConfig().getBoolean("first-join.enabled", true)) {
            int amount = Math.max(0, plugin.getConfig().getInt("first-join.amount", 1));
            List<Relic> given = assignRandom(player, amount);
            owned.computeIfAbsent(id, k -> new LinkedHashSet<>()); // marks the player as handled
            save();

            if (!given.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (Relic relic : given) {
                    names.add(relic.displayName());
                }
                String list = String.join("<gray>, ", names);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) {
                        plugin.send(player, "first-join", "list", list);
                    }
                }, 40L);
            }
        }

        applyEffects(player);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                ensureItems(player, true);
            }
        }, 5L);
    }

    // ------------------------------------------------------------------
    // Effects
    // ------------------------------------------------------------------

    /** Re-applies missing permanent effects of all owned relics. */
    public void applyEffects(Player player) {
        Set<String> ids = owned.get(player.getUniqueId());
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (String id : ids) {
            Relic relic = relics.get(id);
            if (relic == null) {
                continue;
            }
            for (Relic.EffectSpec spec : relic.effects()) {
                PotionEffect current = player.getPotionEffect(spec.type());
                if (current == null || current.getAmplifier() < spec.amplifier()) {
                    player.addPotionEffect(new PotionEffect(
                            spec.type(), PotionEffect.INFINITE_DURATION, spec.amplifier(), false, false, true));
                }
            }
        }
    }

    /** Called by the repeating task. */
    public void refreshAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            applyEffects(player);
        }
    }

    // ------------------------------------------------------------------
    // Items
    // ------------------------------------------------------------------

    public ItemStack createItem(Relic relic) {
        Relic.ItemSpec spec = relic.item();
        ItemStack stack = new ItemStack(spec.material());
        stack.editMeta(meta -> {
            meta.displayName(MM.deserialize("<!italic>" + spec.name()));
            List<Component> lore = new ArrayList<>();
            for (String line : spec.lore()) {
                lore.add(MM.deserialize("<!italic>" + line));
            }
            meta.lore(lore);
            meta.setEnchantmentGlintOverride(true);
            meta.setUnbreakable(spec.unbreakable());
            for (Relic.EnchantSpec enchant : spec.enchantments()) {
                meta.addEnchant(enchant.enchantment(), enchant.level(), true);
            }
            meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, relic.id());
        });
        return stack;
    }

    /** @return the relic id stored in the item, or null if it is not a relic item. */
    public String relicIdOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return null;
        }
        return stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
    }

    public boolean isRelicItem(ItemStack stack) {
        return relicIdOf(stack) != null;
    }

    private boolean hasItem(Player player, String relicId) {
        for (ItemStack stack : player.getInventory().getContents()) {
            if (relicId.equals(relicIdOf(stack))) {
                return true;
            }
        }
        return false;
    }

    /** Gives every owned relic item that is missing from the inventory. */
    public void ensureItems(Player player, boolean warnIfFull) {
        Set<String> ids = owned.get(player.getUniqueId());
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            Relic relic = relics.get(id);
            if (relic == null || relic.item() == null || hasItem(player, id)) {
                continue;
            }
            Map<Integer, ItemStack> leftover = player.getInventory().addItem(createItem(relic));
            if (!leftover.isEmpty() && warnIfFull) {
                plugin.send(player, "inventory-full");
            }
        }
    }

    // ------------------------------------------------------------------
    // Abilities
    // ------------------------------------------------------------------

    /** Resets the ability cooldown of one relic (relicId != null) or of all relics of a player. */
    public void resetCooldown(UUID uuid, String relicId) {
        if (relicId == null) {
            cooldowns.remove(uuid);
            return;
        }
        Map<String, Long> playerCooldowns = cooldowns.get(uuid);
        if (playerCooldowns != null) {
            playerCooldowns.remove(relicId);
        }
    }

    public void useAbility(Player player, String relicId) {
        Relic relic = relics.get(relicId);
        if (relic == null || relic.item() == null || relic.item().ability() == null || !owns(player, relicId)) {
            return;
        }

        long now = System.currentTimeMillis();
        Map<String, Long> playerCooldowns = cooldowns.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
        long readyAt = playerCooldowns.getOrDefault(relicId, 0L);
        if (now < readyAt) {
            long seconds = (readyAt - now + 999L) / 1000L;
            player.sendActionBar(plugin.msg("cooldown", "seconds", String.valueOf(seconds)));
            return;
        }

        if (!AbilityExecutor.execute(relic.item().ability(), plugin, player, relic.item())) {
            player.sendActionBar(plugin.msg("no-target"));
            return;
        }
        playerCooldowns.put(relicId, now + relic.item().cooldownSeconds() * 1000L);
        player.sendActionBar(plugin.msg("ability-used", "relic", relic.displayName()));
    }
}
