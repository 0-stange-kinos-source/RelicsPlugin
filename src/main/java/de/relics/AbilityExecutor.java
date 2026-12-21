package de.relics;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** The code behind every {@link Ability}. Main thread only. */
public final class AbilityExecutor {

    /** The lightning storm of Heavenly Judgement is spread over this many ticks (40 ticks = 2 seconds). */
    private static final int STORM_TICKS = 40;

    private AbilityExecutor() {
    }

    /** @return true if the ability was used (the cooldown only starts then). */
    public static boolean execute(Ability ability, RelicsPlugin plugin, Player player, Relic.ItemSpec spec) {
        return switch (ability) {
            case INFINITE_PEARL -> infinitePearl(player);
            case SONIC_BOOM -> sonicBoom(player, spec.damage(), spec.range());
            case LEVITATION -> levitation(player, spec.durationSeconds());
            case HEAVENLY_JUDGEMENT -> heavenlyJudgement(plugin, player, spec);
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

    /** Levitation for a limited time (the duration can be changed in game). */
    private static boolean levitation(Player player, int seconds) {
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft("levitation"));
        if (type == null) {
            return false;
        }
        player.addPotionEffect(new PotionEffect(type, seconds * 20, 0, false, true, true));

        Location location = player.getLocation();
        World world = player.getWorld();
        world.spawnParticle(Particle.CLOUD, location.clone().add(0, 0.5, 0), 40, 0.4, 0.2, 0.4, 0.05);
        world.playSound(location, Sound.ENTITY_PHANTOM_FLAP, 1.0f, 1.2f);
        return true;
    }

    /**
     * Heavenly Judgement: a storm of lightning bolts (visual only, no fire) at the targeted spot.
     * Once, shortly after the storm starts, everything alive within the radius takes the configured damage.
     */
    private static boolean heavenlyJudgement(RelicsPlugin plugin, Player player, Relic.ItemSpec spec) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        RayTraceResult hit = world.rayTrace(eye, eye.getDirection(), spec.range(), FluidCollisionMode.NEVER, true, 0.5,
                entity -> entity instanceof LivingEntity && !entity.equals(player) && !(entity instanceof ArmorStand));
        if (hit == null || hit.getHitPosition() == null) {
            return false;
        }
        Vector position = hit.getHitPosition();
        Location center = new Location(world, position.getX(), position.getY(), position.getZ());

        double radius = spec.radius();
        int bolts = spec.bolts();
        double damage = spec.damage();

        // The lightning storm, spread over STORM_TICKS ticks
        for (int i = 0; i < bolts; i++) {
            long delay = (long) (i * (double) STORM_TICKS / bolts);
            final boolean first = i == 0;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Location strike = center.clone();
                if (!first) {
                    ThreadLocalRandom random = ThreadLocalRandom.current();
                    double angle = random.nextDouble() * Math.PI * 2.0;
                    double distance = radius * Math.sqrt(random.nextDouble());
                    strike.add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
                }
                world.strikeLightningEffect(strike);
            }, delay);
        }

        // The damage, applied once to everything inside the radius
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
                if (!(entity instanceof LivingEntity) || entity.equals(player) || entity instanceof ArmorStand) {
                    continue;
                }
                LivingEntity target = (LivingEntity) entity;
                if (isProtected(target) || target.getLocation().distance(center) > radius) {
                    continue;
                }
                target.damage(damage, player);
            }
        }, 10L);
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
