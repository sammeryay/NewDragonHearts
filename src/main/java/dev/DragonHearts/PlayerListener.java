package dev.dragonhearts;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;

/** Death handling for Heart holders, health restoring, and (optionally) sending the resource pack. */
public final class PlayerListener implements Listener {

    private final DragonHeartsPlugin plugin;

    public PlayerListener(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getPlayer();
        Player killer = victim.getKiller();
        PlayerState state = plugin.state();
        FileConfiguration c = plugin.getConfig();

        boolean playerKill = killer != null && killer != victim;
        boolean victimHasHeart = state.hasDragonHeart(victim);
        boolean killerHasHeart = playerKill && state.hasDragonHeart(killer);

        if (victimHasHeart) {
            // The holder drops a fragment, loses permanent max health, and KEEPS the Heart.
            boolean needsKiller = c.getBoolean("dragon-heart.fragment-requires-player-killer", false);
            if (!needsKiller || playerKill) {
                dropItem(victim, plugin.items().create(ItemManager.Type.FRAGMENT));
            }

            double penalty = c.getDouble("dragon-heart.death-penalty-hearts", 1.0) * 2.0;
            double floor = c.getDouble("dragon-heart.min-hearts", 1.0) * 2.0;
            double stored = state.getStoredMax(victim);
            double newMax = Math.min(stored, Math.max(floor, stored - penalty));
            state.setStoredMax(victim, newMax);
        }

        // A holder killing anyone drops the Heart of the innocent.
        if (killerHasHeart) {
            dropItem(victim, plugin.items().create(ItemManager.Type.INNOCENT_HEART));
        }
    }

    /** Dropped directly so it works even with keepInventory on. */
    private void dropItem(Player victim, ItemStack item) {
        victim.getWorld().dropItemNaturally(victim.getLocation(), item);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (plugin.state().hasDragonHeart(p)) {
                // Re-apply the permanent max health (including what the death just took).
                plugin.state().applyStored(p);
                p.setHealth(Math.min(plugin.state().getEffectiveMaxHealth(p), plugin.state().getStoredMax(p)));
                p.sendMessage(plugin.msg("dragon-death"));
            } else if (plugin.state().needsReset(p)) {
                plugin.state().resetHealth(p);
                plugin.state().setNeedsReset(p, false);
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();

        if (plugin.state().hasDragonHeart(p)) {
            // Re-apply right away and a few more times, so a plugin that resets
            // max health a moment after joining can't undo it.
            long[] delays = {1L, 20L, 60L, 200L};
            for (int i = 0; i < delays.length; i++) {
                final boolean first = i == 0;
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline() && !p.isDead()) {
                        plugin.state().restore(p, first);
                    }
                }, delays[i]);
            }
        } else if (plugin.state().needsReset(p) && !p.isDead()) {
            plugin.state().resetHealth(p);
            plugin.state().setNeedsReset(p, false);
        }

        FileConfiguration c = plugin.getConfig();
        String url = c.getString("resource-pack.url", "");
        if (url != null && !url.isEmpty()) {
            String sha1 = c.getString("resource-pack.sha1", "");
            boolean force = c.getBoolean("resource-pack.force", false);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) {
                    return;
                }
                if (sha1 != null && sha1.length() == 40) {
                    p.setResourcePack(url, sha1, force);
                } else {
                    p.setResourcePack(url);
                }
            }, 20L);
        }
    }
}
