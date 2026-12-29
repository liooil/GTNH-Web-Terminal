package dev.liooil.gtnhwebterminal;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;

/** The same local coordinates drive both placement and the standalone expansion quote. */
final class PlatformPlan {
    static final int SIZE = 16;
    static final int ROOF = 5; // relative to the feet of the player
    static final int Y = 200;
    final Block floor;
    final Block glass;
    final boolean roof, glow;

    PlatformPlan(Block floor, boolean roof, boolean glow) {
        this(floor, roof, glow, Blocks.glass);
    }

    static Block clearGlass() {
        return cpw.mods.fml.common.registry.GameRegistry.findBlock("TConstruct", "GlassBlock");
    }

    PlatformPlan(Block floor, boolean roof, boolean glow, Block glass) {
        if (glass == null || (glass != Blocks.glass && glass != clearGlass())) throw new IllegalArgumentException("Invalid roof");
        this.glass = glass;
        if (floor != Blocks.grass && floor != Blocks.dirt && floor != Blocks.cobblestone && floor != Blocks.planks)
            throw new IllegalArgumentException("Unknown platform floor");
        if (glow && !roof) throw new IllegalArgumentException("Ceiling lights require a roof");
        this.floor = floor;
        this.roof = roof;
        this.glow = glow;
    }

    static String floorKey(Block floor) {
        return Block.blockRegistry.getNameForObject(floor).substring("minecraft:".length());
    }

    int capacity() {
        if (!roof) return 0;
        int free = 0;
        for (int x = 1; x < 15; x++) for (int z = 1; z < 15; z++) {
            if (at(x, 0, z) == Blocks.air) free++;
        }
        return free;
    }

    // Claim is a fixed open-air layout. Paid builds still charge for this same layout.
    static final PlatformPlan STARTER = new PlatformPlan(Blocks.grass, false, false);

    // Keep the original operator fixture independent of the player-facing defaults.
    private static final PlatformPlan DEMO = new PlatformPlan(Blocks.dirt, true, true);

    static Block block(int x, int dy, int z) {
        return DEMO.at(x, dy, z);
    }

    Block at(int x, int dy, int z) {
        if (dy == -1) return floor;
        if (dy == ROOF) return !roof ? Blocks.air : glow && lamp(x) && lamp(z) ? Blocks.glowstone : glass;
        if (dy == 0 && !glow && oldLamp(x) && oldLamp(z)) return Blocks.torch;
        if (x == 0 || z == 0 || x == SIZE - 1 || z == SIZE - 1) {
            if (dy == 0) return Blocks.fence;
            if (dy == 1 && post(x) && post(z)) return Blocks.torch;
        }
        return Blocks.air;
    }

    private static boolean post(int n) { return n == 0 || n == 8 || n == SIZE - 1; }
    // Match the renderer: 4 × 4 lamps, five blocks above the walking surface.
    static boolean lamp(int n) { return n == 3 || n == 6 || n == 9 || n == 12; }

    private static boolean oldLamp(int n) { return n == 3 || n == 8 || n == 12; }

    static boolean legacyBlock(int x, int dy, int z, Block actual) {
        if (dy == ROOF) return actual == Blocks.glass && lamp(x) && lamp(z);
        return dy == 0 && actual == Blocks.torch && oldLamp(x) && oldLamp(z);
    }

    Map<Block, Integer> materials(boolean upgrade) {
        Map<Block, Integer> totals = new LinkedHashMap<>();
        for (int dy = upgrade ? ROOF : -1; dy <= ROOF; dy++) {
            for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) {
                Block b = at(x, dy, z);
                if (b != Blocks.air) totals.merge(b, 1, Integer::sum);
            }
        }
        return Collections.unmodifiableMap(totals);
    }

    static String quote() {
        StringBuilder message = new StringBuilder("16x16 platform:");
        for (Map.Entry<Block, Integer> entry : DEMO.materials(false).entrySet()) {
            message.append(" ").append(Block.blockRegistry.getNameForObject(entry.getKey()))
                .append(" x").append(entry.getValue());
        }
        return message.toString();
    }
}
