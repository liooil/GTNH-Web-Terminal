package dev.liooil.gtnhwebterminal;

import static dev.liooil.gtnhwebterminal.PlatformPlan.Y;

import java.util.BitSet;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

/** Read-only recognition of the spawn workshop and its loaded neighbours. No chunk tickets. */
final class PlatformSite {
    static final int TOP = Y + PlatformPlan.ROOF;
    static final int RADIUS = 3;
    final int cx, cz;
    final Chunk chunk;
    final Block floor;
    // Grass can spread to dirt or die under a machine. Keep the real cells for
    // rendering and use the majority only as the single floor key for upgrades.
    private final BitSet grassCells = new BitSet(256);
    final boolean roof, glow, emptyRoof;

    private PlatformSite(Chunk chunk) {
        this.chunk = chunk;
        cx = chunk.xPosition;
        cz = chunk.zPosition;
        Block first = ground(chunk.getBlock(0, Y - 1, 0));
        boolean uniform = first != null, complete = true, empty = true;
        int lamps = 0;
        Block clear = PlatformPlan.clearGlass();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            Block cell = ground(chunk.getBlock(x, Y - 1, z));
            if (cell != first && !(soil(cell) && soil(first))) uniform = false;
            if (cell == Blocks.grass) grassCells.set(z * 16 + x);
            Block b = chunk.getBlock(x, TOP, z);
            if (b != Blocks.air) empty = false;
            if (b == Blocks.glowstone && PlatformPlan.lamp(x) && PlatformPlan.lamp(z)) lamps++;
            else if (b != Blocks.glass && (b != clear || b == Blocks.air || chunk.getBlockMetadata(x, TOP, z) != 0
                || !b.getMaterial().blocksMovement())) complete = false;
        }
        if (!uniform) floor = null;
        else if (soil(first)) floor = grassCells.cardinality() >= 128 ? Blocks.grass : Blocks.dirt;
        else floor = first;
        roof = complete && (lamps == 0 || lamps == 16);
        glow = roof && lamps == 16;
        emptyRoof = empty;
    }

    private static boolean soil(Block block) { return block == Blocks.grass || block == Blocks.dirt; }

    static Block ground(Block b) {
        if (soil(b)) return b;
        return b == Blocks.cobblestone || b == Blocks.planks ? b : null;
    }

    static boolean inZone(WorldServer w, int cx, int cz) {
        ChunkCoordinates spawn = w.getSpawnPoint();
        return w.provider.dimensionId == 0 && Math.abs((long) cx - ((spawn.posX + 8) >> 4)) <= RADIUS
            && Math.abs((long) cz - ((spawn.posZ + 8) >> 4)) <= RADIUS;
    }

    static PlatformSite at(WorldServer w, int cx, int cz) {
        if (!inZone(w, cx, cz)) return null;
        Chunk c = SnapshotCollector.loadedChunk(w, cx, cz);
        return c == null ? null : new PlatformSite(c);
    }

    static boolean center(WorldServer w, int cx, int cz) {
        ChunkCoordinates spawn = w.getSpawnPoint();
        return cx == ((spawn.posX + 8) >> 4) && cz == ((spawn.posZ + 8) >> 4);
    }

    static boolean adjacent(WorldServer w, UUID owner, int cx, int cz) {
        for (int[] d : DIRECTIONS) {
            if (owner != null && !PlotClaims.owns(w, owner, cx + d[0], cz + d[1])) continue;
            PlatformSite near = at(w, cx + d[0], cz + d[1]);
            if (near != null && near.floor != null) return true;
        }
        return false;
    }

    private static final int[][] DIRECTIONS = { {1,0}, {-1,0}, {0,1}, {0,-1} };

    boolean available(WorldServer w, boolean upgrade) {
        if (!emptyRoof || upgrade != (floor != null)) return false;
        if (upgrade) return true;
        return vacant();
    }

    // An initial claim may be isolated. Check the entire volume, including stale tile entities.
    boolean starterSpace(WorldServer w) {
        if (!emptyRoof || floor != null || !vacant()) return false;
        int x = cx << 4, z = cz << 4;
        return w.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(x, Y - 1, z, x + 16, TOP + 1, z + 16));
    }

    private boolean vacant() {
        for (ChunkPosition pos : chunk.chunkTileEntityMap.keySet()) {
            if (pos.chunkPosY >= Y - 1 && pos.chunkPosY <= TOP) return false;
        }
        for (int y = Y - 1; y < TOP; y++) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            if (chunk.getBlock(x, y, z) != Blocks.air) return false;
        }
        return true;
    }

    static boolean sheltered(WorldServer w, int x, int y, int z) {
        PlatformSite site = at(w, x >> 4, z >> 4);
        return site != null && site.allowsMachine(x, y, z);
    }

    boolean allowsMachine(int x, int y, int z) {
        return roof && allowsBasic(x, y, z);
    }

    boolean allowsBasic(int x, int y, int z) {
        int localX = x & 15, localZ = z & 15;
        return (x >> 4) == cx && (z >> 4) == cz && floor != null && y >= Y && y < TOP && localX > 0 && localX < 15
            && localZ > 0 && localZ < 15 && chunk.getBlock(localX, Y, localZ) != Blocks.torch;
    }

    private JsonObject coordinates() {
        JsonObject p = new JsonObject();
        p.addProperty("cx", cx);
        p.addProperty("cz", cz);
        return p;
    }

    private JsonObject describe() {
        JsonObject p = coordinates();
        p.addProperty("dim", 0);
        p.addProperty("floor", PlatformPlan.floorKey(floor));
        if (!grassCells.isEmpty() && grassCells.cardinality() < 256) {
            JsonArray indices = new JsonArray();
            for (int i = grassCells.nextSetBit(0); i >= 0; i = grassCells.nextSetBit(i + 1)) {
                indices.add(new JsonPrimitive(i));
            }
            p.add("grassCells", indices);
        }
        p.addProperty("roof", roof);
        p.addProperty("lighting", glow ? "glowstone" : "torch");
        JsonArray torches = new JsonArray();
        int free = 0;
        for (int x = 1; x < 15; x++) for (int z = 1; z < 15; z++) {
            Block b = chunk.getBlock(x, Y, z);
            if (b == Blocks.air) free++;
            if (b != Blocks.torch) continue;
            JsonObject pos = new JsonObject();
            pos.addProperty("x", x);
            pos.addProperty("z", z);
            torches.add(pos);
        }
        p.add("torches", torches);
        p.addProperty("freeMachineSlots", roof ? free : 0);
        return p;
    }

    static void snapshot(WorldServer w, JsonObject root) {
        JsonArray platforms = new JsonArray(), sites = new JsonArray();
        // claims is populated server-side for this request, never supplied by the client.
        for (com.google.gson.JsonElement row : root.getAsJsonArray("claims")) {
            JsonObject claim = row.getAsJsonObject();
            if (!claim.get("active").getAsBoolean()) continue;
            PlatformSite site = at(w, claim.get("cx").getAsInt(), claim.get("cz").getAsInt());
            if (site == null) continue;
            boolean upgrade = site.floor != null;
            if (upgrade != claim.get("built").getAsBoolean()) continue;
            if (upgrade) platforms.add(site.describe());
            if (site.emptyRoof && (upgrade || site.vacant())) {
                JsonObject offer = site.coordinates();
                offer.addProperty("upgrade", upgrade);
                offer.add("stamp", claim.get("stamp"));
                sites.add(offer);
            }
        }
        root.add("platforms", platforms);
        root.add("platformSites", sites);
    }
}
