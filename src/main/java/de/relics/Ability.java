package de.relics;

import java.util.Locale;

/** Right-click abilities that a relic item can have. */
public enum Ability {
    /** Throws an ender pearl without using up the item. */
    INFINITE_PEARL,
    /** Warden-style sonic boom: a piercing beam that damages and pushes back everything in front of you. */
    SONIC_BOOM,
    /** Levitation for a limited time. */
    LEVITATION,
    /** A storm of lightning bolts where the player is looking, damaging everything in a radius. */
    LIGHTNING_STORM,
    /** Invisibility for a limited time. */
    CONCEALMENT,
    /** Rings of primed TNT falling where the player is looking (orbital strike cannon). */
    TNT_STRIKE,
    /** An exploding fireball that damages everything in a radius and can break blocks. */
    FIREBALL,
    /** Fireballs raining down where the player is looking. */
    FIRE_RAIN;

    public static Ability fromString(String input) {
        if (input == null) {
            return null;
        }
        try {
            return valueOf(input.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public String prettyName() {
        String lower = name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
