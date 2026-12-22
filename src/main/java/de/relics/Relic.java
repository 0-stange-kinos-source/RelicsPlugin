package de.relics;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.potion.PotionEffectType;

import java.util.List;

/**
 * A relic = permanent effects + optional soulbound items + optional passives.
 *
 * @param id          lowercase id from the config
 * @param displayName MiniMessage string
 * @param automatic   true = part of the random pool for new players
 * @param secret      true = hidden from /relic list, /relic info and tab completion, no messages to the target
 * @param items       the soulbound items of this relic (may be empty)
 */
public record Relic(String id, String displayName, boolean automatic, boolean secret, List<EffectSpec> effects,
                    List<Passive> passives, List<ItemSpec> items) {

    /** @return the item with the given id, or null. */
    public ItemSpec item(String itemId) {
        if (itemId == null) {
            return null;
        }
        for (ItemSpec spec : items) {
            if (spec.id().equalsIgnoreCase(itemId)) {
                return spec;
            }
        }
        return null;
    }

    /** A permanent potion effect. amplifier is 0-based (0 = level I). */
    public record EffectSpec(PotionEffectType type, int amplifier) {
    }

    public record EnchantSpec(Enchantment enchantment, int level) {
    }

    /**
     * A soulbound item. ability may be null (item without right-click ability).
     * Not every setting is used by every ability (see config.yml).
     *
     * @param id     "main" for a single item, otherwise the key under "items:" in the config
     * @param potion optional potion look for potion items (currently: invisibility)
     */
    public record ItemSpec(String id, Material material, String name, List<String> lore, Ability ability,
                           int cooldownSeconds, double damage, double range, int durationSeconds, double radius,
                           int bolts, int amount, String potion, boolean unbreakable,
                           List<EnchantSpec> enchantments,
                           double damageRadius, double explosionRadius, boolean fire) {
    }
}
