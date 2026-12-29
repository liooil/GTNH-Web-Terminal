package dev.liooil.gtnhwebterminal;

import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import cpw.mods.fml.common.registry.GameRegistry;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

/** One server-thread exchange: a fired clay bucket and a local lava source for a filled bucket. */
final class LavaGather {
    private static final String EMPTY = "IguanaTweaksTConstruct:clayBucketFired";
    private static final String FILLED = "IguanaTweaksTConstruct:clayBucketLava";

    private LavaGather() {}

    static JsonObject run(MinecraftServer server, JsonObject request, UUID uuid, String name) throws ActionProblem {
        if (!Config.allowProgression || uuid == null) throw new ActionProblem(403, "未开启个人开局或未登录");
        if (request.entrySet().size() != 4 || !new JsonPrimitive("foundry.lava").equals(request.get("type"))) {
            throw new ActionProblem(400, "取岩浆只接受冶炼炉控制器坐标");
        }
        int x = coordinate(request, "x"), y = coordinate(request, "y"), z = coordinate(request, "z");
        WorldServer world = server.worldServers == null || server.worldServers.length == 0 ? null : server.worldServers[0];
        if (world == null) throw new ActionProblem(503, "主世界不可用");
        if (!PlotClaims.owns(world, uuid, x >> 4, z >> 4)) throw new ActionProblem(403, "请使用本人地块的冶炼炉");
        Chunk chunk = SnapshotCollector.loadedChunk(world, x >> 4, z >> 4);
        if (chunk == null) throw new ActionProblem(409, "冶炼炉地块未加载");
        checkController(world, chunk, x, y, z);

        BackpackTxn bag = BackpackTxn.open(server, uuid, name);
        fillBucket(bag); // Validate the registry and reserve space before changing the world.
        JsonObject result = new JsonObject();
        result.addProperty("ok", true);
        result.addProperty("type", "foundry.lava");
        result.addProperty("amount", FluidContainerRegistry.BUCKET_VOLUME);
        result.addProperty("item", FILLED);
        result.addProperty("count", 1);

        ChunkPosition source = findSource(chunk);
        if (source == null) throw new ActionProblem(409, "本地块地下 Y=1..12 没有可安全取用的天然岩浆源");
        take(world, chunk, source.chunkPosX, source.chunkPosY, source.chunkPosZ, bag);
        return result;
    }

    static boolean hasSource(Chunk chunk) {
        return findSource(chunk) != null;
    }

    // Never cache a location across requests. Keep the entire safety check in this loaded chunk.
    private static ChunkPosition findSource(Chunk chunk) {
        for (int sy = 12; sy >= 1; sy--) {
            for (int sx = 1; sx < 15; sx++) for (int sz = 1; sz < 15; sz++) {
                if (safeSource(chunk, sx, sy, sz)) return new ChunkPosition(sx, sy, sz);
            }
        }
        return null;
    }

    private static int coordinate(JsonObject request, String key) throws ActionProblem {
        JsonElement value = request.get(key);
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            try {
                return Integer.parseInt(value.getAsString());
            } catch (NumberFormatException ignored) {}
        }
        throw new ActionProblem(400, "控制器坐标必须是整数：" + key);
    }

    private static void checkController(WorldServer world, Chunk chunk, int x, int y, int z) throws ActionProblem {
        int lx = x & 15, lz = z & 15;
        TileEntity tile = chunk.chunkTileEntityMap.get(new ChunkPosition(lx, y, lz));
        if (y != PlatformPlan.Y + 1 || chunk.getBlock(lx, y, lz) != GameRegistry.findBlock("TConstruct", "Smeltery")
            || chunk.getBlockMetadata(lx, y, lz) != 0 || tile == null || tile.isInvalid() || tile.getWorldObj() != world
            || tile.xCoord != x || tile.yCoord != y || tile.zCoord != z
            || !"tconstruct.smeltery.logic.SmelteryLogic".equals(tile.getClass().getName())) {
            throw new ActionProblem(409, "未找到本人地块上的匠魂冶炼炉控制器");
        }
    }

    private static boolean bucket(ItemStack stack, String id) {
        return stack != null && stack.stackSize > 0 && stack.getItemDamage() == 0 && !stack.hasTagCompound()
            && id.equals(Item.itemRegistry.getNameForObject(stack.getItem()));
    }

    private static void fillBucket(BackpackTxn bag) throws ActionProblem {
        int slot = -1;
        for (int i = 0; i < bag.slots.length; i++) {
            if (!bucket(bag.slots[i], EMPTY)) continue;
            slot = i;
            if (bag.slots[i].stackSize == 1) break; // Free a slot even if the backpack is otherwise full.
        }
        if (slot < 0) throw new ActionProblem(409, "取岩浆需要一个已烧制的空陶桶");
        ItemStack empty = bag.slots[slot].splitStack(1);
        if (bag.slots[slot].stackSize == 0) bag.slots[slot] = null;
        FluidStack lava = new FluidStack(FluidRegistry.LAVA, FluidContainerRegistry.BUCKET_VOLUME);
        ItemStack filled = FluidContainerRegistry.fillFluidContainer(lava, empty);
        if (!FluidContainerRegistry.isEmptyContainer(empty) || !bucket(filled, FILLED) || filled.stackSize != 1
            || !lava.isFluidStackIdentical(FluidContainerRegistry.getFluidForFilledItem(filled))) {
            throw new ActionProblem(409, "当前 GTNH 流体注册表不支持用烧制陶桶装一桶岩浆");
        }
        bag.add(filled);
    }

    // 1.7.10 stores no placer history. Require a still source in a pool with only natural surroundings.
    private static boolean safeSource(Chunk chunk, int x, int y, int z) {
        if (chunk.getBlock(x, y, z) != Blocks.lava || chunk.getBlockMetadata(x, y, z) != 0) return false;
        boolean pool = false;
        for (int i = x - 1; i <= x + 1; i++) for (int k = z - 1; k <= z + 1; k++) {
            for (int j = y - 1; j <= y + 1; j++) {
                if (chunk.chunkTileEntityMap.containsKey(new ChunkPosition(i, j, k))) return false;
                Block b = chunk.getBlock(i, j, k);
                if (b == Blocks.lava && chunk.getBlockMetadata(i, j, k) == 0) {
                    if (Math.abs(i - x) + Math.abs(j - y) + Math.abs(k - z) == 1) pool = true;
                } else if (b != Blocks.air && b != Blocks.stone && b != Blocks.bedrock && b != Blocks.dirt
                    && b != Blocks.gravel && !naturalRock(b)) return false;
            }
        }
        return pool;
    }

    // GTNH replaces stone around deep lava pools. Only allow known host rock,
    // never a wildcard for mod blocks; adjacent tile entities remain disallowed.
    private static boolean naturalRock(Block block) {
        String id = Block.blockRegistry.getNameForObject(block);
        return "etfuturum:deepslate".equals(id) || "etfuturum:tuff".equals(id)
            || "gregtech:gt.blockgranites".equals(id);
    }

    private static void take(WorldServer world, Chunk chunk, int x, int y, int z, BackpackTxn bag) throws ActionProblem {
        int wx = (chunk.xPosition << 4) + x, wz = (chunk.zPosition << 4) + z;
        if (world.captureBlockSnapshots || SnapshotCollector.loadedChunk(world, chunk.xPosition, chunk.zPosition) != chunk) {
            throw new ActionProblem(409, "地块状态已变化，请稍后重试");
        }
        try {
            // Client update only. Do not wake neighbouring fluids or trigger adjacent machines.
            if (!world.setBlock(wx, y, wz, Blocks.air, 0, 2) || chunk.getBlock(x, y, z) != Blocks.air) {
                throw new ActionProblem(409, "无法取用岩浆源");
            }
            bag.commit();
        } catch (Throwable failure) {
            try {
                if (chunk.getBlock(x, y, z) == Blocks.air
                    && SnapshotCollector.loadedChunk(world, chunk.xPosition, chunk.zPosition) == chunk) {
                    world.setBlock(wx, y, wz, Blocks.lava, 0, 2);
                }
                if (chunk.getBlock(x, y, z) != Blocks.lava || chunk.getBlockMetadata(x, y, z) != 0) {
                    throw new IllegalStateException("Lava source not restored");
                }
            } catch (Throwable rollback) {
                failure.addSuppressed(rollback);
                GtnhWebTerminal.LOG.error("Lava rollback failed at " + wx + "," + y + "," + wz, failure);
                throw new ActionProblem(500, "岩浆源回滚失败，请联系管理员");
            }
            throw failure;
        }
    }
}
