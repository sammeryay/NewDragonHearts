package dev.dragonhearts;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

public final class ItemManager {

    public enum Type {
        DRAGON_HEART("dragon_heart"),
        FRAGMENT("fragment"),
        INNOCENT_HEART("innocent_heart");

        public final String id;

        Type(String id) {
            this.id = id;
        }

        public static Type fromId(String id) {
            for (Type t : values()) {
                if (t.id.equalsIgnoreCase(id)) {
                    return t;
                }
            }
            return null;
        }
    }

    private final DragonHeartsPlugin plugin;
    private final NamespacedKey typeKey;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public ItemManager(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
        this.typeKey = new NamespacedKey(plugin, "item_type");
    }

    /** Builds a fresh copy of one of the custom items from config.yml. */
    public ItemStack create(Type type) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("items." + type.id);

        Material material = Material.PAPER;
        if (s != null) {
            Material m = Material.matchMaterial(s.getString("material", "PAPER"));
            if (m != null && m.isItem()) {
                material = m;
            }
        }

        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();

        if (s != null) {
            meta.displayName(mm.deserialize(s.getString("name", type.id)));

            List<Component> lore = new ArrayList<>();
            for (String line : s.getStringList("lore")) {
                lore.add(mm.deserialize(line));
            }
            if (!lore.isEmpty()) {
                meta.lore(lore);
            }

            if (s.getBoolean("vanishing-curse", false)) {
                meta.addEnchant(Enchantment.VANISHING_CURSE, 1, true);
            }
            if (s.getBoolean("hide-enchants", true)) {
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
            if (s.getBoolean("glint", false)) {
                meta.setEnchantmentGlintOverride(true);
            }
            if (s.getBoolean("unstackable", false)) {
                meta.setMaxStackSize(1);
            }

            String style = s.getString("tooltip-style", "");
            if (style != null && !style.isEmpty()) {
                NamespacedKey styleKey = NamespacedKey.fromString(style);
                if (styleKey != null) {
                    meta.setTooltipStyle(styleKey);
                }
            }
        }

        meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, type.id);
        stack.setItemMeta(meta);
        return stack;
    }

    /** Returns which custom item this stack is, or null if it is not one. */
    public Type identify(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        return id == null ? null : Type.fromId(id);
    }

    /** Removes one custom item of the given type from the player's inventory. */
    public boolean removeOne(Player player, Type type) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (identify(it) == type) {
                if (it.getAmount() <= 1) {
                    player.getInventory().setItem(i, null);
                } else {
                    ItemStack copy = it.clone();
                    copy.setAmount(it.getAmount() - 1);
                    player.getInventory().setItem(i, copy);
                }
                return true;
            }
        }
        return false;
    }
}
