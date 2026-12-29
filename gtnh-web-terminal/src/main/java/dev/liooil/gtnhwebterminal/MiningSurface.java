package dev.liooil.gtnhwebterminal;

import java.util.Random;

/** Replace this conditional sample with measured GTNH 2.9.3 joint samples when available.
 * Forge BiomeManager WARM restricted to four equal-weight vanilla profiles. One correlated
 * profile per visit. Land shapes are examples, not measured biome or shoreline frequencies. */
final class MiningSurface {
    private static final String[] PROFILES = {"普通森林", "白桦林", "平原河岸", "沼泽浅池"};
    private static final int SIZE = 48;

    static void populate(MiningRegion record, Random rng) {
        int profile = rng.nextInt(PROFILES.length);
        record.biome = PROFILES[profile];
        boolean[][] water = new boolean[SIZE][SIZE], busy = new boolean[SIZE][SIZE];
        boolean[][] clay = new boolean[SIZE][SIZE];
        for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) {
            // Straight river bank or the 8x8 shallow mud-bottom pond example repeated per window.
            water[x][z] = (profile == 2 && x < 24)
                || (profile == 3 && x % 16 >= 4 && x % 16 < 12 && z % 16 >= 4 && z % 16 < 12);
        }
        for (int u = 0; u < SIZE; u += 16) for (int v = 0; v < SIZE; v += 16) {
            // BiomeDecorator / WorldGenClay(4). One dirt floor, merge intersecting disks.
            int cx = u + rng.nextInt(16), cz = v + rng.nextInt(16);
            if (water[cx][cz]) {
                int r = 2 + rng.nextInt(2);
                for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) {
                    int x = cx + a, z = cz + b;
                    if (a*a+b*b <= r*r && inside(x,z) && water[x][z] && !clay[x][z]) {
                        clay[x][z] = true;
                        record.deposit("clay", 1);
                    }
                }
            }
            int trees = (profile == 2 ? -999 : profile == 3 ? 2 : 10) + (rng.nextInt(10) == 0 ? 1 : 0);
            for (int i = 0; i < trees; i++) {
                int x = u + rng.nextInt(16), z = v + rng.nextInt(16);
                boolean birch = profile == 1 || (profile == 0 && rng.nextInt(5) == 0);
                // Flat suitable soil, trunk collisions only. No simulated crowns or buildings.
                if (water[x][z] || busy[x][z]) continue;
                busy[x][z] = true;
                int height = profile == 3 ? 5 + rng.nextInt(4) : (birch ? 5 : 4) + rng.nextInt(3);
                record.deposit(birch ? "log:2" : "log:0", height);
            }
        }
        // WorldGenReed: a whole cluster shares one sampled Y. Sea-level reference column only.
        for (int u = 0; u < SIZE; u += 16) for (int v = 0; v < SIZE; v += 16) {
            for (int i = 0; i < (profile == 3 ? 20 : 10); i++) {
                int cx = u + rng.nextInt(16), cz = v + rng.nextInt(16);
                if (rng.nextInt(2 * 63) != 63) continue;
                for (int n = 0; n < 20; n++) {
                    int x = cx + rng.nextInt(4) - rng.nextInt(4), z = cz + rng.nextInt(4) - rng.nextInt(4);
                    if (!inside(x,z) || water[x][z] || busy[x][z]) continue;
                    if ((x > 0 && water[x-1][z]) || (x+1 < SIZE && water[x+1][z])
                        || (z > 0 && water[x][z-1]) || (z+1 < SIZE && water[x][z+1])) {
                        busy[x][z] = true;
                        record.deposit("reeds", 2 + rng.nextInt(rng.nextInt(3) + 1));
                    }
                }
            }
        }
    }

    private static boolean inside(int x, int z) { return x >= 0 && x < SIZE && z >= 0 && z < SIZE; }
}
