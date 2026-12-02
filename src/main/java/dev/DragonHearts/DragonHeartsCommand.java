package dev.dragonhearts;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;

public final class DragonHeartsCommand implements CommandExecutor, TabCompleter {

    private final DragonHeartsPlugin plugin;

    public DragonHeartsCommand(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!sender.hasPermission("dragonhearts.admin")) {
            sender.sendMessage(plugin.msg("no-permission"));
            return true;
        }
        if (args.length == 0) {
            usage(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "give" -> give(sender, args);
            case "wisp" -> wisp(sender, args);
            case "config" -> openConfig(sender);
            case "status" -> status(sender, args);
            case "reload" -> {
                plugin.reload();
                sender.sendMessage(Component.text("DragonHearts reloaded.", NamedTextColor.GREEN));
            }
            case "realm" -> realmCommand(sender, args);
            case "reset" -> {
                Player target = args.length >= 2 ? Bukkit.getPlayer(args[1])
                        : (sender instanceof Player p ? p : null);
                if (target == null) {
                    sender.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
                    return true;
                }
                plugin.state().setDragonHeart(target, false);
                plugin.state().setNeedsReset(target, false);
                plugin.state().resetHealth(target);
                sender.sendMessage(Component.text("Reset " + target.getName() + ".", NamedTextColor.GREEN));
            }
            default -> usage(sender);
        }
        return true;
    }

    /** The dialog config menu (needs Paper 1.21.7+). Limited to the same names as /dragonhearts give. */
    private void openConfig(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Players only.", NamedTextColor.RED));
            return;
        }
        if (!canGive(sender)) {
            sender.sendMessage(plugin.msg("no-permission"));
            return;
        }
        try {
            new ConfigMenu(plugin).open(p);
        } catch (NoClassDefFoundError | NoSuchMethodError e) {
            p.sendMessage(Component.text("The config menu needs Paper 1.21.7 or newer.", NamedTextColor.RED));
        }
    }

    /** Shows what the plugin has stored for a player, handy for checking after a relog. */
    private void status(CommandSender sender, String[] args) {
        Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1])
                : (sender instanceof Player p ? p : null);
        if (target == null) {
            sender.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
            return;
        }
        PlayerState st = plugin.state();
        boolean holder = st.hasDragonHeart(target);
        sender.sendMessage(Component.text("--- " + target.getName() + " ---", NamedTextColor.DARK_PURPLE));
        sender.sendMessage(Component.text("Heart of The Dragon: " + (holder ? "yes" : "no"), NamedTextColor.GRAY));
        if (holder) {
            sender.sendMessage(Component.text("Saved max health: " + PlayerState.hearts(st.getStoredMax(target))
                    + " hearts", NamedTextColor.GRAY));
        }
        sender.sendMessage(Component.text("Right now: " + PlayerState.hearts(st.getBaseMaxHealth(target))
                + " hearts max (" + PlayerState.hearts(st.getEffectiveMaxHealth(target)) + " with modifiers), "
                + PlayerState.hearts(target.getHealth()) + " hearts of health", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Wisp: " + (plugin.wisp().isWisp(target) ? "yes" : "no"),
                NamedTextColor.GRAY));
    }

    private void realmCommand(CommandSender sender, String[] args) {
        RealmManager realm = plugin.realm();

        if (args.length >= 2) {
            switch (args[1].toLowerCase()) {
                case "lock" -> {
                    realm.setLocked(true);
                    sender.sendMessage(Component.text(
                            "The Dragon Realm is now sealed. Anyone inside was sent back.", NamedTextColor.GREEN));
                }
                case "unlock" -> {
                    realm.setLocked(false);
                    sender.sendMessage(Component.text("The Dragon Realm is open again.", NamedTextColor.GREEN));
                }
                default -> usage(sender);
            }
            return;
        }

        // No argument: admins can always go in and out, even when it is locked.
        if (!(sender instanceof Player p)) {
            sender.sendMessage(Component.text("Players only.", NamedTextColor.RED));
            return;
        }
        if (!realm.isReady()) {
            p.sendMessage(plugin.msg("realm-unavailable"));
        } else if (realm.isInRealm(p)) {
            realm.leave(p);
        } else {
            realm.enter(p);
        }
    }

    private void wisp(CommandSender sender, String[] args) {
        if (args.length < 2) {
            usage(sender);
            return;
        }
        String sub = args[1].toLowerCase();
        if (sub.equals("list")) {
            List<String> names = plugin.wisp().names();
            sender.sendMessage(Component.text(
                    names.isEmpty() ? "Nobody is the Dragon Wisp right now." : "Dragon Wisp: " + String.join(", ", names),
                    NamedTextColor.GRAY));
            return;
        }
        if (!sub.equals("set") && !sub.equals("clear")) {
            usage(sender);
            return;
        }
        Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2])
                : (sender instanceof Player p ? p : null);
        if (target == null) {
            sender.sendMessage(Component.text("Player not found. Use /dragonhearts wisp " + sub + " <player>",
                    NamedTextColor.RED));
            return;
        }
        if (sub.equals("set")) {
            plugin.wisp().set(target);
            sender.sendMessage(Component.text(target.getName() + " is now the Dragon Wisp.", NamedTextColor.GREEN));
        } else {
            plugin.wisp().clear(target);
            sender.sendMessage(Component.text(target.getName() + " is a normal player again.", NamedTextColor.GREEN));
        }
    }

    private void give(CommandSender sender, String[] args) {
        if (!canGive(sender)) {
            sender.sendMessage(plugin.msg("no-permission"));
            return;
        }
        if (args.length < 2) {
            usage(sender);
            return;
        }
        ItemManager.Type type = ItemManager.Type.fromId(args[1]);
        if (type == null) {
            sender.sendMessage(Component.text("Unknown item. Use dragon_heart, fragment or innocent_heart.",
                    NamedTextColor.RED));
            return;
        }
        Player target = args.length >= 3 ? Bukkit.getPlayer(args[2])
                : (sender instanceof Player p ? p : null);
        if (target == null) {
            sender.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
            return;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
            } catch (NumberFormatException ignored) {
                amount = 1;
            }
        }

        for (int i = 0; i < amount; i++) {
            ItemStack item = plugin.items().create(type);
            for (ItemStack leftover : target.getInventory().addItem(item).values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), leftover);
            }
        }
        sender.sendMessage(Component.text("Gave " + amount + "x " + type.id + " to " + target.getName() + ".",
                NamedTextColor.GREEN));
    }

    /** Only the names in give-restricted-to may give items (console always can). */
    private boolean canGive(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            return true;
        }
        List<String> allowed = plugin.getConfig().getStringList("give-restricted-to");
        if (allowed.isEmpty()) {
            return true;
        }
        return allowed.stream().anyMatch(n -> n.equalsIgnoreCase(p.getName()));
    }

    private void usage(CommandSender sender) {
        sender.sendMessage(Component.text(
                "/dragonhearts give <item> [player] [amount] | wisp <set|clear|list> [player] | realm [lock|unlock] | config | status [player] | reload | reset [player]",
                NamedTextColor.GRAY));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (!sender.hasPermission("dragonhearts.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return filter(List.of("give", "wisp", "config", "status", "realm", "reload", "reset"), args[0]);
        }
        if (args[0].equalsIgnoreCase("give")) {
            if (args.length == 2) {
                return filter(Arrays.stream(ItemManager.Type.values()).map(t -> t.id).toList(), args[1]);
            }
            if (args.length == 3) {
                return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
            }
        }
        if (args[0].equalsIgnoreCase("realm") && args.length == 2) {
            return filter(List.of("lock", "unlock"), args[1]);
        }
        if (args[0].equalsIgnoreCase("wisp")) {
            if (args.length == 2) {
                return filter(List.of("set", "clear", "list"), args[1]);
            }
            if (args.length == 3 && !args[1].equalsIgnoreCase("list")) {
                return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
            }
        }
        if ((args[0].equalsIgnoreCase("reset") || args[0].equalsIgnoreCase("status")) && args.length == 2) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase();
        return options.stream().filter(o -> o.toLowerCase().startsWith(p)).toList();
    }
}
