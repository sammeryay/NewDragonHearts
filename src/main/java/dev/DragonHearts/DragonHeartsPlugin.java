package dev.dragonhearts;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class DragonHeartsPlugin extends JavaPlugin {

    private final MiniMessage mm = MiniMessage.miniMessage();
    private ItemManager items;
    private PlayerState state;
    private RealmManager realm;
    private WispRenderer renderer;
    private SpeechManager speech;
    private WispManager wisp;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.items = new ItemManager(this);
        this.state = new PlayerState(this);
        this.renderer = new WispRenderer();
        this.renderer.reload(getConfig());
        this.speech = new SpeechManager(this);
        this.realm = new RealmManager(this);
        this.wisp = new WispManager(this);

        getServer().getPluginManager().registerEvents(new ItemListener(this), this);
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(realm, this);
        getServer().getPluginManager().registerEvents(wisp, this);

        DragonHeartsCommand command = new DragonHeartsCommand(this);
        PluginCommand pc = getCommand("dragonhearts");
        if (pc != null) {
            pc.setExecutor(command);
            pc.setTabCompleter(command);
        }

        // Create/load the Dragon Realm once the server has finished starting.
        Bukkit.getScheduler().runTask(this, () -> {
            realm.load();
            wisp.start();
        });
    }

    @Override
    public void onDisable() {
        if (wisp != null) {
            wisp.shutdown();
        }
        if (speech != null) {
            speech.shutdown();
        }
        if (realm != null) {
            realm.shutdown();
        }
    }

    public void reload() {
        reloadConfig();
        renderer.reload(getConfig());
        realm.reload();
        wisp.start();
    }

    public ItemManager items() {
        return items;
    }

    public PlayerState state() {
        return state;
    }

    public RealmManager realm() {
        return realm;
    }

    public WispRenderer renderer() {
        return renderer;
    }

    public SpeechManager speech() {
        return speech;
    }

    public WispManager wisp() {
        return wisp;
    }

    /** Reads messages.<key> from config.yml and parses it as MiniMessage. */
    public Component msg(String key) {
        String raw = getConfig().getString("messages." + key, "<red>Missing message: " + key);
        return mm.deserialize(raw);
    }
}
