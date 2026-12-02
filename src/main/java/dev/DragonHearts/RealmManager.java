package dev.dragonhearts;

import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** The Dragon Realm: a small void world with an obsidian platform and the Dragon Wisp. */
public final class RealmManager implements Listener {

    private static final int PLATFORM_Y = 64;

    private final DragonHeartsPlugin plugin;
    private final Map<UUID, Location> returnPoints = new HashMap<>();
    private final Map<UUID, Integer> dialogueIndex = new HashMap<>();

    private World world;
    private Location spawn;
    private Location wispCenter;
    private double wispSize = 4.0;
    private Interaction hitbox;
    private BukkitTask task;
    private int frame;
    private int interval = 4;

    public RealmManager(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isReady() {
        return world != null;
    }

    public boolean isInRealm(Player p) {
        return world != null && p.getWorld().equals(world);
    }

    /** A locked realm can't be entered with the fragment (admins can still use /dragonhearts realm). */
    public boolean isLocked() {
        return plugin.getConfig().getBoolean("realm.locked", false);
    }

    /** Locks/unlocks the realm. Locking sends everyone currently inside back out. */
    public void setLocked(boolean locked) {
        plugin.getConfig().set("realm.locked", locked);
        plugin.saveConfig();
        if (locked && world != null) {
            for (Player p : new ArrayList<>(world.getPlayers())) {
                leave(p);
            }
        }
    }

    // ------------------------------------------------------------------
    // Setup / teardown
    // ------------------------------------------------------------------

    public void load() {
        FileConfiguration c = plugin.getConfig();
        String name = c.getString("realm.world-name", "dragon_realm");

        world = Bukkit.getWorld(name);
        if (world == null) {
            WorldCreator creator = new WorldCreator(name);
            creator.generator(new VoidGenerator());
            creator.environment(World.Environment.NORMAL);
            creator.generateStructures(false);
            world = creator.createWorld();
        }
        if (world == null) {
            plugin.getLogger().warning("Could not create the Dragon Realm world '" + name + "'.");
            return;
        }

        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setTime(18000);
        world.setStorm(false);

        spawn = new Location(world, 0.5, PLATFORM_Y + 1, 6.5, 180f, 0f);
        world.setSpawnLocation(0, PLATFORM_Y + 1, 6);

        // Keep the area around the platform loaded so the Wisp never disappears.
        for (int cx = -2; cx <= 1; cx++) {
            for (int cz = -2; cz <= 1; cz++) {
                world.addPluginChunkTicket(cx, cz, plugin);
            }
        }

        buildPlatform();
        spawnWisp();

        if (task != null) {
            task.cancel();
        }
        interval = Math.max(1, c.getInt("wisp.particle-interval-ticks", 4));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickRealm, 20L, interval);
    }

    public void reload() {
        if (world != null) {
            spawnWisp();
            if (task != null) {
                task.cancel();
            }
            interval = Math.max(1, plugin.getConfig().getInt("wisp.particle-interval-ticks", 4));
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickRealm, 20L, interval);
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        despawnWisp();
        if (world != null) {
            world.removePluginChunkTickets(plugin);
        }
    }

    private void buildPlatform() {
        int r = Math.min(24, plugin.getConfig().getInt("realm.platform-radius", 10));
        if (world.getBlockAt(0, PLATFORM_Y, 0).getType() != Material.AIR) {
            return; // already built
        }

        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                int d = x * x + z * z;
                if (d > r * r) {
                    continue;
                }
                Material m;
                if (d > (r - 1) * (r - 1)) {
                    m = Material.CRYING_OBSIDIAN;
                } else if (((x + z) & 1) == 0) {
                    m = Material.OBSIDIAN;
                } else {
                    m = Material.POLISHED_BLACKSTONE;
                }
                world.getBlockAt(x, PLATFORM_Y, z).setType(m, false);
            }
        }

        // Four lit pillars so the realm is not pitch black.
        if (r >= 8) {
            int[][] offsets = {{6, 6}, {-6, 6}, {6, -6}, {-6, -6}};
            for (int[] o : offsets) {
                for (int y = 1; y <= 3; y++) {
                    world.getBlockAt(o[0], PLATFORM_Y + y, o[1]).setType(Material.CRYING_OBSIDIAN, false);
                }
                world.getBlockAt(o[0], PLATFORM_Y + 4, o[1]).setType(Material.SOUL_LANTERN, false);
            }
        }
    }

    // ------------------------------------------------------------------
    // The Dragon Wisp
    // ------------------------------------------------------------------

    private void spawnWisp() {
        despawnWisp();

        final double size = plugin.getConfig().getDouble("wisp.size", 4.0);
        wispSize = size;
        wispCenter = new Location(world, 0.5, PLATFORM_Y + 1 + size / 2.0 + 1.0, -2.5);

        Location feet = wispCenter.clone().subtract(0, size / 2.0, 0);
        hitbox = world.spawn(feet, Interaction.class, i -> {
            i.setInteractionWidth((float) size);
            i.setInteractionHeight((float) size);
            i.setPersistent(false);
        });
    }

    private void despawnWisp() {
        if (hitbox != null) {
            hitbox.remove();
            hitbox = null;
        }
    }

    private void tickRealm() {
        frame++;
        if (world == null) {
            return;
        }

        // Every ~10 seconds make sure the Wisp still exists.
        if (frame % Math.max(1, 200 / interval) == 0 && (hitbox == null || !hitbox.isValid())) {
            spawnWisp();
        }

        List<Player> players = world.getPlayers();
        if (players.isEmpty()) {
            return;
        }

        double viewDistance = plugin.getConfig().getDouble("wisp.view-distance", 32.0);
        double maxSq = viewDistance * viewDistance;
        for (Player p : players) {
            if (p.getLocation().distanceSquared(wispCenter) <= maxSq) {
                plugin.renderer().render(p, wispCenter, wispSize / 2.0, frame, interval);
            }
        }

        // Rescue anyone who falls off the platform (about once a second).
        if (frame % Math.max(1, 20 / interval) == 0) {
            for (Player p : players) {
                if (p.getLocation().getY() < PLATFORM_Y - 25) {
                    p.teleport(spawn);
                }
            }
        }
    }

    @EventHandler
    public void onWispInteract(PlayerInteractEntityEvent e) {
        if (hitbox == null || !e.getRightClicked().getUniqueId().equals(hitbox.getUniqueId())) {
            return;
        }
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();

        if (plugin.items().identify(held) == ItemManager.Type.FRAGMENT) {
            onFragmentOffered(p, held);
            return;
        }

        List<String> lines = plugin.getConfig().getStringList("wisp.dialogue");
        if (lines.isEmpty()) {
            return;
        }
        int idx = dialogueIndex.merge(p.getUniqueId(), 1, Integer::sum) - 1;
        plugin.speech().show(p, lines.get(idx % lines.size()));
    }

    /**
     * TODO: this is where "what you can do with the fragment" goes.
     * Right now the Wisp only says a placeholder line.
     */
    private void onFragmentOffered(Player p, ItemStack fragment) {
        plugin.speech().show(p, plugin.getConfig().getString("wisp.fragment-line",
                "...A piece of a soul. What do you want with it?"));
    }

    // ------------------------------------------------------------------
    // Teleporting
    // ------------------------------------------------------------------

    public void enter(Player p) {
        returnPoints.put(p.getUniqueId(), p.getLocation().clone());
        p.teleport(spawn);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.5f);
        p.sendMessage(plugin.msg("realm-enter"));
    }

    public void leave(Player p) {
        Location back = returnPoints.remove(p.getUniqueId());
        if (back == null || back.getWorld() == null) {
            Location bed = p.getRespawnLocation();
            back = bed != null ? bed : Bukkit.getWorlds().get(0).getSpawnLocation();
        }
        p.teleport(back);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.8f);
        p.sendMessage(plugin.msg("realm-leave"));
    }

    // ------------------------------------------------------------------
    // Protection
    // ------------------------------------------------------------------

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (world != null && e.getBlock().getWorld().equals(world)
                && !e.getPlayer().hasPermission("dragonhearts.admin")) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (world != null && e.getBlock().getWorld().equals(world)
                && !e.getPlayer().hasPermission("dragonhearts.admin")) {
            e.setCancelled(true);
        }
    }

    /** Generates nothing: an empty void world. */
    public static final class VoidGenerator extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, PLATFORM_Y + 1, 6.5);
        }
    }
}
