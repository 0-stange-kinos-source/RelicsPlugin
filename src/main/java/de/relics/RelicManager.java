package de.relics;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.UseCooldownComponent;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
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

    /** Identifies one relic item: the relic and the item inside of it. */
    public record ItemRef(String relicId, String itemId) {
        String key() {
            return relicId + ":" + itemId;
        }
    }

    /** Result of {@link #give}: whether the relic was given and which relics had to make room for it. */
    public record GiveResult(boolean given, List<Relic> replaced) {
    }

    /** Result of {@link #assignRandom}. */
    public record AssignResult(List<Relic> given, List<Relic> replaced) {
    }

    private final RelicsPlugin plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey effectsKey;
    private final File dataFile;

    private final Map<String, Relic> relics = new LinkedHashMap<>();
    /** relic id (lowercase) -> the key as written in config.yml */
    private final Map<String, String> configKeys = new LinkedHashMap<>();
    /** "relic:item" -> config path of the item section */
    private final Map<String, String> itemPaths = new HashMap<>();
    /** player -> ids of owned relics (oldest first). A key with an empty set means "first-join already handled". */
    private final Map<UUID, Set<String>> owned = new ConcurrentHashMap<>();
    /** player -> ("relic:item" -> time when the ability is ready again) */
    private final Map<UUID, Map<String, Long>> cooldowns = new ConcurrentHashMap<>();

    public RelicManager(RelicsPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "relic");
        this.effectsKey = new NamespacedKey(plugin, "effects");
        this.dataFile = new File(plugin.getDataFolder(), "data.yml");
    }

    // ------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------

    public void loadRelics() {
        relics.clear();
        configKeys.clear();
        itemPaths.clear();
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

            // Items: either several under "items:" or a single one under "item:" (id "main")
            List<Relic.ItemSpec> items = new ArrayList<>();
            ConfigurationSection itemsSection = entry.getConfigurationSection("items");
            if (itemsSection != null) {
                for (String rawItemId : itemsSection.getKeys(false)) {
                    ConfigurationSection itemSection = itemsSection.getConfigurationSection(rawItemId);
                    if (itemSection != null) {
                        items.add(parseItem(id, rawItemId.toLowerCase(Locale.ROOT),
                                "relics." + rawId + ".items." + rawItemId, itemSection));
                    }
                }
            } else {
                ConfigurationSection itemSection = entry.getConfigurationSection("item");
                if (itemSection != null) {
                    items.add(parseItem(id, "main", "relics." + rawId + ".item", itemSection));
                }
            }

            relics.put(id, new Relic(id, display, automatic, secret, effects, passives, items));
            configKeys.put(id, rawId);
        }
    }

    private Relic.ItemSpec parseItem(String relicId, String itemId, String path, ConfigurationSection section) {
        Material material = Material.matchMaterial(section.getString("material", "STICK"));
        if (material == null || material.isAir() || !material.isItem()) {
            plugin.getLogger().warning("Relic '" + relicId + "': invalid item material, using STICK");
            material = Material.STICK;
        }
        Ability ability = Ability.fromString(section.getString("ability"));
        if (ability == null && section.isSet("ability")) {
            plugin.getLogger().warning("Relic '" + relicId + "' item '" + itemId
                    + "': no valid ability, the item will have no right-click effect");
        }

        List<Relic.EnchantSpec> enchantments = new ArrayList<>();
        for (String line : section.getStringList("enchantments")) {
            String[] parts = line.split(":");
            NamespacedKey enchantKey = NamespacedKey.fromString(parts[0].trim().toLowerCase(Locale.ROOT));
            Enchantment enchantment = enchantKey == null ? null : Registry.ENCHANTMENT.get(enchantKey);
            if (enchantment == null) {
                plugin.getLogger().warning("Relic '" + relicId + "': unknown enchantment '" + line + "'");
                continue;
            }
            int level = 1;
            if (parts.length > 1) {
                try {
                    level = Integer.parseInt(parts[1].trim());
                } catch (NumberFormatException ex) {
                    plugin.getLogger().warning("Relic '" + relicId + "': invalid level in '" + line + "'");
                }
            }
            enchantments.add(new Relic.EnchantSpec(enchantment, Math.max(1, level)));
        }

        itemPaths.put(relicId + ":" + itemId, path);
        return new Relic.ItemSpec(
                itemId,
                material,
                section.getString("name", relicId),
                section.getStringList("lore"),
                ability,
                (int) clamp(section.getInt("cooldown", 30), 0, 86400),
                clamp(section.getDouble("damage", 10.0), 1.0, 1000.0),
                clamp(section.getDouble("range", 15.0), 1.0, 100.0),
                (int) clamp(section.getInt("duration", 5), 1, 3600),
                clamp(section.getDouble("radius", 5.0), 1.0, 30.0),
                (int) clamp(section.getInt("bolts", 30), 1, 100),
                (int) clamp(section.getInt("amount", 30), 1, 200),
                section.getString("potion"),
                section.getBoolean("unbreakable", false),
                enchantments,
                clamp(section.getDouble("damageradius", 4.0), 1.0, 30.0),
                clamp(section.getDouble("explosionradius", 2.0), 0.0, 10.0),
                section.getBoolean("fire", false));
    }

    private static double clamp(double value, double min, double max) {
        return Math.min(max, Math.max(min, value));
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
                    ids.add(currentId(relicId.toLowerCase(Locale.ROOT)));
                }
                owned.put(id, ids);
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Skipped invalid UUID in data.yml: " + key);
            }
        }
    }

    /** Maps the id of a renamed relic to its new id. */
    private String currentId(String relicId) {
        String renamed = switch (relicId) {
            case "cloud" -> "aether";
            case "satan" -> "demon";
            case "heavenly" -> "angel";
            default -> relicId;
        };
        return !relics.containsKey(relicId) && relics.containsKey(renamed) ? renamed : relicId;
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

    public int maxRelicsPerPlayer() {
        return plugin.getConfig().getInt("max-relics-per-player", 0);
    }

    public static String formatNumber(double value) {
        return value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    /** Short text for /relic: abilities and passives of a relic. */
    public String describe(Relic relic) {
        List<String> parts = new ArrayList<>();
        for (Relic.ItemSpec spec : relic.items()) {
            if (spec.ability() == null) {
                parts.add("item");
                continue;
            }
            String text = spec.ability().prettyName() + ", " + spec.cooldownSeconds() + "s cooldown";
            switch (spec.ability()) {
                case SONIC_BOOM -> text += ", " + formatNumber(spec.damage()) + " damage, "
                        + formatNumber(spec.range()) + " range";
                case LEVITATION, CONCEALMENT -> text += ", " + spec.durationSeconds() + "s duration";
                case LIGHTNING_STORM -> text += ", " + formatNumber(spec.damage()) + " damage, "
                        + formatNumber(spec.radius()) + " radius, " + spec.bolts() + " bolts, "
                        + formatNumber(spec.range()) + " range";
                case TNT_STRIKE -> text += ", " + spec.amount() + " TNT, "
                        + formatNumber(spec.radius()) + " radius, " + formatNumber(spec.range()) + " range";
                case FIREBALL, FIRE_RAIN -> {
                    text += ", " + formatNumber(spec.damage()) + " damage, "
                            + formatNumber(spec.damageRadius()) + " damage radius, "
                            + formatNumber(spec.explosionRadius()) + " explosion radius, "
                            + formatNumber(spec.range()) + " range, fire " + (spec.fire() ? "on" : "off");
                    if (spec.ability() == Ability.FIRE_RAIN) {
                        text += ", " + spec.amount() + " fireballs, " + formatNumber(spec.radius()) + " radius";
                    }
                }
                default -> {
                }
            }
            parts.add(text);
        }
        for (Passive passive : relic.passives()) {
            parts.add(passive.prettyName());
        }
        return parts.isEmpty() ? "effects only" : String.join("; ", parts);
    }

    /**
     * Changes a numeric item setting (cooldown, damage, range, ...) of a relic item, saves config.yml and reloads
     * the relics.
     */
    public void updateSetting(String relicId, String itemId, String setting, Object value) {
        String path = itemPaths.get(relicId + ":" + itemId);
        if (path == null) {
            return;
        }
        plugin.getConfig().set(path + "." + setting, value);
        plugin.saveConfig();
        loadRelics();
    }

    // ------------------------------------------------------------------
    // Giving and taking
    // ------------------------------------------------------------------

    /**
     * Gives a relic. If max-relics-per-player is reached, the oldest relics are replaced.
     * The result says whether the relic was given (false = the player already owns it).
     */
    public GiveResult give(Player player, Relic relic) {
        Set<String> ids = owned.computeIfAbsent(player.getUniqueId(), k -> new LinkedHashSet<>());
        if (ids.contains(relic.id())) {
            return new GiveResult(false, List.of());
        }
        List<Relic> replaced = makeRoom(player, ids, 1);
        ids.add(relic.id());
        save();
        applyEffects(player);
        ensureItems(player, true);
        announceRelics(player, List.of(relic));
        return new GiveResult(true, replaced);
    }

    /** @return false if the player does not own the relic. */
    public boolean take(Player player, Relic relic) {
        Set<String> ids = owned.get(player.getUniqueId());
        if (ids == null || !ids.remove(relic.id())) {
            return false;
        }
        save();
        cleanup(player, relic);
        return true;
    }

    /** Removes the items and the permanent effects of a relic from the player. */
    private void cleanup(Player player, Relic relic) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemRef ref = refOf(inventory.getItem(slot));
            if (ref != null && ref.relicId().equals(relic.id())) {
                inventory.setItem(slot, null);
            }
        }
        for (Relic.EffectSpec spec : relic.effects()) {
            PotionEffect current = player.getPotionEffect(spec.type());
            if (current != null && current.getDuration() == PotionEffect.INFINITE_DURATION) {
                player.removePotionEffect(spec.type());
            }
        }
        applyEffects(player);
    }

    /** Removes the oldest relics until {@code incoming} more relics fit into max-relics-per-player. */
    private List<Relic> makeRoom(Player player, Set<String> ids, int incoming) {
        int max = maxRelicsPerPlayer();
        List<Relic> removed = new ArrayList<>();
        if (max <= 0) {
            return removed;
        }
        while (!ids.isEmpty() && ids.size() + incoming > max) {
            String oldest = ids.iterator().next();
            ids.remove(oldest);
            Relic relic = relics.get(oldest);
            if (relic != null) {
                removed.add(relic);
                cleanup(player, relic);
            }
        }
        return removed;
    }

    /**
     * Gives up to {@code amount} random relics from the automatic pool that the player does not own yet
     * (every relic of the pool has the same chance). Respects max-relics-per-player.
     */
    public AssignResult assignRandom(Player player, int amount) {
        AssignResult result = assignSilently(player, amount);
        announceRelics(player, result.given());
        return result;
    }

    private AssignResult assignSilently(Player player, int amount) {
        Set<String> ids = owned.computeIfAbsent(player.getUniqueId(), k -> new LinkedHashSet<>());

        List<Relic> pool = new ArrayList<>();
        for (Relic relic : relics.values()) {
            if (relic.automatic() && !ids.contains(relic.id())) {
                pool.add(relic);
            }
        }
        Collections.shuffle(pool, ThreadLocalRandom.current());

        int limit = Math.min(amount, pool.size());
        int max = maxRelicsPerPlayer();
        if (max > 0) {
            limit = Math.min(limit, max);
        }

        List<Relic> given = new ArrayList<>(pool.subList(0, Math.max(0, limit)));
        List<Relic> replaced = new ArrayList<>();
        if (!given.isEmpty()) {
            replaced = makeRoom(player, ids, given.size());
            for (Relic relic : given) {
                ids.add(relic.id());
            }
            save();
            applyEffects(player);
            ensureItems(player, true);
        }
        return new AssignResult(given, replaced);
    }

    // ------------------------------------------------------------------
    // Join handling
    // ------------------------------------------------------------------

    public void handleJoin(Player player) {
        UUID id = player.getUniqueId();

        if (!owned.containsKey(id) && !player.hasPlayedBefore()
                && plugin.getConfig().getBoolean("first-join.enabled", true)) {
            int amount = Math.max(0, plugin.getConfig().getInt("first-join.amount", 1));
            AssignResult result = assignSilently(player, amount);
            owned.computeIfAbsent(id, k -> new LinkedHashSet<>()); // marks the player as handled
            save();

            if (!result.given().isEmpty()) {
                String list = names(result.given());
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) {
                        plugin.send(player, "first-join", "list", list);
                        announce(player, list);
                    }
                }, 40L);
            }
        }

        removeOldNetherResistance(player);
        applyEffects(player);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                refreshItems(player);
                ensureItems(player, true);
                showCooldowns(player);
            }
        }, 5L);
    }

    /** Nether lost Resistance: removes the old permanent effect if no owned relic grants it. */
    private void removeOldNetherResistance(Player player) {
        PotionEffectType resistance = lookupEffect("resistance");
        Set<String> ids = getOwned(player.getUniqueId());
        if (resistance == null || !ids.contains("nether")) {
            return;
        }
        for (String id : ids) {
            Relic relic = relics.get(id);
            if (relic != null && relic.effects().stream().anyMatch(e -> e.type().equals(resistance))) {
                return;
            }
        }
        PotionEffect current = player.getPotionEffect(resistance);
        if (current != null && current.getDuration() == PotionEffect.INFINITE_DURATION) {
            player.removePotionEffect(resistance);
        }
    }

    private static String names(List<Relic> list) {
        List<String> names = new ArrayList<>();
        for (Relic relic : list) {
            names.add(relic.displayName());
        }
        return String.join("<gray>, ", names);
    }

    /** Title for newly received relics, never for secret ones. */
    private void announceRelics(Player player, List<Relic> received) {
        List<Relic> visible = received.stream().filter(relic -> !relic.secret()).toList();
        if (!visible.isEmpty()) {
            announce(player, names(visible));
        }
    }

    /** Big title on the screen of the player who received the relic (only this player sees it). */
    private void announce(Player player, String list) {
        if (!plugin.getConfig().getBoolean("announcement.enabled", true)) {
            return;
        }
        long fadeIn = Math.max(0, plugin.getConfig().getInt("announcement.fade-in", 10));
        long stay = Math.max(1, plugin.getConfig().getInt("announcement.stay", 80));
        long fadeOut = Math.max(0, plugin.getConfig().getInt("announcement.fade-out", 20));

        Title title = Title.title(
                plugin.msg("announce-title", "list", list),
                plugin.msg("announce-subtitle", "list", list),
                Title.Times.times(Duration.ofMillis(fadeIn * 50L), Duration.ofMillis(stay * 50L),
                        Duration.ofMillis(fadeOut * 50L)));
        player.showTitle(title);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
    }

    // ------------------------------------------------------------------
    // Effects
    // ------------------------------------------------------------------

    /**
     * Keeps the permanent effects of a player up to date. What Relics applied is remembered on the player, so
     * effects that were removed or changed with /relic effect also disappear for players who were offline.
     */
    public void applyEffects(Player player) {
        Map<PotionEffectType, Integer> wanted = new LinkedHashMap<>();
        for (String id : getOwned(player.getUniqueId())) {
            Relic relic = relics.get(id);
            if (relic == null) {
                continue;
            }
            for (Relic.EffectSpec spec : relic.effects()) {
                wanted.merge(spec.type(), spec.amplifier(), Math::max);
            }
        }

        String before = player.getPersistentDataContainer()
                .getOrDefault(effectsKey, PersistentDataType.STRING, "");
        for (String entry : before.split(",")) {
            int split = entry.lastIndexOf('=');
            if (split < 0) {
                continue;
            }
            PotionEffectType type = lookupEffect(entry.substring(0, split));
            if (type == null || String.valueOf(wanted.get(type)).equals(entry.substring(split + 1))) {
                continue;
            }
            PotionEffect current = player.getPotionEffect(type);
            if (current != null && current.getDuration() == PotionEffect.INFINITE_DURATION) {
                player.removePotionEffect(type);
            }
        }

        List<String> applied = new ArrayList<>();
        wanted.forEach((type, amplifier) -> {
            PotionEffect current = player.getPotionEffect(type);
            if (current == null || current.getAmplifier() < amplifier) {
                player.addPotionEffect(new PotionEffect(
                        type, PotionEffect.INFINITE_DURATION, amplifier, false, false, true));
            }
            applied.add(type.getKey() + "=" + amplifier);
        });
        String after = String.join(",", applied);
        if (!after.equals(before)) {
            player.getPersistentDataContainer().set(effectsKey, PersistentDataType.STRING, after);
        }
    }

    public PotionEffectType effect(String name) {
        return lookupEffect(name);
    }

    /**
     * Adds, changes (level &gt; 0) or removes (level 0) a permanent effect of a relic and saves config.yml.
     *
     * @return false if the relic did not have the effect that should be removed
     */
    public boolean setEffect(Relic relic, PotionEffectType type, int level) {
        String path = "relics." + configKeys.get(relic.id()) + ".effects";
        List<String> lines = new ArrayList<>(plugin.getConfig().getStringList(path));
        boolean had = lines.removeIf(line -> type.equals(lookupEffect(line.split(":")[0].trim())));
        if (level == 0 && !had) {
            return false;
        }
        if (level > 0) {
            lines.add(type.getKey().getKey() + ":" + level);
        }
        plugin.getConfig().set(path, lines);
        plugin.saveConfig();
        loadRelics();
        refreshAll();
        return true;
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

    public ItemStack createItem(Relic relic, Relic.ItemSpec spec) {
        ItemStack stack = new ItemStack(spec.material());
        String reference = relic.id() + ":" + spec.id();
        stack.editMeta(meta -> {
            meta.displayName(MM.deserialize("<!italic>" + spec.name()));
            List<Component> lore = new ArrayList<>();
            for (String line : spec.lore()) {
                lore.add(MM.deserialize("<!italic>" + line));
            }
            meta.lore(lore);
            meta.setEnchantmentGlintOverride(true);
            if (spec.ability() == Ability.INFINITE_PEARL) {
                setCooldownGroup(meta, relic, spec);
            }
            meta.setUnbreakable(spec.unbreakable());
            for (Relic.EnchantSpec enchant : spec.enchantments()) {
                meta.addEnchant(enchant.enchantment(), enchant.level(), true);
            }
            if (meta instanceof PotionMeta && "invisibility".equalsIgnoreCase(spec.potion())) {
                ((PotionMeta) meta).setBasePotionType(PotionType.INVISIBILITY);
            }
            meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, reference);
        });
        return stack;
    }

    /** Own cooldown group, so normal ender pearls are not affected by the relic cooldown. */
    private void setCooldownGroup(ItemMeta meta, Relic relic, Relic.ItemSpec spec) {
        UseCooldownComponent cooldown = meta.getUseCooldown();
        cooldown.setCooldownGroup(new NamespacedKey(plugin, relic.id() + "_" + spec.id()));
        cooldown.setCooldownSeconds(Math.max(0.05f, spec.cooldownSeconds()));
        meta.setUseCooldown(cooldown);
    }

    /** Shows the remaining ability cooldown on the relic ender pearl. */
    public void showCooldowns(Player player) {
        Map<String, Long> playerCooldowns = cooldowns.getOrDefault(player.getUniqueId(), Map.of());
        for (ItemStack stack : player.getInventory().getContents()) {
            ItemRef ref = refOf(stack);
            Relic relic = ref == null ? null : relics.get(ref.relicId());
            Relic.ItemSpec spec = relic == null ? null : relic.item(ref.itemId());
            if (spec == null || spec.ability() != Ability.INFINITE_PEARL) {
                continue;
            }
            stack.editMeta(meta -> setCooldownGroup(meta, relic, spec));
            long left = playerCooldowns.getOrDefault(ref.key(), 0L) - System.currentTimeMillis();
            player.setCooldown(stack, (int) Math.max(0L, (left + 49L) / 50L));
        }
    }

    /** @return which relic item this is, or null if it is not a relic item. */
    public ItemRef refOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return null;
        }
        String value = stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (value == null) {
            return null;
        }
        int colon = value.indexOf(':');
        if (colon > 0) {
            return new ItemRef(value.substring(0, colon), value.substring(colon + 1));
        }
        // Items from an older version only stored the relic id: they are the first item of the relic
        Relic relic = relics.get(value);
        String itemId = relic != null && !relic.items().isEmpty() ? relic.items().get(0).id() : "main";
        return new ItemRef(value, itemId);
    }

    public boolean isRelicItem(ItemStack stack) {
        return refOf(stack) != null;
    }

    private boolean hasItem(Player player, String relicId, String itemId) {
        for (ItemStack stack : player.getInventory().getContents()) {
            ItemRef ref = refOf(stack);
            if (ref != null && ref.relicId().equals(relicId) && ref.itemId().equals(itemId)) {
                return true;
            }
        }
        return false;
    }

    /** Replaces outdated relic items (old name or description, renamed relic) with the current ones. */
    private void refreshItems(Player player) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            ItemRef ref = refOf(stack);
            if (ref == null) {
                continue;
            }
            Relic relic = relics.get(currentId(ref.relicId()));
            Relic.ItemSpec spec = relic == null ? null : relic.item(ref.itemId());
            if (spec == null) {
                continue;
            }
            ItemStack fresh = createItem(relic, spec);
            if (!relic.id().equals(ref.relicId())
                    || !java.util.Objects.equals(stack.getItemMeta().displayName(), fresh.getItemMeta().displayName())
                    || !java.util.Objects.equals(stack.getItemMeta().lore(), fresh.getItemMeta().lore())) {
                inventory.setItem(slot, fresh);
            }
        }
    }

    /** Gives every owned relic item that is missing from the inventory. */
    public void ensureItems(Player player, boolean warnIfFull) {
        Set<String> ids = owned.get(player.getUniqueId());
        if (ids == null) {
            return;
        }
        boolean full = false;
        for (String id : ids) {
            Relic relic = relics.get(id);
            if (relic == null) {
                continue;
            }
            for (Relic.ItemSpec spec : relic.items()) {
                if (hasItem(player, relic.id(), spec.id())) {
                    continue;
                }
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(createItem(relic, spec));
                if (!leftover.isEmpty()) {
                    full = true;
                }
            }
        }
        if (full && warnIfFull) {
            plugin.send(player, "inventory-full");
        }
    }

    // ------------------------------------------------------------------
    // Abilities
    // ------------------------------------------------------------------

    /** Resets the ability cooldowns of one relic (relicId != null) or of all relics of a player. */
    public void resetCooldown(UUID uuid, String relicId) {
        if (relicId == null) {
            cooldowns.remove(uuid);
            return;
        }
        Map<String, Long> playerCooldowns = cooldowns.get(uuid);
        if (playerCooldowns != null) {
            String prefix = relicId + ":";
            playerCooldowns.keySet().removeIf(key -> key.startsWith(prefix));
        }
    }

    public void useAbility(Player player, ItemRef ref) {
        Relic relic = relics.get(ref.relicId());
        Relic.ItemSpec spec = relic == null ? null : relic.item(ref.itemId());
        if (spec == null || spec.ability() == null || !owns(player, ref.relicId())) {
            return;
        }

        String key = ref.key();
        long now = System.currentTimeMillis();
        Map<String, Long> playerCooldowns = cooldowns.computeIfAbsent(player.getUniqueId(), k -> new ConcurrentHashMap<>());
        long readyAt = playerCooldowns.getOrDefault(key, 0L);
        if (now < readyAt) {
            long seconds = (readyAt - now + 999L) / 1000L;
            player.sendActionBar(plugin.msg("cooldown", "seconds", String.valueOf(seconds)));
            return;
        }

        if (!AbilityExecutor.execute(spec.ability(), plugin, player, relic, spec)) {
            player.sendActionBar(plugin.msg("no-target"));
            return;
        }
        playerCooldowns.put(key, now + spec.cooldownSeconds() * 1000L);
        // One tick later, so that the cancelled right-click does not overwrite the display
        Bukkit.getScheduler().runTask(plugin, () -> showCooldowns(player));
        player.sendActionBar(plugin.msg("ability-used", "relic", relic.displayName()));
    }
}
