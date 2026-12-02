package dev.dragonhearts;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Draws the Wisp's body with particles: a black disc, a white square spiral on it,
 * a white square in the middle and a white ring around the outside.
 * The picture always turns to face each viewer.
 */
public final class WispRenderer {

    /** Distance between spiral lines, in disc radii. */
    private static final double STEP = 0.2;
    /** Half the width of the white center square, in disc radii. */
    private static final double CENTER_HALF = 0.075;
    /** Resolution of the stored spiral path, in disc radii. */
    private static final double DENSE = 0.02;
    /** The black disc fills this much of the full radius (the ring sits at 1.0). */
    private static final double DISC = 0.95;

    private static final Color WHITE = Color.fromRGB(255, 255, 255);
    // Not pure 0,0,0 - black dust is unreliable on some clients.
    private static final Color BLACK = Color.fromRGB(4, 4, 4);

    /** Fine-grained spiral path as (right, up) offsets in disc radii. */
    private final List<double[]> path = new ArrayList<>();

    private double spacing = 0.18;
    private double sizeMul = 1.0;
    private boolean ring = true;

    public WispRenderer() {
        buildPath();
    }

    /** Reads wisp.particle-spacing, wisp.particle-size and wisp.outer-ring. */
    public void reload(FileConfiguration c) {
        spacing = Math.max(0.05, c.getDouble("wisp.particle-spacing", 0.18));
        sizeMul = Math.max(0.1, c.getDouble("wisp.particle-size", 1.0));
        ring = c.getBoolean("wisp.outer-ring", true);
    }

    private void buildPath() {
        int[][] dirs = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}}; // up, left, down, right
        int[] lengths = {1, 2, 2, 3, 3, 4, 4, 5, 5, 6};    // three loops

        // Start one step out from the center so a dark gap surrounds the white square.
        double x = 1;
        double y = 0;
        path.add(new double[]{x * STEP, y * STEP});

        double d = DENSE / STEP;
        for (int i = 0; i < lengths.length; i++) {
            int[] dir = dirs[i % 4];
            int len = lengths[i];
            for (double s = d; s <= len + 1.0E-9; s += d) {
                path.add(new double[]{(x + dir[0] * s) * STEP, (y + dir[1] * s) * STEP});
            }
            x += dir[0] * len;
            y += dir[1] * len;
        }
    }

    /**
     * Sends one frame of the Wisp to one viewer.
     *
     * @param center   middle of the body
     * @param radius   radius of the whole thing (ring included) in blocks
     * @param frame    frame counter (drives the bobbing and which dots are sent)
     * @param interval ticks between frames
     */
    public void render(Player viewer, Location center, double radius, int frame, int interval) {
        if (center.getWorld() == null || !viewer.getWorld().equals(center.getWorld())) {
            return;
        }

        // Turn the flat picture to face the viewer.
        double dx = viewer.getLocation().getX() - center.getX();
        double dz = viewer.getLocation().getZ() - center.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        double nx = 0;
        double nz = 1;
        if (len > 1.0E-4) {
            nx = dx / len;
            nz = dz / len;
        }
        double rx = nz;   // the viewer's right
        double rz = -nx;

        double bob = Math.sin(frame * interval * 0.08) * 0.05 * radius;
        double cx = center.getX();
        double cy = center.getY() + bob;
        double cz = center.getZ();
        int parity = frame & 1;

        ThreadLocalRandom rnd = ThreadLocalRandom.current();

        // Black disc (slightly behind the white parts so the white always reads on top).
        int discCount = (int) Math.min(60, Math.max(20, 12 * radius * radius));
        Particle.DustOptions black = new Particle.DustOptions(BLACK,
                (float) Math.min(4.0, (1.2 + radius * 0.6) * sizeMul));
        for (int i = 0; i < discCount; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            double r = Math.sqrt(rnd.nextDouble()) * radius * DISC;
            double u = Math.cos(a) * r;
            double v = Math.sin(a) * r;
            viewer.spawnParticle(Particle.DUST, cx + rx * u - nx * 0.05, cy + v, cz + rz * u - nz * 0.05,
                    1, 0, 0, 0, 0, black);
        }

        Particle.DustOptions white = new Particle.DustOptions(WHITE,
                (float) Math.max(0.3, Math.min(2.5, (0.8 + radius * 0.15) * sizeMul)));

        // White square spiral: a dotted line. Every other dot is sent each frame.
        int stride = Math.max(1, (int) Math.round(spacing / (DENSE * radius)));
        for (int j = 0, i = 0; i < path.size(); j++, i += stride) {
            if ((j & 1) != parity) {
                continue;
            }
            double[] p = path.get(i);
            double u = p[0] * radius;
            double v = p[1] * radius;
            viewer.spawnParticle(Particle.DUST, cx + rx * u + nx * 0.05, cy + v, cz + rz * u + nz * 0.05,
                    1, 0, 0, 0, 0, white);
        }

        // Outer ring.
        if (ring) {
            int n = Math.max(12, (int) Math.round(2 * Math.PI * radius / (spacing * 1.2)));
            n += n & 1; // even, so the alternating dots meet cleanly
            for (int k = 0; k < n; k++) {
                if ((k & 1) != parity) {
                    continue;
                }
                double a = k * 2 * Math.PI / n;
                double u = Math.cos(a) * radius;
                double v = Math.sin(a) * radius;
                viewer.spawnParticle(Particle.DUST, cx + rx * u + nx * 0.05, cy + v, cz + rz * u + nz * 0.05,
                        1, 0, 0, 0, 0, white);
            }
        }

        // White square in the middle.
        double h = CENTER_HALF * radius;
        Particle.DustOptions middle = new Particle.DustOptions(WHITE,
                (float) Math.min(3.0, (1.0 + radius * 0.4) * sizeMul));
        for (int i = 0; i < 5; i++) {
            double u = (rnd.nextDouble() * 2 - 1) * h;
            double v = (rnd.nextDouble() * 2 - 1) * h;
            viewer.spawnParticle(Particle.DUST, cx + rx * u + nx * 0.06, cy + v, cz + rz * u + nz * 0.06,
                    1, 0, 0, 0, 0, middle);
        }
    }
}
