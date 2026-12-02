package dev.dragonhearts;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Shows the Wisp's words above a player's hotbar: purple to light purple gradient text
 * that appears one letter at a time.
 */
public final class SpeechManager {

    private static final TextColor START = NamedTextColor.DARK_PURPLE;
    private static final TextColor END = NamedTextColor.LIGHT_PURPLE;

    private final DragonHeartsPlugin plugin;
    private final Map<UUID, BukkitTask> active = new HashMap<>();

    public SpeechManager(DragonHeartsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Types {@code text} above the viewer's hotbar. Replaces anything already being typed for them. */
    public void show(Player viewer, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        stop(viewer.getUniqueId());

        FileConfiguration c = plugin.getConfig();
        int perLetter = c.getInt("speech.ticks-per-letter", 2);
        int hold = c.getInt("speech.hold-ticks", 80);
        int chunkHold = c.getInt("speech.chunk-hold-ticks", 30);
        int maxLen = Math.max(10, c.getInt("speech.max-line-length", 60));

        List<int[]> chunks = new ArrayList<>();
        for (String line : chunk(text, maxLen)) {
            chunks.add(line.codePoints().toArray());
        }
        if (chunks.isEmpty()) {
            return;
        }

        UUID id = viewer.getUniqueId();
        BukkitTask task = new BukkitRunnable() {
            int chunkIndex = 0;
            int shown = 0;
            int wait = 0;
            int holdLeft = -1;
            int sinceSent = 0;

            @Override
            public void run() {
                if (!viewer.isOnline()) {
                    finish();
                    return;
                }
                int[] letters = chunks.get(chunkIndex);

                if (shown < letters.length) {
                    if (perLetter > 0 && wait > 0) {
                        wait--;
                        return;
                    }
                    if (perLetter <= 0) {
                        shown = letters.length;
                    } else {
                        shown++;
                        // Spaces appear together with the letter after them.
                        while (shown < letters.length && Character.isWhitespace(letters[shown - 1])) {
                            shown++;
                        }
                        wait = perLetter - 1;
                    }
                    viewer.sendActionBar(gradient(letters, shown));
                    sinceSent = 0;
                    return;
                }

                // Fully typed: keep it on screen for a while.
                if (holdLeft < 0) {
                    holdLeft = (chunkIndex == chunks.size() - 1) ? hold : chunkHold;
                }
                holdLeft--;
                sinceSent++;
                if (sinceSent >= 20 && holdLeft > 0) {
                    viewer.sendActionBar(gradient(letters, letters.length));
                    sinceSent = 0;
                }
                if (holdLeft <= 0) {
                    if (chunkIndex < chunks.size() - 1) {
                        chunkIndex++;
                        shown = 0;
                        wait = 0;
                        holdLeft = -1;
                    } else {
                        finish();
                    }
                }
            }

            private void finish() {
                cancel();
                active.remove(id);
            }
        }.runTaskTimer(plugin, 0L, 1L);

        active.put(id, task);
    }

    public void stop(UUID id) {
        BukkitTask old = active.remove(id);
        if (old != null) {
            old.cancel();
        }
    }

    public void shutdown() {
        for (BukkitTask t : active.values()) {
            t.cancel();
        }
        active.clear();
    }

    /** The first {@code shown} letters, colored along the whole line's gradient. */
    static Component gradient(int[] letters, int shown) {
        int n = letters.length;
        TextComponent.Builder out = Component.text();
        for (int i = 0; i < shown; i++) {
            float t = n <= 1 ? 0f : i / (float) (n - 1);
            out.append(Component.text(new String(Character.toChars(letters[i])), TextColor.lerp(t, START, END)));
        }
        return out.build();
    }

    /** Splits long text into word-wrapped lines, because the action bar does not wrap. */
    static List<String> chunk(String text, int max) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            while (word.length() > max) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                out.add(word.substring(0, max));
                word = word.substring(max);
            }
            if (word.isEmpty()) {
                continue;
            }
            if (cur.length() == 0) {
                cur.append(word);
            } else if (cur.length() + 1 + word.length() <= max) {
                cur.append(' ').append(word);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }
}
