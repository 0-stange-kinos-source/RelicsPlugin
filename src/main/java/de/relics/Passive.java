package de.relics;

import java.util.Locale;

/** Passive behaviour of a relic that needs no special item. */
public enum Passive {
    /** Hits apply the Wither effect, like a wither skeleton. */
    WITHER_TOUCH;

    public static Passive fromString(String input) {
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
