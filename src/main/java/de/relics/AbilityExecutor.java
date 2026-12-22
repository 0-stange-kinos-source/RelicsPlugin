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
import org.bukkit.entity.Fireball;
import org.bukkit.entity.LargeFireball;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** The code behind every {@link Ability}. Main thread only. */
public final class AbilityExecutor {

    /** The lightning storm is spread over this many ticks (40 ticks = 2 seconds). */
    private static final int STORM_TICKS = 40;
    /** Ticks between two rings of the TNT strike. */
    private static final long RING_DELAY_TICKS = 8L;

    /** Height above the target where the fire rain starts (lower under a ceiling). */
    private static final int RAIN_HEIGHT = 25;

    /** Rain fireball -> targets already damaged by its volley (each target is damaged once per use). */
    private static final Map<UUID, Set<UUID>> VOLLEYS = new HashMap<>();
    /** True while a relic explosion breaks blocks, so that it does no vanilla damage to living entities. */
    private static boolean blockExplosion;

    public static boolean isBlockExplosion() {
        return blockExplosion;
    }

    private AbilityExecutor() {
    }

    /** @return true if the ability was used (the cooldown only starts then). */
    public static boolean execute(Ability ability, RelicsPlugin plugin, Player player, Relic relic,
                                  Relic.ItemSpec spec) {
        return switch (ability) {
            case INFINITE_PEARL -> infinitePearl(player);
            case SONIC_BOOM -> sonicBoom(player, spec.damage(), spec.range());
            case LEVITATION -> timedEffect(player, "levitation", spec.durationSeconds(), true);
            case LIGHTNING_STORM -> lightningStorm(plugin, player, spec);
            case CONCEALMENT -> concealment(player, spec.durationSeconds());
            case TNT_STRIKE -> tntStrike(plugin, player, spec);
            case FIREBALL -> fireball(plugin, player, relic, spec);
            case FIRE_RAIN -> fireRain(plugin, player, relic, spec);
        };
    }

    // ------------------------------------------------------------------
    // Abilities
    // ------------------------------------------------------------------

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

    /** Gives the player a potion effect for a limited time (levitation). */
    private static boolean timedEffect(Player player, String effectKey, int seconds, boolean cloud) {
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(effectKey));
        if (type == null) {
            return false;
        }
        player.addPotionEffect(new PotionEffect(type, seconds * 20, 0, false, true, true));

        Location location = player.getLocation();
        World world = player.getWorld();
        if (cloud) {
            world.spawnParticle(Particle.CLOUD, location.clone().add(0, 0.5, 0), 40, 0.4, 0.2, 0.4, 0.05);
            world.playSound(location, Sound.ENTITY_PHANTOM_FLAP, 1.0f, 1.2f);
        }
        return true;
    }

    /** Divine Concealment: invisibility for a limited time (no particles). */
    private static boolean concealment(Player player, int seconds) {
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft("invisibility"));
        if (type == null) {
            return false;
        }
        player.addPotionEffect(new PotionEffect(type, seconds * 20, 0, false, false, true));

        Location location = player.getLocation();
        World world = player.getWorld();
        world.spawnParticle(Particle.END_ROD, location.clone().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.05);
        world.playSound(location, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.0f, 1.0f);
        return true;
    }

    /**
     * A storm of lightning bolts (visual only, no fire) at the targeted spot.
     * Once, shortly after the storm starts, everything alive within the radius takes the configured damage.
     */
    private static boolean lightningStorm(RelicsPlugin plugin, Player player, Relic.ItemSpec spec) {
        Location center = targetLocation(player, spec.range());
        if (center == null) {
            return false;
        }
        World world = center.getWorld();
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
        Bukkit.getScheduler().runTaskLater(plugin, () -> damageArea(world, center, radius, damage, player, 0, null), 10L);
        return true;
    }

    /** Orbital strike cannon: concentric rings of primed TNT that fall onto the targeted spot. */
    private static boolean tntStrike(RelicsPlugin plugin, Player player, Relic.ItemSpec spec) {
        Location center = targetLocation(player, spec.range());
        if (center == null) {
            return false;
        }
        World world = center.getWorld();
        int amount = spec.amount();
        double radius = spec.radius();

        // Spawn height: up to 20 blocks above the target, but below any ceiling
        int height = 0;
        while (height < 20 && center.clone().add(0, height + 1, 0).getBlock().isPassable()) {
            height++;
        }
        final int spawnHeight = Math.max(height, 3);

        // More TNT on the outer rings (in proportion to the circumference)
        int rings = Math.max(1, (int) Math.round(Math.sqrt(amount / 3.0)));
        double weightSum = rings * (rings + 1) / 2.0;
        int placed = 0;
        for (int k = 1; k <= rings; k++) {
            int count = (k == rings) ? amount - placed : Math.max(1, (int) Math.round(amount * k / weightSum));
            count = Math.max(0, Math.min(count, amount - placed));
            placed += count;
            if (count == 0) {
                continue;
            }
            final int ringCount = count;
            final double ringRadius = radius * k / rings;
            final double offset = (k % 2 == 0) ? Math.PI / ringCount : 0.0;
            long delay = (k - 1) * RING_DELAY_TICKS;
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> spawnRing(world, center, ringRadius, ringCount, offset, spawnHeight, player), delay);
        }
        return true;
    }

    private static void spawnRing(World world, Location center, double ringRadius, int count, double offset,
                                  int height, Player owner) {
        for (int i = 0; i < count; i++) {
            double angle = offset + i * (Math.PI * 2.0 / count);
            Location at = center.clone().add(Math.cos(angle) * ringRadius, height, Math.sin(angle) * ringRadius);
            world.spawn(at, TNTPrimed.class, tnt -> {
                tnt.setFuseTicks(50);
                tnt.setSource(owner);
            });
        }
        world.playSound(center, Sound.ENTITY_TNT_PRIMED, 2.0f, 0.8f);
    }

    /** A single fireball that explodes on impact or at the end of its range. */
    private static boolean fireball(RelicsPlugin plugin, Player player, Relic relic, Relic.ItemSpec spec) {
        LargeFireball fireball = player.launchProjectile(LargeFireball.class);
        fireball.setDirection(player.getEyeLocation().getDirection());
        prepare(plugin, fireball, relic, spec);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_GHAST_SHOOT, 1.0f, 1.0f);

        Location origin = fireball.getLocation().clone();
        double rangeSquared = spec.range() * spec.range();
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!fireball.isValid()) {
                task.cancel();
                return;
            }
            if (fireball.getLocation().distanceSquared(origin) >= rangeSquared) {
                task.cancel();
                detonateFireball(plugin, fireball);
            }
        }, 1L, 1L);
        return true;
    }

    /** Fireballs rain from the sky onto the targeted spot. */
    private static boolean fireRain(RelicsPlugin plugin, Player player, Relic relic, Relic.ItemSpec spec) {
        Location center = targetLocation(player, spec.range());
        if (center == null) {
            return false;
        }
        World world = center.getWorld();
        int height = 0;
        while (height < RAIN_HEIGHT && center.clone().add(0, height + 1, 0).getBlock().isPassable()) {
            height++;
        }
        final int spawnHeight = Math.max(height, 3);
        final Set<UUID> hit = new HashSet<>();

        for (int i = 0; i < spec.amount(); i++) {
            long delay = (long) (i * (double) STORM_TICKS / spec.amount());
            final boolean first = i == 0;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Location at = center.clone();
                if (!first) {
                    ThreadLocalRandom random = ThreadLocalRandom.current();
                    double angle = random.nextDouble() * Math.PI * 2.0;
                    double distance = spec.radius() * Math.sqrt(random.nextDouble());
                    at.add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
                }
                at.add(0, spawnHeight, 0);
                LargeFireball ball = world.spawn(at, LargeFireball.class, spawned -> {
                    spawned.setShooter(player);
                    spawned.setDirection(new Vector(0, -1, 0));
                    spawned.setVelocity(new Vector(0, -1.0, 0));
                    prepare(plugin, spawned, relic, spec);
                });
                UUID ballId = ball.getUniqueId();
                VOLLEYS.put(ballId, hit);
                world.playSound(at, Sound.ENTITY_GHAST_SHOOT, 1.0f, 0.8f);
                // Safety net: a fireball that never hits anything disappears after 10 seconds
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    VOLLEYS.remove(ballId);
                    if (ball.isValid()) {
                        ball.remove();
                    }
                }, 200L);
            }, delay);
        }
        return true;
    }

    private static void prepare(RelicsPlugin plugin, Fireball fireball, Relic relic, Relic.ItemSpec spec) {
        fireball.setYield(0.0f);
        fireball.setIsIncendiary(false);
        fireball.getPersistentDataContainer().set(plugin.fireballKey(), PersistentDataType.STRING,
                relic.id() + ":" + spec.id());
    }

    /** Explodes a relic fireball: effects, block damage, optional fire and damage in the radius. */
    public static void detonateFireball(RelicsPlugin plugin, Fireball fireball) {
        String reference = fireball.getPersistentDataContainer().get(plugin.fireballKey(), PersistentDataType.STRING);
        if (reference == null || !fireball.isValid()) {
            return;
        }
        Location at = fireball.getLocation();
        ProjectileSource shooter = fireball.getShooter();
        Set<UUID> hit = VOLLEYS.remove(fireball.getUniqueId());
        fireball.remove();

        int colon = reference.indexOf(':');
        Relic relic = colon > 0 ? plugin.getManager().get(reference.substring(0, colon)) : null;
        Relic.ItemSpec spec = relic == null ? null : relic.item(reference.substring(colon + 1));
        if (spec == null) {
            return;
        }

        World world = at.getWorld();
        double radius = spec.damageRadius();
        world.spawnParticle(Particle.FLAME, at, 120, radius / 3.0, radius / 3.0, radius / 3.0, 0.08);
        world.spawnParticle(Particle.LARGE_SMOKE, at, 40, radius / 3.0, radius / 3.0, radius / 3.0, 0.02);
        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 1.0f);

        Entity damager = shooter instanceof Entity ? (Entity) shooter : null;
        damageArea(world, at, radius, spec.damage(), damager, 80, hit);

        if (spec.explosionRadius() > 0) {
            blockExplosion = true;
            try {
                world.createExplosion(at, (float) spec.explosionRadius(), spec.fire(), true);
            } finally {
                blockExplosion = false;
            }
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** The spot the player is looking at (block or entity), or null if nothing is in range. */
    private static Location targetLocation(Player player, double range) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        RayTraceResult hit = world.rayTrace(eye, eye.getDirection(), range, FluidCollisionMode.NEVER, true, 0.5,
                entity -> entity instanceof LivingEntity && !entity.equals(player) && !(entity instanceof ArmorStand));
        if (hit == null || hit.getHitPosition() == null) {
            return null;
        }
        Vector position = hit.getHitPosition();
        return new Location(world, position.getX(), position.getY(), position.getZ());
    }

    /**
     * Damages every living entity within the radius (never the damager, never creative/spectator players).
     *
     * @param igniteTicks fire ticks to set on the targets (0 = none)
     */
    private static void damageArea(World world, Location center, double radius, double damage, Entity damager,
                                   int igniteTicks, Set<UUID> alreadyHit) {
        for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity) || entity.equals(damager) || entity instanceof ArmorStand) {
                continue;
            }
            LivingEntity target = (LivingEntity) entity;
            if (isProtected(target) || target.getLocation().distance(center) > radius) {
                continue;
            }
            if (alreadyHit != null && !alreadyHit.add(target.getUniqueId())) {
                continue;
            }
            if (damager != null) {
                target.damage(damage, damager);
            } else {
                target.damage(damage);
            }
            if (igniteTicks > 0) {
                target.setFireTicks(igniteTicks);
            }
        }
    }

    private static boolean isProtected(LivingEntity entity) {
        if (entity instanceof Player) {
            GameMode mode = ((Player) entity).getGameMode();
            return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR;
        }
        return false;
    }
}
