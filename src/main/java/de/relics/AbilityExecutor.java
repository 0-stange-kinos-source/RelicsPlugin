package de.relics;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.LinkedHashSet;
import java.util.Set;

/** The code behind every {@link Ability}. Main thread only. */
public final class AbilityExecutor {

    private AbilityExecutor() {
    }

    /** @return true if the ability was used (the cooldown only starts then). */
    public static boolean execute(Ability ability, Player player, Relic.ItemSpec spec) {
        return switch (ability) {
            case INFINITE_PEARL -> infinitePearl(player);
            case SONIC_BOOM -> sonicBoom(player, spec.damage(), spec.range());
        };
    }

    /** Throws an ender pearl without consuming anything. */
    private static boolean infinitePearl(Player player) {
        Vector velocity = player.getEyeLocation().getDirection().multiply(1.5);
        player.launchProjectile(EnderPearl.class, velocity);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ENDER_PEARL_THROW, 0.5f, 0.4f);
        return true;
    }

    /** Warden sonic boom: a beam that is stopped by solid blocks, damages and pushes back living entities. */
    private static boolean sonicBoom(Player player, double damage, double range) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection().normalize();

        Set<LivingEntity> targets = new LinkedHashSet<>();
        for (double distance = 1.0; distance <= range; distance += 1.0) {
            Location point = eye.clone().add(direction.clone().multiply(distance));
            if (!point.getBlock().isPassable()) {
                break;
            }
            world.spawnParticle(Particle.SONIC_BOOM, point, 1, 0, 0, 0, 0);
            for (Entity entity : world.getNearbyEntities(point, 1.0, 1.0, 1.0)) {
                if (entity instanceof LivingEntity && !entity.equals(player) && !(entity instanceof ArmorStand)) {
                    LivingEntity living = (LivingEntity) entity;
                    if (!isProtected(living)) {
                        targets.add(living);
                    }
                }
            }
        }

        world.playSound(eye, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.5f, 1.0f);
        for (LivingEntity target : targets) {
            target.damage(damage, player);
            target.setVelocity(direction.clone().multiply(1.3).setY(0.4));
        }
        return true;
    }

    private static boolean isProtected(LivingEntity entity) {
        if (entity instanceof Player) {
            GameMode mode = ((Player) entity).getGameMode();
            return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR;
        }
        return false;
    }
}
