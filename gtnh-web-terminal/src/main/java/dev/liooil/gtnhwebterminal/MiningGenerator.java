package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** GT5U 5.09.54.279, OW Stone. No World access. Counts per density group, not a block volume. */
final class MiningGenerator {
    private static final class Mix {
        final int low, high, weight, density, size;
        final String primary, secondary, between, sporadic;
        Mix(int low, int high, int weight, int density, int size, String p, String s, String b, String other) {
            this.low = low;
            this.high = high;
            this.weight = weight;
            this.density = density;
            this.size = size;
            primary = p;
            secondary = s;
            between = b;
            sporadic = other;
        }
    }

    private static final class Small {
        final int low, high, amount;
        final String name;
        Small(int low, int high, int amount, String name) {
            this.low = low;
            this.high = high;
            this.amount = amount;
            this.name = name;
        }
    }

    // OreMixes / SmallOres, in source order. No substitutions for unsupported drops.
    private static final Mix[] MIXES = {
        new Mix(80, 210, 160, 7, 32, "Lignite", "Lignite", "Lignite", "Coal"),
        new Mix(30, 80, 80, 5, 32, "Coal", "Coal", "Coal", "Lignite"),
        new Mix(60, 180, 160, 2, 32, "Magnetite", "Magnetite", "Iron", "VanadiumMagnetite"),
        new Mix(30, 60, 160, 2, 32, "Magnetite", "Magnetite", "VanadiumMagnetite", "Gold"),
        new Mix(10, 40, 120, 3, 24, "BrownLimonite", "YellowLimonite", "BandedIron", "Malachite"),
        new Mix(60, 220, 50, 4, 24, "Tin", "Tin", "Cassiterite", "Tin"),
        new Mix(5, 60, 80, 3, 24, "Chalcopyrite", "Iron", "Pyrite", "Copper"),
        new Mix(50, 70, 50, 2, 24, "RockSalt", "Salt", "Lepidolite", "Spodumene"),
        new Mix(5, 40, 60, 2, 24, "Redstone", "Redstone", "Ruby", "Cinnabar"),
        new Mix(20, 50, 40, 2, 16, "Soapstone", "Talc", "Glauconite", "Pentlandite"),
        new Mix(20, 30, 20, 2, 16, "Grossular", "Spessartine", "Pyrolusite", "Tantalite"),
        new Mix(5, 20, 40, 1, 16, "Graphite", "Graphite", "Diamond", "Coal"),
        new Mix(40, 60, 60, 2, 16, "Apatite", "Apatite", "TricalciumPhosphate", "Pyrochlore"),
        new Mix(20, 50, 40, 4, 16, "Lazurite", "Sodalite", "Lapis", "Calcite"),
        new Mix(50, 80, 40, 5, 16, "Oilsands", "Oilsands", "Oilsands", "Oilsands"),
        new Mix(80, 200, 80, 3, 24, "Chalcopyrite", "Vermiculite", "Cassiterite", "Alunite"),
        new Mix(50, 60, 80, 3, 24, "BasalticMineralSand", "GraniticMineralSand", "FullersEarth", "Gypsum"),
        new Mix(50, 60, 80, 3, 24, "CassiteriteSand", "GarnetSand", "Asbestos", "Diatomite"),
        new Mix(50, 70, 60, 4, 16, "Kaolinite", "Zeolite", "FullersEarth", "GlauconiteSand"),
        new Mix(20, 40, 20, 2, 16, "Kyanite", "Mica", "Cassiterite", "Pollucite"),
        new Mix(150, 200, 40, 4, 24, "Dolomite", "Wollastonite", "Trona", "Andradite")
    };
    private static final Small[] SMALL = {
        new Small(60, 180, 32, "Copper"),
        new Small(80, 220, 32, "Tin"),
        new Small(120, 250, 24, "Coal"),
        new Small(40, 100, 16, "Iron"),
        new Small(80, 210, 24, "Zinc"),
        new Small(20, 60, 8, "Gold"),
        new Small(20, 60, 20, "Silver"),
        new Small(80, 150, 8, "Nickel"),
        new Small(10, 50, 4, "Lapis"),
        new Small(5, 15, 2, "Diamond"),
        new Small(5, 25, 8, "Redstone")
    };

    static String label(String name) {
        switch (name) {
            case "Lignite": return "褐煤";
            case "Coal": return "煤";
            case "Magnetite": return "磁铁矿";
            case "Iron": return "铁";
            case "VanadiumMagnetite": return "钒磁铁矿";
            case "Gold": return "金";
            case "BrownLimonite": return "褐铁矿";
            case "YellowLimonite": return "黄褐铁矿";
            case "BandedIron": return "条带铁矿";
            case "Malachite": return "孔雀石";
            case "Tin": return "锡";
            case "Cassiterite": return "锡石";
            case "Chalcopyrite": return "黄铜矿";
            case "Pyrite": return "黄铁矿";
            case "Copper": return "铜";
            case "RockSalt": return "岩盐";
            case "Salt": return "盐";
            case "Lepidolite": return "锂云母";
            case "Spodumene": return "锂辉石";
            case "Redstone": return "红石";
            case "Ruby": return "红宝石";
            case "Cinnabar": return "朱砂";
            case "Soapstone": return "滑石皂石";
            case "Talc": return "滑石";
            case "Glauconite": return "海绿石";
            case "Pentlandite": return "镍黄铁矿";
            case "Grossular": return "钙铝榴石";
            case "Spessartine": return "锰铝榴石";
            case "Pyrolusite": return "软锰矿";
            case "Tantalite": return "钽铁矿";
            case "Graphite": return "石墨";
            case "Diamond": return "钻石";
            case "Apatite": return "磷灰石";
            case "TricalciumPhosphate": return "磷酸三钙";
            case "Pyrochlore": return "烧绿石";
            case "Lazurite": return "天蓝石";
            case "Sodalite": return "方钠石";
            case "Lapis": return "青金石";
            case "Calcite": return "方解石";
            case "Oilsands": return "油砂";
            case "Vermiculite": return "蛭石";
            case "Alunite": return "明矾石";
            case "BasalticMineralSand": return "玄武岩矿砂";
            case "GraniticMineralSand": return "花岗岩矿砂";
            case "FullersEarth": return "漂白土";
            case "Gypsum": return "石膏";
            case "CassiteriteSand": return "锡石砂";
            case "GarnetSand": return "石榴石砂";
            case "Asbestos": return "石棉";
            case "Diatomite": return "硅藻土";
            case "Kaolinite": return "高岭石";
            case "Zeolite": return "沸石";
            case "GlauconiteSand": return "海绿石砂";
            case "Kyanite": return "蓝晶石";
            case "Mica": return "云母";
            case "Pollucite": return "铯榴石";
            case "Dolomite": return "白云石";
            case "Wollastonite": return "硅灰石";
            case "Trona": return "天然碱";
            case "Andradite": return "钙铁榴石";
            case "Zinc": return "锌";
            case "Silver": return "银";
            case "Nickel": return "镍";
            default: return name;
        }
    }

    private static final int WINDOW = 16, CENTER = 24, COLUMN = CENTER * 48 + CENTER;
    private int crown;
    // Each column of the nine-layer body uses the same horizontal chance parameters.
    private static final class Group {
        int slots;
        // A later placer only needs to know how many sampled positions hit the body.
        final int[] available = new int[9], occupied = new int[9];
        final double q;
        final int band, window;
        Group(int x, int z, int band, int window) {
            q = 1 - (1 - 1.0 / x) * (1 - 1.0 / z);
            this.band = band;
            this.window = window;
        }
    }

    private final Random rng;
    private final Map<Integer, String> small = new HashMap<>();
    private final Map<Integer, List<String>> bands = new TreeMap<>();
    private final Map<Integer, String> hole = new HashMap<>();
    private final boolean[] placed = new boolean[9];
    private final int[] area = new int[9];
    private final MiningRegion record = new MiningRegion();

    private MiningGenerator(long seed) {
        rng = new Random(seed);
        record.salt = rng.nextLong();
    }

    static MiningRegion generate(long seed) {
        MiningGenerator g = new MiningGenerator(seed);
        MiningSurface.populate(g.record, new Random(g.rng.nextLong()));
        g.scatter();
        g.body();
        g.finish();
        return g.record;
    }

    // Sparse collision set for the short-lived small-ore attempts only.
    private void scatter() {
        for (Small s : SMALL) {
            for (int x = -8; x < 48; x += WINDOW) for (int z = -8; z < 48; z += WINDOW) {
                int n = Math.max(1, s.amount / 2 + rng.nextInt(s.amount) / 2);
                for (int i = 0; i < n; i++) {
                    int a = x + rng.nextInt(16), b = z + rng.nextInt(16);
                    int y = s.low + rng.nextInt(s.high - s.low);
                    if (a >= 0 && a < 48 && b >= 0 && b < 48)
                        small.putIfAbsent(y * 2304 + a * 48 + b, "~" + s.name);
                }
            }
        }
    }

    private void body() {
        int total = 0;
        for (Mix mix : MIXES) total += mix.weight;
        // All candidates here have already passed dimension and stone filtering.
        for (int attempt = 0; attempt < 8; attempt++) {
            int roll = rng.nextInt(total);
            Mix m = MIXES[0];
            for (Mix candidate : MIXES) if ((roll -= candidate.weight) < 0) {
                m = candidate;
                break;
            }
            int base = m.low + rng.nextInt(m.high - m.low - 5);
            int west = 16 - rng.nextInt(m.size), east = 32 + rng.nextInt(m.size);
            int north = 16 - rng.nextInt(m.size), south = 32 + rng.nextInt(m.size);
            Map<Integer, Group> groups = new TreeMap<>();
            Map<Integer, Group> footprint = new HashMap<>();
            for (int x = Math.max(2, west); x < Math.min(48, east); x++) {
                for (int z = Math.max(2, north); z < Math.min(48, south); z++) {
                    int u = (x - 2) / 16, v = (z - 2) / 16;
                    int w = u * 3 + v;
                    int d = Math.max(1, m.density / (int) Math.sqrt(2 + (u-1)*(u-1) + (v-1)*(v-1)));
                    int a = Math.max(1, Math.max(x - west, east - x) / d);
                    int b = Math.max(1, Math.max(z - north, south - z) / d);
                    int band = Math.max(Math.abs(x - CENTER), Math.abs(z - CENTER)) / 8;
                    Group group = groups.computeIfAbsent(((w * 4 + band) * 128 + a) * 128 + b,
                        k -> new Group(a, b, band, w));
                    footprint.put(x * 48 + z, group);
                    if (x != CENTER || z != CENTER) group.slots++;
                    area[w]++;
                }
            }
            for (int offset = -1; offset <= 7; offset++) {
                int y = base + offset;
                Map<Group, Integer> occupied = new HashMap<>();
                for (int key : small.keySet()) if (key / 2304 == y && key % 2304 != COLUMN)
                    occupied.merge(footprint.get(key % 2304), 1, Integer::sum);
                if (!small.containsKey(y * 2304 + COLUMN)) {
                    draw(m, offset, y, footprint.get(COLUMN), 1, true);
                }
                for (Group group : groups.values()) {
                    int open = group.slots - occupied.getOrDefault(group, 0);
                    group.available[offset + 1] = open;
                    draw(m, offset, y, group, open, false);
                }
            }
            if (placed[4]) {
                crown = base + 7;
                placers(m, footprint);
                return;
            }
            bands.clear();
            hole.clear();
            java.util.Arrays.fill(placed, false);
            java.util.Arrays.fill(area, 0);
        }
    }


    // Multinomial count by successive binomials. Each success removes one opportunity.
    private void draw(Mix m, int off, int y, Group g, int slots, boolean center) {
        if (off >= 4) slots -= count(g, y, center, slots, g.q, m.primary);
        if (off >= 2 && off <= 5) slots -= count(g, y, center, slots, g.q, m.between);
        if (off <= 2) slots -= count(g, y, center, slots, g.q, m.secondary);
        slots -= count(g, y, center, slots, g.q / 7, m.sporadic);
        if (!center) g.occupied[off + 1] = g.available[off + 1] - slots;
    }

    private int count(Group g, int y, boolean center, int n, double probability, String ore) {
        int hits = 0;
        for (int i = 0; i < n; i++) if (rng.nextDouble() < probability) hits++;
        if (hits > 0) {
            placed[g.window] = true;
            if (center) hole.put(y, ore);
            else band(y, g.band).addAll(Collections.nCopies(hits, ore));
        }
        return hits;
    }

    private List<String> band(int y, int band) {
        return bands.computeIfAbsent(y * 4 + band, k -> new ArrayList<>());
    }

    private void placers(Mix m, Map<Integer, Group> footprint) {
        Set<Integer> blocked = new HashSet<>();
        String[] names = {m.primary, m.secondary, m.between, m.sporadic};
        for (int w = 0; w < 9; w++) if (placed[w]) {
            int rolls = area[w] * m.density / 10 * 2;
            for (int i = 0; i < rolls; i++) for (int j = 0; j < names.length; j++) {
                int x = w / 3 * 16 + 2 + rng.nextInt(16), z = w % 3 * 16 + 2 + rng.nextInt(16);
                int y = 10 + rng.nextInt(j == 3 ? 190 : 160);
                if (x >= 48 || z >= 48) continue;
                int col = x * 48 + z, key = y * 2304 + col;
                if (small.containsKey(key) || blocked.contains(key)) continue;
                Group group = footprint.get(col);
                int layer = y - crown + 8;
                if (col == COLUMN) {
                    if (hole.containsKey(y)) continue;
                } else if (group != null && layer >= 0 && layer < 9) {
                    // Within one equal-probability group, resolve sampled positions without replacement.
                    if (rng.nextInt(group.available[layer]--) < group.occupied[layer]) {
                        group.occupied[layer]--;
                        blocked.add(key);
                        continue;
                    }
                }
                small.put(key, "~" + names[j]);
            }
        }
    }

    private void finish() {
        for (Map.Entry<Integer, String> e : small.entrySet()) {
            int key = e.getKey(), y = key / 2304, x = key % 2304 / 48, z = key % 48;
            if (x == CENTER && z == CENTER) hole.put(y, e.getValue());
            else band(y, Math.max(Math.abs(x - CENTER), Math.abs(z - CENTER)) / 8).add(e.getValue());
        }
        finishLayers();
    }

    // Replaceable exposure proxy until joint samples exist: choose an available cover thickness
    // uniformly inside the MC build envelope. Never reject a mix based on surface ecology.
    private void finishLayers() {
        int top = Math.max(1, crown + rng.nextInt(256 - crown));
        record.exposedMouth = hole.containsKey(top);
        int mouth = record.exposedMouth ? 1 : 0;
        record.shaft = new String[top - 1 + mouth];
        int[] capacity = {224, 736, 1248, 95}; // concentric bands, excluding central column
        for (int depth = 0; depth < top; depth++) {
            int y = top - depth;
            String center = hole.getOrDefault(y, MiningRegion.ROCK);
            // Both UI paths consume the same mouth ore. The rest of the surface is outcrop-only.
            if (depth == 0 && record.exposedMouth) expose(center);
            if (depth + mouth > 0) record.shaft[depth + mouth - 1] = center;
            List<String> line = new ArrayList<>();
            for (int b = 0; b < capacity.length; b++) {
                List<String> items = bands.get(y * 4 + b);
                int n = capacity[b];
                if (items == null) {
                    rock(line);
                    continue;
                }
                if (items.size() > n) throw new IllegalStateException("Mining segment overflow");
                Collections.shuffle(items, rng);
                int i = 0;
                while (i < items.size()) {
                    if (rng.nextInt(n--) >= items.size() - i) {
                        rock(line);
                        continue;
                    }
                    String material = items.get(i++);
                    if (depth == 0) expose(material);
                    else {
                        line.add(material);
                        if (!material.startsWith("~")) record.remaining++;
                    }
                }
                if (n > 0) rock(line);
            }
            if (depth > 0 && !center.startsWith("~") && MiningRegion.ore(center)) record.remaining++;
            if (depth > 0) record.seams.put(depth, line.toArray(new String[0]));
        }
    }

    private void expose(String item) {
        record.deposit("out:" + item, 1);
        if (!item.startsWith("~")) record.remaining++;
    }

    private static void rock(List<String> line) {
        if (line.isEmpty() || !MiningRegion.ROCK.equals(line.get(line.size() - 1))) line.add(MiningRegion.ROCK);
    }
}
