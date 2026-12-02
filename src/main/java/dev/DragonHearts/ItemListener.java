package dev.dragonhearts;

import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Handles right-clicking the three custom items. */
public final class ItemListener implements Listener {

    private static final int HEARTBEATS = 12;

    private final DragonHeartsPlugin plugin;
    private final Set<UUID> consuming = new HashSet<>();
    private final Map<UUID, Long> fragmentCooldown = new HashMap<>();

    public ItemListener(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        Action action = e.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        EquipmentSlot hand = e.getHand();
        if (hand == null) {
            return;
        }
        ItemManager.Type type = plugin.items().identify(e.getItem());
        if (type == null) {
            return;
        }

        e.setCancelled(true);
        Player p = e.getPlayer();

        switch (type) {
            case DRAGON_HEART -> useDragonHeart(p, hand);
            case FRAGMENT -> useFragment(p);
            case INNOCENT_HEART -> useInnocentHeart(p);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        consuming.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        consuming.remove(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------
    // The Heart of The Dragon
    // ------------------------------------------------------------------

    private void useDragonHeart(Player p, EquipmentSlot hand) {
        PlayerState state = plugin.state();
        if (state.hasDragonHeart(p)) {
            p.sendMessage(plugin.msg("dragon-heart-already"));
            return;
        }

        consumeOne(p, hand); // right clicking makes it disappear

        // The config is in hearts; 1 heart = 2 health points.
        double max = plugin.getConfig().getDouble("dragon-heart.hearts", 15.0) * 2.0;
        state.setDragonHeart(p, true);
        state.setStoredMax(p, max);
        state.setBaseMaxHealth(p, max);
        p.setHealth(Math.min(max, state.getEffectiveMaxHealth(p)));

        p.sendMessage(plugin.msg("dragon-heart-use"));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 0.8f);
        p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 60, 0.4, 0.6, 0.4, 0.1);
    }

    // ------------------------------------------------------------------
    // A fragment of something tainted..
    // ------------------------------------------------------------------

    private void useFragment(Player p) {
        long now = System.currentTimeMillis();
        long cooldown = plugin.getConfig().getLong("fragment.cooldown-seconds", 3) * 1000L;
        Long last = fragmentCooldown.get(p.getUniqueId());
        if (last != null && now - last < cooldown) {
            return;
        }
        fragmentCooldown.put(p.getUniqueId(), now);

        RealmManager realm = plugin.realm();
        if (!realm.isReady()) {
            p.sendMessage(plugin.msg("realm-unavailable"));
            return;
        }
        // Using it inside the realm sends you back where you came from.
        if (realm.isInRealm(p)) {
            realm.leave(p);
        } else if (realm.isLocked()) {
            p.sendMessage(plugin.msg("realm-locked"));
        } else {
            realm.enter(p);
        }
    }

    // ------------------------------------------------------------------
    // Heart of the innocent.
    // ------------------------------------------------------------------

    private void useInnocentHeart(Player p) {
        UUID id = p.getUniqueId();
        if (consuming.contains(id)) {
            return;
        }
        if (!plugin.state().hasDragonHeart(p)) {
            p.sendMessage(plugin.msg("innocent-needs-heart"));
            return;
        }

        FileConfiguration c = plugin.getConfig();
        double cap = c.getDouble("innocent-heart.max-hearts-cap", 20.0) * 2.0;
        if (plugin.state().getStoredMax(p) >= cap) {
            p.sendMessage(plugin.msg("innocent-capped"));
            return;
        }

        consuming.add(id);

        int start = c.getInt("innocent-heart.start-interval-ticks", 24);
        int step = c.getInt("innocent-heart.step-ticks", 2);
        int min = c.getInt("innocent-heart.min-interval-ticks", 4);

        long delay = 0;
        for (int i = 0; i < HEARTBEATS; i++) {
            final int beat = i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (stillConsuming(p)) {
                    p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1.5f, 1.0f + beat * 0.03f);
                }
            }, delay);
            delay += Math.max(min, start - step * i);
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> finishInnocentHeart(p), delay);
    }

    private void finishInnocentHeart(Player p) {
        UUID id = p.getUniqueId();
        if (!stillConsuming(p)) {
            consuming.remove(id);
            return;
        }
        consuming.remove(id);

        // Must still carry the Heart of The Dragon, and still hold the item.
        if (!plugin.state().hasDragonHeart(p)) {
            return;
        }
        if (!plugin.items().removeOne(p, ItemManager.Type.INNOCENT_HEART)) {
            return;
        }

        FileConfiguration c = plugin.getConfig();
        double cap = c.getDouble("innocent-heart.max-hearts-cap", 20.0) * 2.0;
        double add = c.getDouble("innocent-heart.add-hearts", 1.0) * 2.0;

        PlayerState state = plugin.state();
        double newMax = Math.min(cap, state.getStoredMax(p) + add);
        state.setStoredMax(p, newMax);
        state.setBaseMaxHealth(p, newMax);
        p.setHealth(Math.min(state.getEffectiveMaxHealth(p), p.getHealth() + add));

        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WARDEN_ROAR, 1.0f, 1.0f);
        p.sendMessage(plugin.msg("innocent-use"));
    }

    private boolean stillConsuming(Player p) {
        return consuming.contains(p.getUniqueId()) && p.isOnline() && !p.isDead();
    }

    // ------------------------------------------------------------------

    private void consumeOne(Player p, EquipmentSlot hand) {
        ItemStack current = p.getInventory().getItem(hand);
        if (current == null) {
            return;
        }
        if (current.getAmount() <= 1) {
            p.getInventory().setItem(hand, null);
        } else {
            ItemStack copy = current.clone();
            copy.setAmount(current.getAmount() - 1);
            p.getInventory().setItem(hand, copy);
        }
    }
}
