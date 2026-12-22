package de.relics;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Iterator;

/** Join / respawn handling, right-click abilities and the "soulbound" rules for relic items. */
public final class RelicListener implements Listener {

    private final RelicsPlugin plugin;
    private final RelicManager manager;

    public RelicListener(RelicsPlugin plugin, RelicManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    // ------------------------------------------------------------------
    // Join, respawn, death
    // ------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        manager.handleJoin(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        // Potion effects are cleared on death: re-apply them shortly after the respawn
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                manager.applyEffects(player);
                manager.ensureItems(player, true);
                manager.showCooldowns(player);
            }
        }, 3L);
    }

    /** Relic items are never dropped on death, the player keeps them. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory()) {
            return;
        }
        Iterator<ItemStack> drops = event.getDrops().iterator();
        while (drops.hasNext()) {
            ItemStack stack = drops.next();
            if (manager.isRelicItem(stack)) {
                drops.remove();
                event.getItemsToKeep().add(stack);
            }
        }
    }

    // ------------------------------------------------------------------
    // Abilities
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();

        // Let chests, doors, buttons ... work normally (unless the player is sneaking)
        if (action == Action.RIGHT_CLICK_BLOCK && !player.isSneaking()
                && event.getClickedBlock() != null && event.getClickedBlock().getType().isInteractable()) {
            return;
        }

        ItemStack item = event.getItem();
        EquipmentSlot hand = event.getHand();
        if (item == null || hand == null) {
            return;
        }

        // Relic item with a right-click ability (main hand only)
        RelicManager.ItemRef ref = manager.refOf(item);
        if (ref == null || hand != EquipmentSlot.HAND) {
            return;
        }
        Relic relic = manager.get(ref.relicId());
        Relic.ItemSpec spec = relic == null ? null : relic.item(ref.itemId());
        if (spec != null && spec.ability() != null) {
            event.setCancelled(true);
            manager.useAbility(player, ref);
        }
    }

    /** Relic fireballs explode with their own rules. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Fireball)) {
            return;
        }
        Fireball fireball = (Fireball) event.getEntity();
        if (fireball.getPersistentDataContainer().has(plugin.fireballKey(), PersistentDataType.STRING)) {
            // Rain fireballs fly through each other
            if (event.getHitEntity() != null && event.getHitEntity().getPersistentDataContainer()
                    .has(plugin.fireballKey(), PersistentDataType.STRING)) {
                event.setCancelled(true);
                return;
            }
            AbilityExecutor.detonateFireball(plugin, fireball);
        }
    }

    /** The direct hit of a relic fireball does no vanilla damage, the explosion does all the damage. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFireballDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Fireball && event.getDamager().getPersistentDataContainer()
                .has(plugin.fireballKey(), PersistentDataType.STRING)) {
            event.setCancelled(true);
        }
    }

    /** The block explosion of a relic fireball must not add damage on top of the configured damage. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplosionDamage(EntityDamageEvent event) {
        if (AbilityExecutor.isBlockExplosion() && event.getEntity() instanceof LivingEntity) {
            event.setCancelled(true);
        }
    }

    /** Passive NO_FALL_DAMAGE: fall damage is cancelled completely (no slow falling effect needed). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player)) {
            return;
        }
        if (manager.hasPassive((Player) event.getEntity(), Passive.NO_FALL_DAMAGE)) {
            event.setCancelled(true);
        }
    }

    /** Passive WITHER_TOUCH: hits apply the Wither effect for 10 seconds, like a wither skeleton. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player) || !(event.getEntity() instanceof LivingEntity)) {
            return;
        }
        Player attacker = (Player) event.getDamager();
        if (!manager.hasPassive(attacker, Passive.WITHER_TOUCH)) {
            return;
        }
        PotionEffectType wither = Registry.EFFECT.get(NamespacedKey.minecraft("wither"));
        if (wither != null) {
            ((LivingEntity) event.getEntity()).addPotionEffect(new PotionEffect(wither, 200, 0));
        }
    }

    // ------------------------------------------------------------------
    // Soulbound rules
    // ------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (manager.isRelicItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getWhoClicked();

        Inventory top = event.getView().getTopInventory();
        Inventory clicked = event.getClickedInventory();
        boolean clickedTop = clicked != null && clicked.equals(top);
        boolean topIsCrafting = top.getType() == InventoryType.CRAFTING;

        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        boolean currentRelic = manager.isRelicItem(current);
        boolean cursorRelic = manager.isRelicItem(cursor);
        InventoryAction action = event.getAction();

        // Dropping a relic item out of the inventory
        if (currentRelic && (action == InventoryAction.DROP_ALL_SLOT || action == InventoryAction.DROP_ONE_SLOT)) {
            event.setCancelled(true);
            return;
        }
        if (cursorRelic && (action == InventoryAction.DROP_ALL_CURSOR || action == InventoryAction.DROP_ONE_CURSOR)) {
            event.setCancelled(true);
            return;
        }

        // Putting a relic item into another inventory (chest, ender chest, hopper, crafting grid, ...)
        if (clickedTop && cursorRelic) {
            event.setCancelled(true);
            return;
        }

        // Shift-clicking a relic item into another inventory
        if (event.isShiftClick() && currentRelic && !clickedTop && !topIsCrafting) {
            event.setCancelled(true);
            return;
        }

        // Hotbar key / offhand key swap with a slot of another inventory
        if (clickedTop) {
            if (event.getClick() == ClickType.NUMBER_KEY) {
                int button = event.getHotbarButton();
                if (button >= 0 && manager.isRelicItem(player.getInventory().getItem(button))) {
                    event.setCancelled(true);
                    return;
                }
            }
            if (event.getClick() == ClickType.SWAP_OFFHAND
                    && manager.isRelicItem(player.getInventory().getItemInOffHand())) {
                event.setCancelled(true);
                return;
            }
        }

        // Bundles could be used to smuggle the item out
        if ((currentRelic && isBundle(cursor)) || (cursorRelic && isBundle(current))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!manager.isRelicItem(event.getOldCursor())) {
            return;
        }
        int topSize = event.getView().getTopInventory().getSize();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < topSize) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemFrame(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof ItemFrame)) {
            return;
        }
        ItemStack inHand = event.getPlayer().getInventory().getItem(event.getHand());
        if (manager.isRelicItem(inHand)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (manager.isRelicItem(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    private boolean isBundle(ItemStack stack) {
        return stack != null && stack.getType().name().endsWith("BUNDLE");
    }
}
