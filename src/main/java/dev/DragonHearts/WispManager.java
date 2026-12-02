package dev.dragonhearts;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A player who is the Dragon Wisp: invisible, drawn as the particle spiral, and whose
 * chat and /msg show up as typed text above other players' hotbars.
 */
public final class WispManager implements Listener {

    private static final List<String> MSG_COMMANDS = List.of("msg", "tell", "w", "whisper");
    private static final List<String> REPLY_COMMANDS = List.of("r", "reply");

    private final DragonHeartsPlugin plugin;
    private final NamespacedKey wispKey;
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private final Map<UUID, UUID> lastTarget = new HashMap<>();

    private BukkitTask renderTask;
    private int frame;

    public WispManager(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
        this.wispKey = new NamespacedKey(plugin, "is_wisp");
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    public void start() {
        if (renderTask != null) {
            renderTask.cancel();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            load(p);
        }
        int interval = interval();
        renderTask = Bukkit.getScheduler().runTaskTimer(plugin, this::renderAll, 20L, interval);
    }

    public void shutdown() {
        if (renderTask != null) {
            renderTask.cancel();
            renderTask = null;
        }
        for (UUID id : new ArrayList<>(active)) {
            Player w = Bukkit.getPlayer(id);
            if (w != null) {
                revealToAll(w);
                w.setCollidable(true);
            }
        }
        active.clear();
    }

    private int interval() {
        return Math.max(1, plugin.getConfig().getInt("wisp.particle-interval-ticks", 4));
    }

    // ------------------------------------------------------------------
    // Turning players into the Wisp
    // ------------------------------------------------------------------

    public boolean isWisp(Player p) {
        return active.contains(p.getUniqueId());
    }

    public List<String> names() {
        List<String> out = new ArrayList<>();
        for (UUID id : active) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p.getName());
            }
        }
        return out;
    }

    public void set(Player p) {
        p.getPersistentDataContainer().set(wispKey, PersistentDataType.BYTE, (byte) 1);
        active.add(p.getUniqueId());
        hideFromAll(p);
        p.setCollidable(false);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1.0f, 0.6f);
        plugin.speech().show(p, "You are now the Dragon Wisp.");
    }

    public void clear(Player p) {
        p.getPersistentDataContainer().remove(wispKey);
        active.remove(p.getUniqueId());
        lastTarget.remove(p.getUniqueId());
        revealToAll(p);
        p.setCollidable(true);
        plugin.speech().stop(p.getUniqueId());
        p.sendMessage(Component.text("You are a normal player again.", NamedTextColor.GRAY));
    }

    /** Re-applies hiding for a player who just joined (or after /dragonhearts reload). */
    private void load(Player p) {
        if (p.getPersistentDataContainer().has(wispKey, PersistentDataType.BYTE)) {
            active.add(p.getUniqueId());
            hideFromAll(p);
            p.setCollidable(false);
        }
        // Hide every active Wisp from this player.
        for (UUID id : active) {
            Player w = Bukkit.getPlayer(id);
            if (w != null && !w.equals(p)) {
                p.hideEntity(plugin, w);
            }
        }
    }

    private void hideFromAll(Player wisp) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(wisp)) {
                viewer.hideEntity(plugin, wisp);
            }
        }
    }

    private void revealToAll(Player wisp) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(wisp)) {
                viewer.showEntity(plugin, wisp);
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) {
                load(p);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        active.remove(id); // stays a Wisp (saved on the player); comes back on join
        lastTarget.remove(id);
        plugin.speech().stop(id);
    }

    // ------------------------------------------------------------------
    // Body
    // ------------------------------------------------------------------

    private void renderAll() {
        frame++;
        if (active.isEmpty()) {
            return;
        }
        int interval = interval();
        double radius = Math.max(0.3, plugin.getConfig().getDouble("wisp.player-size", 2.0) / 2.0);
        double viewDistance = plugin.getConfig().getDouble("wisp.view-distance", 32.0);
        double maxSq = viewDistance * viewDistance;

        for (UUID id : active) {
            Player w = Bukkit.getPlayer(id);
            if (w == null || !w.isOnline() || w.isDead()) {
                continue;
            }
            Location center = w.getLocation().add(0, radius + 0.2, 0);
            for (Player viewer : w.getWorld().getPlayers()) {
                if (viewer.equals(w)) {
                    continue; // you never see your own body
                }
                if (viewer.getLocation().distanceSquared(center) <= maxSq) {
                    plugin.renderer().render(viewer, center, radius, frame, interval);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Speaking
    // ------------------------------------------------------------------

    /** Normal chat: cancelled, then everyone sees the typed text above their hotbar. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Player speaker = e.getPlayer();
        if (!isWisp(speaker)) {
            return;
        }
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message());
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.speech().show(p, text);
            }
            plugin.getLogger().info("[Wisp] " + speaker.getName() + ": " + text);
        });
    }

    /** /msg, /tell, /w, /whisper (and /r): only the Wisp and the target see it. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!isWisp(p)) {
            return;
        }
        String raw = e.getMessage().trim();
        if (raw.length() < 2) {
            return;
        }
        String[] parts = raw.substring(1).split("\\s+", 3);
        String label = parts[0].toLowerCase(Locale.ROOT);
        if (label.startsWith("minecraft:")) {
            label = label.substring("minecraft:".length());
        }

        if (REPLY_COMMANDS.contains(label)) {
            e.setCancelled(true);
            String[] replyParts = raw.substring(1).split("\\s+", 2);
            UUID targetId = lastTarget.get(p.getUniqueId());
            Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
            if (replyParts.length < 2 || replyParts[1].isBlank()) {
                p.sendMessage(Component.text("Usage: /r <message>", NamedTextColor.RED));
            } else if (target == null) {
                p.sendMessage(Component.text("Nobody to reply to.", NamedTextColor.RED));
            } else {
                whisper(p, target, replyParts[1]);
            }
            return;
        }

        if (!MSG_COMMANDS.contains(label)) {
            return;
        }
        e.setCancelled(true);

        if (parts.length < 3 || parts[2].isBlank()) {
            p.sendMessage(Component.text("Usage: /msg <player> <message>", NamedTextColor.RED));
            return;
        }
        Player target = Bukkit.getPlayerExact(parts[1]);
        if (target == null) {
            p.sendMessage(Component.text("No player named '" + parts[1] + "' is online.", NamedTextColor.RED));
            return;
        }
        whisper(p, target, parts[2]);
    }

    private void whisper(Player wisp, Player target, String text) {
        plugin.speech().show(target, text);
        if (!target.equals(wisp)) {
            plugin.speech().show(wisp, text);
        }
        wisp.sendMessage(Component.text("You whisper to " + target.getName() + ": " + text, NamedTextColor.GRAY));
        lastTarget.put(wisp.getUniqueId(), target.getUniqueId());
        plugin.getLogger().info("[Wisp " + wisp.getName() + " -> " + target.getName() + "] " + text);
    }
}
