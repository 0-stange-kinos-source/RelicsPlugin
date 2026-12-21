package de.relics;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.potion.PotionEffectType;

import java.util.List;

/**
 * A relic = permanent effects + optional soulbound item + optional passives.
 *
 * @param id          lowercase id from the config
 * @param displayName MiniMessage string
 * @param automatic   true = part of the random pool for new players
 * @param secret      true = hidden from /relic list, /relic info and tab completion, no messages to the target
 * @param item        may be null (relic without item)
 */
public record Relic(String id, String displayName, boolean automatic, boolean secret, List<EffectSpec> effects,
                    List<Passive> passives, ItemSpec item) {

    /** A permanent potion effect. amplifier is 0-based (0 = level I). */
    public record EffectSpec(PotionEffectType type, int amplifier) {
    }

    public record EnchantSpec(Enchantment enchantment, int level) {
    }

    /** The soulbound item. ability may be null (item without right-click ability). */
    public record ItemSpec(Material material, String name, List<String> lore, Ability ability, int cooldownSeconds,
                           double damage, double range, int durationSeconds, double radius, int bolts,
                           boolean unbreakable, List<EnchantSpec> enchantments) {
    }
}
