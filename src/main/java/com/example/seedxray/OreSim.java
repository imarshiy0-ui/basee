package com.example.seedxray;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Random;

public final class OreSim {
    public enum Dim { OVERWORLD, NETHER }

    public enum Kind {
        //     dim              step idx count rarity trap  minY maxY size discard
        DIAMOND(Dim.OVERWORLD,   6,  18,  7,   0,  true, -144,  16,  4, 0.5f),
        DIAMOND_LARGE(Dim.OVERWORLD, 6, 19, 1, 9,  true, -144,  16, 12, 0.7f),
        DIAMOND_BURIED(Dim.OVERWORLD, 6, 20, 4, 0, true, -144,  16,  8, 1.0f),
        EMERALD(Dim.OVERWORLD,   6,  25, 100, 0,  false, -16, 480,  3, 0.0f),
        DEBRIS_LARGE(Dim.NETHER, 7,  10,  1,   0,  true,    8,  24,  3, 1.0f),
        DEBRIS_SMALL(Dim.NETHER, 7,  11,  1,   0,  false,   8, 119,  2, 1.0f);

        public final Dim dim;
        public final int step, count, rarity, minY, maxY, size;
        public final boolean trapezoid;
        public final float discard;
        public int index; // tweakable at runtime

        Kind(Dim dim, int step, int index, int count, int rarity, boolean trapezoid,
             int minY, int maxY, int size, float discard) {
            this.dim = dim; this.step = step; this.index = index; this.count = count;
            this.rarity = rarity; this.trapezoid = trapezoid; this.minY = minY;
            this.maxY = maxY; this.size = size; this.discard = discard;
        }
    }

    // Vanilla MathHelper sine table
    private static final float[] SIN = new float[65536];
    static {
        for (int i = 0; i < 65536; i++) SIN[i] = (float) Math.sin(i * Math.PI * 2.0 / 65536.0);
    }
    private static float sin(float v) { return SIN[(int) (v * 10430.378f) & 0xFFFF]; }
    private static float cos(float v) { return SIN[(int) (v * 10430.378f + 16384.0f) & 0xFFFF]; }

    /** Returns block positions {x,y,z} of the predicted vein blocks for one chunk. */
    public static List<int[]> generate(Kind k, long seed, int chunkX, int chunkZ) {
        List<int[]> out = new ArrayList<>();
        Random r = new Random();

        // ChunkRandom.setPopulationSeed
        r.setSeed(seed);
        long a = r.nextLong() | 1L;
        long b = r.nextLong() | 1L;
        long pop = ((long) (chunkX * 16)) * a + ((long) (chunkZ * 16)) * b ^ seed;
        // ChunkRandom.setDecoratorSeed
        r.setSeed(pop + k.index + 10000L * k.step);

        int attempts = k.count;
        if (k.rarity > 0) {
            if (!(r.nextFloat() < 1.0f / k.rarity)) return out;
            attempts = 1;
        }
        for (int i = 0; i < attempts; i++) {
            int x = chunkX * 16 + r.nextInt(16);
            int z = chunkZ * 16 + r.nextInt(16);
            int y;
            if (k.trapezoid) {
                int span = k.maxY - k.minY;
                int l = span / 2;
                int m = span - l;
                y = k.minY + r.nextInt(m + 1) + r.nextInt(l + 1);
            } else {
                y = k.minY + r.nextInt(k.maxY - k.minY + 1);
            }
            vein(r, k.size, x, y, z, out);
        }
        return out;
    }

    private static double lerp(double t, double a, double b) { return a + t * (b - a); }

    private static void vein(Random r, int size, int ox, int oy, int oz, List<int[]> out) {
        float f = r.nextFloat() * (float) Math.PI;
        float g = size / 8.0f;
        int i = (int) Math.ceil((size / 16.0f * 2.0f + 1.0f) / 2.0f);
        double sx = ox + (double) sin(f) * g;
        double ex = ox - (double) sin(f) * g;
        double sz = oz + (double) cos(f) * g;
        double ez = oz - (double) cos(f) * g;
        double sy = oy + r.nextInt(3) - 2;
        double ey = oy + r.nextInt(3) - 2;
        int n = ox - (int) Math.ceil(g) - i;
        int o = oy - 2 - i;
        int p = oz - (int) Math.ceil(g) - i;
        int q = 2 * ((int) Math.ceil(g) + i);
        int rr = 2 * (2 + i);

        BitSet bits = new BitSet(q * rr * q);
        double[] ds = new double[size * 4];
        for (int k = 0; k < size; k++) {
            float t = (float) k / (float) size;
            double u = lerp(t, sx, ex);
            double v = lerp(t, sy, ey);
            double w = lerp(t, sz, ez);
            double d = r.nextDouble() * size / 16.0;
            double e = (double) (((sin((float) Math.PI * t) + 1.0f) * (float) d + 1.0f) / 2.0f);
            ds[k * 4] = u; ds[k * 4 + 1] = v; ds[k * 4 + 2] = w; ds[k * 4 + 3] = e;
        }
        for (int k = 0; k < size - 1; k++) {
            if (ds[k * 4 + 3] <= 0.0) continue;
            for (int l = k + 1; l < size; l++) {
                if (ds[l * 4 + 3] <= 0.0) continue;
                double dx = ds[k * 4] - ds[l * 4];
                double dy = ds[k * 4 + 1] - ds[l * 4 + 1];
                double dz = ds[k * 4 + 2] - ds[l * 4 + 2];
                double dr = ds[k * 4 + 3] - ds[l * 4 + 3];
                if (dr * dr > dx * dx + dy * dy + dz * dz) {
                    if (dr > 0.0) ds[l * 4 + 3] = -1.0; else ds[k * 4 + 3] = -1.0;
                }
            }
        }
        for (int k = 0; k < size; k++) {
            double rad = ds[k * 4 + 3];
            if (rad < 0.0) continue;
            double u = ds[k * 4], v = ds[k * 4 + 1], w = ds[k * 4 + 2];
            int x0 = Math.max((int) Math.floor(u - rad), n);
            int y0 = Math.max((int) Math.floor(v - rad), o);
            int z0 = Math.max((int) Math.floor(w - rad), p);
            int x1 = Math.max((int) Math.floor(u + rad), x0);
            int y1 = Math.max((int) Math.floor(v + rad), y0);
            int z1 = Math.max((int) Math.floor(w + rad), z0);
            for (int x = x0; x <= x1; x++) {
                double dx = (x + 0.5 - u) / rad;
                if (dx * dx >= 1.0) continue;
                for (int y = y0; y <= y1; y++) {
                    double dy = (y + 0.5 - v) / rad;
                    if (dx * dx + dy * dy >= 1.0) continue;
                    for (int z = z0; z <= z1; z++) {
                        double dz = (z + 0.5 - w) / rad;
                        if (dx * dx + dy * dy + dz * dz >= 1.0) continue;
                        int idx = (x - n) + (y - o) * q + (z - p) * q * rr;
                        if (idx < 0 || bits.get(idx)) continue;
                        bits.set(idx);
                        out.add(new int[]{x, y, z});
                    }
                }
            }
        }
    }
}
