package dev.dragonhearts;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;

/**
 * Who holds the Heart of The Dragon and their permanent max health.
 * <p>
 * Saved in two places: on the player (PDC) and in plugins/DragonHearts/holders.yml.
 * Either copy is enough to bring a holder back after a relog.
 * Max health is stored in health points (1 heart = 2 points).
 */
public final class PlayerState {

    private final DragonHeartsPlugin plugin;
    private final NamespacedKey heartKey;
    private final NamespacedKey resetKey;
    private final NamespacedKey maxKey;
    private final File file;
    private final YamlConfiguration data;

    public PlayerState(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
        this.heartKey = new NamespacedKey(plugin, "has_dragon_heart");
        this.resetKey = new NamespacedKey(plugin, "needs_health_reset");
        this.maxKey = new NamespacedKey(plugin, "dragon_max_health");
        plugin.getDataFolder().mkdirs();
        this.file = new File(plugin.getDataFolder(), "holders.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    private String path(Player p) {
        return "holders." + p.getUniqueId();
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save holders.yml: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Holder status
    // ------------------------------------------------------------------

    public boolean hasDragonHeart(Player p) {
        return data.contains(path(p)) || p.getPersistentDataContainer().has(heartKey, PersistentDataType.BYTE);
    }

    public void setDragonHeart(Player p, boolean value) {
        if (value) {
            p.getPersistentDataContainer().set(heartKey, PersistentDataType.BYTE, (byte) 1);
            if (!data.contains(path(p))) {
                data.set(path(p), getBaseMaxHealth(p));
                save();
            }
        } else {
            p.getPersistentDataContainer().remove(heartKey);
            p.getPersistentDataContainer().remove(maxKey);
            if (data.contains(path(p))) {
                data.set(path(p), null);
                save();
            }
        }
    }

    /** The holder's permanent max health in health points (survives death and relogs). */
    public double getStoredMax(Player p) {
        if (data.contains(path(p))) {
            return data.getDouble(path(p));
        }
        Double v = p.getPersistentDataContainer().get(maxKey, PersistentDataType.DOUBLE);
        return v != null ? v : getBaseMaxHealth(p);
    }

    public void setStoredMax(Player p, double value) {
        data.set(path(p), value);
        save();
        p.getPersistentDataContainer().set(maxKey, PersistentDataType.DOUBLE, value);
    }

    /** Applies the stored permanent max health to the player's attribute. */
    public void applyStored(Player p) {
        setBaseMaxHealth(p, getStoredMax(p));
    }

    /** Brings a holder's state back after joining: re-syncs both copies and re-applies max health. */
    public void restore(Player p, boolean log) {
        if (!hasDragonHeart(p)) {
            return;
        }
        double stored = getStoredMax(p);
        p.getPersistentDataContainer().set(heartKey, PersistentDataType.BYTE, (byte) 1);
        p.getPersistentDataContainer().set(maxKey, PersistentDataType.DOUBLE, stored);
        if (!data.contains(path(p))) {
            data.set(path(p), stored);
            save();
        }
        setBaseMaxHealth(p, stored);
        if (log) {
            plugin.getLogger().info("Restored Heart of The Dragon for " + p.getName()
                    + ": " + hearts(stored) + " hearts.");
        }
    }

    // Legacy flag from the first version (pending reset after losing the Heart).
    public boolean needsReset(Player p) {
        return p.getPersistentDataContainer().has(resetKey, PersistentDataType.BYTE);
    }

    public void setNeedsReset(Player p, boolean value) {
        if (value) {
            p.getPersistentDataContainer().set(resetKey, PersistentDataType.BYTE, (byte) 1);
        } else {
            p.getPersistentDataContainer().remove(resetKey);
        }
    }

    // ------------------------------------------------------------------
    // Max health
    // ------------------------------------------------------------------

    /** Health points -> hearts (1 heart = 2 points). */
    public static double hearts(double healthPoints) {
        return healthPoints / 2.0;
    }

    /** The normal max health in health points (config is in hearts, default 10). */
    public double defaultMaxHealth() {
        return plugin.getConfig().getDouble("default-hearts", 10.0) * 2.0;
    }

    public double getBaseMaxHealth(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? defaultMaxHealth() : a.getBaseValue();
    }

    public double getEffectiveMaxHealth(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? defaultMaxHealth() : a.getValue();
    }

    public void setBaseMaxHealth(Player p, double value) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        if (a == null) {
            return;
        }
        a.setBaseValue(value);
        double effective = a.getValue();
        if (p.getHealth() > effective) {
            p.setHealth(effective);
        }
    }

    /** Puts max health back to the default and fully heals. */
    public void resetHealth(Player p) {
        setBaseMaxHealth(p, defaultMaxHealth());
        p.setHealth(Math.min(defaultMaxHealth(), getEffectiveMaxHealth(p)));
    }
}
