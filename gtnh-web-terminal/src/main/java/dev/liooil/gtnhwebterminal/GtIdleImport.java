package dev.liooil.gtnhwebterminal;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import net.minecraft.block.Block;
import net.minecraft.command.CommandException;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;

/** OP-only preview import. Plan independently of world occupancy so retrying cannot duplicate a layout. */
final class GtIdleImport {
    private static final int Y = 200;
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final WorldServer world;
    private final PlatformSite site;
    private final int x0, z0;
    private final List<Entry> entries = new ArrayList<>();
    private final Set<String> ids = new HashSet<>();
    private final boolean[][] used = new boolean[16][16];
    private final boolean[][] chest = new boolean[16][16];
    private final boolean[][] machine = new boolean[16][16];
    private int otherDim, undeployed, missingPos, multi, unsupported, machines, singles, doubles;
    private int itemCount, unknownItems, invalidCounts, blocked;
    private long overflow;
    private String firstBlocker;

    private GtIdleImport(WorldServer world) {
        this.world = world;
        ChunkCoordinates spawn = world.getSpawnPoint();
        int mx = spawn.posX + 8, mz = spawn.posZ + 8;
        x0 = mx & ~15;
        z0 = mz & ~15;
        if (world.provider.dimensionId != 0 || !world.getChunkProvider().chunkExists(x0 >> 4, z0 >> 4)) {
            throw new CommandException("Load the overworld preview platform first");
        }
        site = PlatformSite.at(world, x0 >> 4, z0 >> 4);
        if (site == null || site.floor == null) {
            throw new CommandException("Requires a complete floor; no changes");
        }
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            used[x][z] = !site.allowsBasic(x0 + x, Y, z0 + z);
        }
        int x = mx - x0, z = mz - z0;
        if (x == 0 || x >= 14 || z == 0 || z == 15) throw new CommandException("Invalid fixture location");
        used[x][z] = machine[x][z] = true;
        used[x + 1][z] = chest[x + 1][z] = true;
        used[6][10] = true;
    }

    static String run(WorldServer world, String file, boolean apply) {
        JsonObject save = read(file);
        GtIdleImport plan = new GtIdleImport(world);
        JsonObject positions = save.getAsJsonObject("positions");
        plan.collect(save.getAsJsonArray("containers"), positions, true);
        plan.collect(save.getAsJsonArray("devices"), positions, false);
        plan.layout();
        return plan.execute(apply);
    }

    /** Build the root GTIdle inventory as real stacks for the separate player import command. */
    static List<ItemStack> backpackStacks(String file) {
        JsonObject save = read(file);
        JsonObject inventory = object(save.get("inventory"));
        if (inventory == null) throw new CommandException("GTIdle save has no root inventory");
        List<ItemStack> result = new ArrayList<>();
        for (Map.Entry<String, JsonElement> row : inventory.entrySet()) {
            double n = number(row.getValue());
            if (n == 0) continue;
            if (!Double.isFinite(n) || n != Math.rint(n) || n < 0 || n > Integer.MAX_VALUE)
                throw new CommandException("Invalid root inventory count for " + row.getKey());
            ItemStack base = IdleItems.resolve(row.getKey());
            if (base == null || base.getMaxStackSize() <= 0) {
                throw new CommandException("Unsupported root inventory item: " + row.getKey());
            }
            int remaining = (int) n;
            while (remaining > 0) {
                if (result.size() >= 1024) throw new CommandException("Backpack exceeds 1024 stacks");
                ItemStack stack = base.copy();
                stack.stackSize = Math.min(remaining, Math.min(64, base.getMaxStackSize()));
                result.add(stack);
                remaining -= stack.stackSize;
            }
        }
        return result;
    }

    static JsonObject read(String file) {
        if (!file.matches("[\\p{L}\\p{N}_-][\\p{L}\\p{N}_.-]{0,155}\\.json") || file.contains("..")) {
            throw new CommandException("Use a .json basename in gtweb-imports/");
        }
        try {
            Path dir = Paths.get("").toRealPath().resolve("gtweb-imports");
            Path path = dir.resolve(file);
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) {
                throw new CommandException("Expected a regular JSON file in gtweb-imports/");
            }
            long size = Files.size(path);
            if (size < 2 || size > MAX_BYTES) throw new CommandException("Empty or oversized JSON (max 4 MiB)");
            byte[] data = new byte[(int) size];
            try (DataInputStream in = new DataInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS))) {
                in.readFully(data);
                if (in.read() != -1) throw new IOException();
            }
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            try (JsonReader reader = new JsonReader(new StringReader(text))) {
                JsonElement root = value(reader, 0, new int[] { 200000 });
                if (!root.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) throw new IOException();
                JsonObject save = root.getAsJsonObject();
                if (object(save.get("positions")) == null || !save.has("devices") || !save.get("devices").isJsonArray()
                    || !save.has("containers") || !save.get("containers").isJsonArray()) throw new IOException();
                return save;
            }
        } catch (IOException | NumberFormatException | IllegalStateException e) {
            throw new CommandException("Cannot read GTIdle JSON; check UTF-8, structure and size");
        }
    }

    // Old Gson JsonParser forces lenient mode. Bound recursion and reject duplicate keys before planning.
    private static JsonElement value(JsonReader in, int depth, int[] budget) throws IOException {
        if (depth > 48 || --budget[0] < 0) throw new IOException();
        switch (in.peek()) {
            case BEGIN_OBJECT:
                JsonObject obj = new JsonObject();
                in.beginObject();
                while (in.hasNext()) {
                    String key = in.nextName();
                    if (obj.has(key)) throw new IOException();
                    obj.add(key, value(in, depth + 1, budget));
                }
                in.endObject();
                return obj;
            case BEGIN_ARRAY:
                JsonArray array = new JsonArray();
                in.beginArray();
                while (in.hasNext()) array.add(value(in, depth + 1, budget));
                in.endArray();
                return array;
            case NUMBER: return new JsonPrimitive(in.nextDouble());
            case BOOLEAN: return new JsonPrimitive(in.nextBoolean());
            case STRING: return new JsonPrimitive(in.nextString());
            case NULL:
                in.nextNull();
                return JsonNull.INSTANCE;
            default: throw new IOException();
        }
    }

    private static JsonObject object(JsonElement e) {
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String text(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : "";
    }

    private static double number(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : Double.NaN;
    }

    private static boolean flag(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static final class Entry {
        final String type;
        final double px, py;
        final int width, energy;
        final boolean paused;
        final List<ItemStack> stacks = new ArrayList<>();
        int x, z;

        Entry(JsonObject source, double px, double py, int width) {
            this.type = text(source.get("type"));
            this.px = px;
            this.py = py;
            this.width = width; // 0: device; 1 or 2: chest blocks
            this.energy = (int) Math.max(0, number(source.get("energy")));
            this.paused = flag(source.get("paused"));
        }
    }

    private void collect(JsonArray array, JsonObject positions, boolean container) {
        for (JsonElement element : array) {
            JsonObject src = object(element);
            if (src == null) throw new CommandException("Invalid GTIdle entity");
            if (!"overworld".equals(text(src.get("dim")))) { otherDim++; continue; }
            if (!flag(src.get("deployed"))) { undeployed++; continue; }
            if (src.has("structureId") && !src.get("structureId").isJsonNull()) { multi++; continue; }
            String id = text(src.get("id"));
            JsonObject pos = object(positions.get("connection:overworld:" + id));
            if (id.isEmpty() || pos == null || !(Math.abs(number(pos.get("x"))) <= 1e9)
                || !(Math.abs(number(pos.get("y"))) <= 1e9)) { missingPos++; continue; }
            if (!ids.add(id)) throw new CommandException("Duplicate deployed overworld ID");
            String type = text(src.get("type"));
            int width = "largeChest".equals(type) ? 2 : "chest".equals(type) ? 1 : 0;
            if (container ? width == 0 : IdleMachine.resolve(type) == null) { unsupported++; continue; }
            Entry e = new Entry(src, number(pos.get("x")), number(pos.get("y")), width);
            if (width == 0) machines++;
            else {
                if (width == 2) doubles++; else singles++;
                if (src.has("inventory")) pack(e, object(src.get("inventory")));
            }
            entries.add(e);
            if (entries.size() > 196) throw new CommandException("Too many entities for one preview platform");
        }
    }

    private void pack(Entry e, JsonObject inventory) {
        if (inventory == null) throw new CommandException("Expected a chest inventory object");
        for (Map.Entry<String, JsonElement> row : inventory.entrySet()) {
            double n = number(row.getValue());
            if (n == 0) continue;
            if (n != Math.rint(n) || n < 0 || n > Integer.MAX_VALUE) { invalidCounts++; continue; }
            ItemStack stack = IdleItems.resolve(row.getKey());
            if (stack == null || stack.getMaxStackSize() <= 0) { unknownItems++; continue; }
            int remaining = (int) n;
            while (remaining > 0 && e.stacks.size() < 27 * e.width) {
                ItemStack part = stack.copy();
                part.stackSize = Math.min(remaining, Math.min(64, stack.getMaxStackSize()));
                remaining -= part.stackSize;
                itemCount += part.stackSize;
                e.stacks.add(part);
            }
            overflow += remaining;
        }
    }

    private static boolean adjacent(boolean[][] grid, int x, int z) {
        return grid[x - 1][z] || grid[x + 1][z] || grid[x][z - 1] || grid[x][z + 1];
    }

    // Preserve relative board positions, reserving double chests first. Keep live GT outputs apart.
    private void layout() {
        double left = Double.MAX_VALUE, top = Double.MAX_VALUE, right = -Double.MAX_VALUE, bottom = -Double.MAX_VALUE;
        for (Entry e : entries) {
            left = Math.min(left, e.px);
            top = Math.min(top, e.py);
            right = Math.max(right, e.px);
            bottom = Math.max(bottom, e.py);
        }
        entries.sort((a, b) -> Integer.compare(b.width, a.width));
        for (Entry e : entries) {
            // Refuse the entire mixed plan before placing anything if a GT machine is unsheltered.
            boolean gt = e.width == 0 && !IdleMachine.basic(e.type);
            if (gt && !site.roof) throw new CommandException("GT machines require a glass roof; no changes");
            double targetX = left == right ? 7.5 : 1 + 13 * (e.px - left) / (right - left);
            double targetZ = top == bottom ? 7.5 : 1 + 13 * (e.py - top) / (bottom - top);
            double best = Double.MAX_VALUE;
            for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
                if (used[x][z]) continue;
                if (gt && !site.allowsMachine(x0 + x, Y, z0 + z)) continue;
                if (e.width == 0 && (((x + z) & 1) != 0 || adjacent(machine, x, z))) continue;
                if (e.width > 0 && adjacent(chest, x, z)) continue;
                if (e.width == 2 && (used[x + 1][z] || adjacent(chest, x + 1, z))) continue;
                double dx = x - targetX, dz = z - targetZ;
                double distance = dx * dx + dz * dz;
                if (distance < best) {
                    best = distance;
                    e.x = x;
                    e.z = z;
                }
            }
            if (e.x == 0) throw new CommandException("No safe space on preview platform; no changes");
            used[e.x][e.z] = true;
            if (e.width == 0) machine[e.x][e.z] = true;
            for (int i = 0; i < e.width; i++) used[e.x + i][e.z] = chest[e.x + i][e.z] = true;
            e.x += x0;
            e.z += z0;
        }
    }

    private boolean clear(Entry e) {
        for (int x = e.x; x < e.x + Math.max(1, e.width); x++) {
            int z = e.z;
            if (world.getBlock(x, Y, z) != Blocks.air || world.getTileEntity(x, Y, z) != null
                || !world.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(x, Y, z, x + 1, Y + 1, z + 1))) return false;
            if (PlatformSite.ground(world.getBlock(x, Y - 1, z)) == null) return false;
            if (e.width > 0 && (world.getBlock(x, Y + 1, z) != Blocks.air
                || world.getBlock(x - 1, Y, z) == Blocks.chest || world.getBlock(x + 1, Y, z) == Blocks.chest
                || world.getBlock(x, Y, z - 1) == Blocks.chest || world.getBlock(x, Y, z + 1) == Blocks.chest)) return false;
        }
        return true;
    }

    private String execute(boolean apply) {
        for (Entry e : entries) {
            if (!clear(e)) {
                blocked++;
                if (firstBlocker == null) firstBlocker = e.x + "," + Y + "," + e.z;
            }
        }
        String stats = "machines=" + machines + " chest=" + singles + " largeChest=" + doubles + " items=" + itemCount
            + " unknownItemKeys=" + unknownItems + " invalidCounts=" + invalidCounts + " overflow=" + overflow
            + " skipped: otherDim=" + otherDim + " undeployed=" + undeployed + " missingPos=" + missingPos
            + " multiblock=" + multi + " unsupported=" + unsupported + " blocked=" + blocked
            + (blocked == 0 ? "" : " first=" + firstBlocker);
        if (!apply) return "GTIdle check (no changes): " + stats;
        if (blocked > 0) throw new CommandException("GTIdle refused (no changes): " + stats);
        int placed = 0;
        for (Entry e : entries) {
            if (!clear(e) || !(e.width > 0 ? placeChest(e) : IdleMachine.place(world, e.x, Y, e.z, e.type, e.energy, e.paused))) {
                throw new CommandException("GTIdle stopped after " + placed + " entries at " + e.x + "," + Y + "," + e.z);
            }
            placed++;
        }
        return "GTIdle applied: " + stats;
    }

    private boolean placeChest(Entry e) {
        TileEntityChest[] halves = new TileEntityChest[e.width];
        int placed = 0;
        boolean done = false;
        try {
            for (int i = 0; i < e.width; i++) {
                int x = e.x + i;
                if (world.getBlock(x, Y, e.z) != Blocks.air || world.getTileEntity(x, Y, e.z) != null
                    || !world.setBlock(x, Y, e.z, Blocks.chest, 0, 3)) return false;
                placed++;
                TileEntity tile = world.getTileEntity(x, Y, e.z);
                if (!(tile instanceof TileEntityChest)) return false;
                halves[i] = (TileEntityChest) tile;
            }
            for (int i = 0; i < e.stacks.size(); i++) halves[i / 27].setInventorySlotContents(i % 27, e.stacks.get(i));
            for (TileEntityChest half : halves) half.markDirty();
            done = true;
            return true;
        } finally {
            if (!done) for (int i = 0; i < placed; i++) {
                if (world.getBlock(e.x + i, Y, e.z) == Blocks.chest) world.setBlockToAir(e.x + i, Y, e.z);
            }
        }
    }
}
