package dev.liooil.gtnhwebterminal;

import static dev.liooil.gtnhwebterminal.PlatformPlan.Y;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Personal or shared workshop. The browser never supplies block IDs or prices. */
final class PlatformBuild {
    private PlatformBuild() {}

    static JsonObject run(MinecraftServer server, UUID uuid, String name, boolean apply, int cx, int cz,
        boolean upgrade, String material, boolean roof, String lighting, String glassType) throws ActionProblem {
        WorldServer world = server.worldServers[0];
        if (apply && !Config.allowPlatformBuild) throw new ActionProblem(403, "服主未开启区块建造");
        Block floor;
        switch (material) {
            case "grass": floor = Blocks.grass; break;
            case "dirt": floor = Blocks.dirt; break;
            case "cobblestone": floor = Blocks.cobblestone; break;
            case "planks": floor = Blocks.planks; break;
            default: throw new ActionProblem(400, "不支持的地板");
        }
        boolean glow = "glowstone".equals(lighting);
        if (glow ? !roof : !"torch".equals(lighting)) throw new ActionProblem(400, "照明与顶棚不匹配");
        if (!PlotClaims.permits(world, uuid, cx, cz, upgrade)) {
            throw new ActionProblem(403, "只能给自己的平台补顶，或沿其四边扩建空区块");
        }
        PlatformSite site = PlatformSite.at(world, cx, cz);
        if (site == null || !site.available(world, upgrade) || (upgrade && (!roof || glow || site.floor != floor))) {
            throw new ActionProblem(409, "区块不可用，请刷新后重选。补顶仅支持在原地板上加玻璃");
        }
        Block glass = Blocks.glass;
        if ("clear".equals(glassType) && roof && Config.allowProgression) {
            glass = PlatformPlan.clearGlass();
            if (glass == null || glass == Blocks.air || !glass.getMaterial().blocksMovement())
                throw new ActionProblem(409, "未注册可防雨的匠魂透明玻璃");
        } else if (!"vanilla".equals(glassType)) throw new ActionProblem(400, "顶棚材质无效");
        PlatformPlan plan = new PlatformPlan(floor, roof, glow, glass);
        Map<Block, Integer> cost = plan.materials(upgrade);
        PlatformPayment payment = PlatformPayment.prepare(server, uuid, name, cost);
        JsonObject result = new JsonObject();
        result.addProperty("floor", PlatformPlan.floorKey(plan.floor));
        result.add("cost", counts(cost));
        result.add("missing", counts(payment.missing()));
        result.addProperty("capacity", plan.capacity());
        result.addProperty("enabled", Config.allowPlatformBuild);
        if (!apply) return result;
        if (!payment.missing().isEmpty()) throw new ActionProblem(409, "背包材料不足，请重新核算");
        place(world, site, plan, upgrade, payment, uuid);
        return result;
    }

    static void starter(WorldServer world, UUID uuid, PlatformSite site) throws ActionProblem {
        place(world, site, PlatformPlan.STARTER, false, null, uuid);
    }

    private static JsonObject counts(Map<Block, Integer> materials) {
        JsonObject result = new JsonObject();
        for (Map.Entry<Block, Integer> entry : materials.entrySet()) {
            String id = Block.blockRegistry.getNameForObject(entry.getKey());
            result.addProperty(entry.getKey() == PlatformPlan.clearGlass() ? "clearGlass"
                : id.substring("minecraft:".length()), entry.getValue());
        }
        return result;
    }

    private static void place(WorldServer world, PlatformSite site, PlatformPlan plan, boolean upgrade,
        PlatformPayment payment, UUID uuid) throws ActionProblem {
        int x0 = site.cx << 4, z0 = site.cz << 4;
        List<ChunkCoordinates> targets = new ArrayList<>();
        for (int dy = upgrade ? PlatformPlan.ROOF : -1; dy <= PlatformPlan.ROOF; dy++) {
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                if (plan.at(x, dy, z) == Blocks.air) continue;
                int px = x0 + x, py = Y + dy, pz = z0 + z;
                if (world.getBlock(px, py, pz) != Blocks.air || world.getTileEntity(px, py, pz) != null
                    || !world.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(px, py, pz, px+1, py+1, pz+1))) {
                    throw new ActionProblem(409, "建造位置被占用：" + px + "," + py + "," + pz);
                }
                targets.add(new ChunkCoordinates(px, py, pz));
            }
        }
        int attempted = 0;
        boolean paid = false;
        try {
            for (ChunkCoordinates pos : targets) {
                int x = pos.posX, y = pos.posY, z = pos.posZ;
                Block b = plan.at(x - x0, y - Y, z - z0);
                if (world.getBlock(x, y, z) != Blocks.air || world.getTileEntity(x, y, z) != null)
                    throw new ActionProblem(409, "建造区域发生变化");
                attempted++;
                if (!world.setBlock(x, y, z, b, b == Blocks.torch ? 5 : 0, 2))
                    throw new ActionProblem(409, "方块放置失败");
            }
            for (ChunkCoordinates p : targets) {
                Block expected = plan.at(p.posX - x0, p.posY - Y, p.posZ - z0);
                if (world.getBlock(p.posX, p.posY, p.posZ) != expected)
                    throw new ActionProblem(409, "方块验收失败");
            }
            if (!upgrade) PlotClaims.commit(world, uuid, site, payment);
            else {
                if (!PlotClaims.permits(world, uuid, site.cx, site.cz, true))
                    throw new ActionProblem(409, "申领已变化");
                payment.commit();
            }
            paid = true;
        } finally {
            if (!paid) {
                // Remove torches before supports. Only undo our own air-to-block writes.
                while (attempted > 0) {
                    ChunkCoordinates p = targets.get(--attempted);
                    int x = p.posX, y = p.posY, z = p.posZ;
                    try {
                        if (world.getBlock(x, y, z) == plan.at(x - x0, y - Y, z - z0)
                            && !world.setBlock(x, y, z, Blocks.air, 0, 2)) {
                            GtnhWebTerminal.LOG.error("Platform rollback failed at {}", p);
                        }
                    } catch (RuntimeException failure) {
                        GtnhWebTerminal.LOG.error("Could not restore platform at " + p, failure);
                    }
                }
            }
        }
    }
}
