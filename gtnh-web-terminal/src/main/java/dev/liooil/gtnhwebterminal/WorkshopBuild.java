package dev.liooil.gtnhwebterminal;

import static dev.liooil.gtnhwebterminal.PlatformPlan.Y;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cpw.mods.fml.common.registry.GameRegistry;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.block.Block;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;

/** Server-thread blueprints. Neither the footprint nor the bill of materials comes from the client. */
final class WorkshopBuild {
    private WorkshopBuild() {}

    private enum Kind {
        BENCH("bench", "工作台", Blocks.crafting_table),
        FURNACE("furnace", "熔炉", Blocks.furnace),
        CHEST("chest", "箱子", Blocks.chest),
        CAULDRON("cauldron", "炼药锅", Blocks.cauldron),
        CONTROLLER("smeltery", "冶炼炉控制器", "Smeltery", 0, "SmelteryLogic"),
        TANK("tank", "焦黑储罐", "LavaTank", 0, "LavaTankLogic"),
        DRAIN("drain", "冶炼炉排液口", "Smeltery", 1, "SmelteryDrainLogic"),
        BRICK("brick", "焦黑砖块", "Smeltery", 2, "mantle.blocks.abstracts.MultiServantLogic"),
        FAUCET("faucet", "浇注口", "SearedBlock", 1, "FaucetLogic"),
        BASIN("basin", "浇铸盆", "SearedBlock", 2, "CastingBasinLogic");

        final String id, label;
        final Block block;
        final Item item;
        final int damage;
        final String smelteryTile;

        Kind(String id, String label, Block block) {
            this(id, label, block, 0, null);
        }

        Kind(String id, String label, String name, int damage, String tile) {
            this(id, label, GameRegistry.findBlock("TConstruct", name), damage,
                tile.contains(".") ? tile : "tconstruct.smeltery.logic." + tile);
        }

        Kind(String id, String label, Block block, int damage, String tile) {
            this.id = id;
            this.label = label;
            this.block = block;
            this.damage = damage;
            smelteryTile = tile;
            if (block == null || block == Blocks.air) item = null;
            else item = block == Blocks.cauldron ? Items.cauldron : Item.getItemFromBlock(block);
        }
    }

    private static Kind[] pattern(String blueprint) throws ActionProblem {
        switch (blueprint) {
            case "double_chest": return new Kind[] { Kind.CHEST, Kind.CHEST };
            case "furnace_bank": return new Kind[] { Kind.FURNACE, Kind.FURNACE, Kind.FURNACE };
            case "workshop": return new Kind[] { Kind.BENCH, Kind.FURNACE, Kind.CHEST, Kind.CHEST };
            default:
                for (Kind kind : Kind.values()) {
                    if (kind.smelteryTile == null && kind.id.equals(blueprint)) return new Kind[] { kind };
                }
                throw new ActionProblem(400, "未知建造蓝图");
        }
    }

    private static Cell[] layout(String blueprint, int x, int z, int dx, int dz, int facing) throws ActionProblem {
        if ("smeltery".equals(blueprint)) {
            // Anchor below controller; (dx,dz) points right. The cavity is one step behind it.
            int cx = x - dz, cz = z + dx;
            int side = dx > 0 ? 5 : dx < 0 ? 4 : dz > 0 ? 3 : 2;
            return new Cell[] {
                new Cell(x, Y + 1, z, Kind.CONTROLLER, facing),
                new Cell(cx - dx, Y + 1, cz - dz, Kind.TANK, 0),
                new Cell(cx + dx, Y + 1, cz + dz, Kind.DRAIN, side),
                new Cell(cx, Y, cz, Kind.BRICK, 0),
                new Cell(cx - dz, Y + 1, cz + dx, Kind.BRICK, 0),
                new Cell(cx + 2 * dx, Y + 1, cz + 2 * dz, Kind.FAUCET, side),
                new Cell(cx + 2 * dx, Y, cz + 2 * dz, Kind.BASIN, 0) };
        }
        Kind[] row = pattern(blueprint);
        Cell[] cells = new Cell[row.length];
        for (int i = 0; i < row.length; i++) cells[i] = new Cell(x + i * dx, Y, z + i * dz, row[i], facing);
        return cells;
    }

    private static String text(JsonObject request, String key) throws ActionProblem {
        JsonElement value = request.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new ActionProblem(400, "缺少建造参数：" + key);
        return value.getAsString();
    }

    private static int coordinate(JsonObject request, String key) throws ActionProblem {
        JsonElement value = request.get(key);
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            try {
                int n = Integer.parseInt(value.getAsString());
                if (n >= -30000000 && n < 30000000) return n;
            } catch (NumberFormatException ignored) { /* Do not truncate fractions or wrap large integers. */ }
        }
        throw new ActionProblem(400, "坐标无效：" + key);
    }

    static JsonObject run(MinecraftServer server, JsonObject request, UUID uuid, String name) throws ActionProblem {
        String type = text(request, "type");
        boolean quote = "build.quote".equals(type), remove = "build.remove".equals(type);
        if (!quote && !remove && !"build.place".equals(type)) throw new ActionProblem(400, "未知建造操作");
        if (request.has("remove")) {
            JsonElement flag = request.get("remove");
            if (!flag.isJsonPrimitive() || !flag.getAsJsonPrimitive().isBoolean()
                || (!quote && flag.getAsBoolean() != remove)) throw new ActionProblem(400, "建拆操作不一致");
            remove = flag.getAsBoolean();
        }
        int x = coordinate(request, "x"), z = coordinate(request, "z");
        if (coordinate(request, "y") != Y || (request.has("dim") && coordinate(request, "dim") != 0))
            throw new ActionProblem(400, "只支持主世界平台地面建造");
        String blueprint = text(request, "blueprint"), facing = text(request, "facing");
        int dx = 0, dz = 0, meta;
        switch (facing) {
            case "north": dx = 1; meta = 2; break;
            case "south": dx = -1; meta = 3; break;
            case "west": dz = -1; meta = 4; break;
            case "east": dz = 1; meta = 5; break;
            default: throw new ActionProblem(400, "未知朝向");
        }

        if (server.worldServers == null || server.worldServers.length == 0 || server.worldServers[0] == null)
            throw new ActionProblem(409, "主世界尚未加载");
        WorldServer world = server.worldServers[0];
        PlatformSite site = PlotClaims.owns(world, uuid, x >> 4, z >> 4) ? PlatformSite.at(world, x >> 4, z >> 4) : null;
        if (site == null)
            throw new ActionProblem(403, "请选择自己已加载的平台");
        Cell[] cells = layout(blueprint, x, z, dx, dz, meta);
        boolean smeltery = cells[0].kind == Kind.CONTROLLER;
        Map<Kind, Integer> cost = new EnumMap<>(Kind.class);
        JsonArray blocks = new JsonArray();
        for (Cell cell : cells) {
            blocks.add(cell.describe());
            cost.merge(cell.kind, 1, Integer::sum);
        }
        JsonObject result = cells[0].describe();
        result.addProperty("blueprint", blueprint);
        result.addProperty("facing", facing);
        result.addProperty("remove", remove);
        result.add("blocks", blocks);
        BackpackTxn bag = BackpackTxn.open(server, uuid, name);
        SmelteryFuelCheck check = null;
        if (smeltery && !remove) {
            try {
                check = new SmelteryFuelCheck(LavaGather.hasSource(site.chunk), GlassFoundry.hasStarterFuel(bag.slots));
            } catch (ActionProblem | ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                check = SmelteryFuelCheck.UNAVAILABLE;
            }
            result.add("fuelCheck", check.describe());
            if (!quote) check.requirePlacement(request);
        } else if (quote && !remove && "furnace".equals(blueprint)) {
            result.add("furnaceCheck", furnaceCheck(bag));
        }
        JsonArray materials = new JsonArray();
        result.add("materials", materials);
        String shortage = prepare(bag, cost, remove, materials);
        try {
            if (smeltery && remove) throw new ActionProblem(409, "冶炼炉不支持网页拆除");
            if (check == SmelteryFuelCheck.UNAVAILABLE)
                throw new ActionProblem(409, "无法检查冶炼炉燃料，请刷新后重新核对");
            for (Cell cell : cells) cell.check(world, site, cells, remove);
            if (smeltery) checkClearance(world, site, cells);
            if (shortage != null) throw new ActionProblem(409, shortage);
            if (remove) {
                try {
                    for (Map.Entry<Kind, Integer> entry : cost.entrySet()) {
                        bag.add(new ItemStack(entry.getKey().item, entry.getValue(), 0));
                    }
                } catch (ActionProblem full) {
                    if (full.status != 409) throw full;
                    throw new ActionProblem(409, "背包空间不足，无法完整回收蓝图");
                }
            }
        } catch (ActionProblem problem) {
            if (!quote) throw problem;
            result.addProperty("canBuild", false);
            result.addProperty("reason", problem.getMessage());
            return result;
        }
        result.addProperty("canBuild", true);
        result.addProperty("reason", "");
        if (!quote) apply(world, site, cells, remove, bag);
        return result;
    }

    // The slot-based recipe guide cannot query inputs the player has yet to make.
    private static JsonObject furnaceCheck(BackpackTxn bag) {
        JsonObject out = new JsonObject();
        try {
            Item clay = GameRegistry.findItem("IguanaTweaksTConstruct", "clayBucketUnfired");
            addSmelting(out, "cobblestone", new ItemStack(Blocks.cobblestone));
            if (clay != null) addSmelting(out, "clayBucketUnfired", new ItemStack(clay));
            for (ItemStack stack : bag.slots) {
                if (stack == null || stack.hasTagCompound() || stack.getItem() != Item.getItemFromBlock(Blocks.log)
                    || stack.getItemDamage() != 0) continue;
                out.addProperty("oakBurnTicks", TileEntityFurnace.getItemBurnTime(stack.copy()));
                break;
            }
            out.addProperty("available", true);
        } catch (RuntimeException | LinkageError unavailable) {
            // A failing mod hook must not prevent quoting a vanilla furnace.
            out.addProperty("available", false);
        }
        return out;
    }

    private static void addSmelting(JsonObject out, String key, ItemStack input) {
        ItemStack product = FurnaceRecipes.smelting().getSmeltingResult(input);
        if (product != null && product.stackSize > 0) out.add(key, RecipeBook.item(product, product.stackSize));
    }

    // Debit only plain stacks on the detached copy. Named and otherwise tagged items are never flattened.
    private static String prepare(BackpackTxn bag, Map<Kind, Integer> cost, boolean remove, JsonArray materials)
        throws ActionProblem {
        String shortage = null;
        for (Map.Entry<Kind, Integer> entry : cost.entrySet()) {
            Kind kind = entry.getKey();
            if (kind.item == null) throw new ActionProblem(409, "物品未注册：" + kind.label);
            int need = entry.getValue(), have = 0, missing = remove ? 0 : need;
            for (int i = 0; i < bag.slots.length; i++) {
                ItemStack stack = bag.slots[i];
                if (stack == null || stack.getItem() != kind.item || stack.getItemDamage() != kind.damage
                    || stack.hasTagCompound()) continue;
                have += stack.stackSize;
                int take = Math.min(stack.stackSize, missing);
                stack.stackSize -= take;
                missing -= take;
                if (stack.stackSize == 0) bag.slots[i] = null;
            }
            if (missing > 0 && shortage == null) shortage = "背包还缺普通" + kind.label + " × " + missing;
            JsonObject material = new JsonObject();
            material.addProperty("item", Item.itemRegistry.getNameForObject(kind.item));
            material.addProperty("meta", kind.damage);
            material.addProperty("name", kind.label);
            material.addProperty("need", need);
            material.addProperty("have", have);
            material.addProperty("missing", missing);
            materials.add(material);
        }
        return shortage;
    }

    private static final int[][] SIDES = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };

    private static final class Cell {
        final int x, y, z, meta, facing;
        final Kind kind;
        int oldMeta;
        NBTTagCompound oldTile;

        Cell(int x, int y, int z, Kind kind, int facing) {
            this.y = y;
            this.facing = facing;
            this.x = x;
            this.z = z;
            this.kind = kind;
            meta = kind == Kind.FURNACE || kind == Kind.CHEST ? facing : kind.damage;
        }

        JsonObject describe() {
            JsonObject result = new JsonObject();
            result.addProperty("x", x);
            result.addProperty("y", y);
            result.addProperty("z", z);
            result.addProperty("kind", kind.id);
            return result;
        }

        ActionProblem conflict(String message) {
            return new ActionProblem(409, message + " (" + x + ", " + y + ", " + z + ")");
        }

        // World.getTileEntity lazily creates missing containers; a quote must never do that.
        TileEntity tile(PlatformSite site) {
            return (TileEntity) site.chunk.chunkTileEntityMap.get(new ChunkPosition(x & 15, y, z & 15));
        }

        void check(WorldServer world, PlatformSite site, Cell[] cells, boolean remove) throws ActionProblem {
            if ((x >> 4) != site.cx || (z >> 4) != site.cz || !site.allowsBasic(x, y, z))
                throw conflict("蓝图须在同一平台围栏内，避开火把");
            Block actual = world.getBlock(x, y, z);
            TileEntity tile = tile(site);
            if (remove) {
                if (actual == Blocks.lit_furnace) throw conflict("请先等熔炉熄火");
                if (actual != kind.block) throw conflict("这里不是" + kind.label);
                checkEmpty(world, tile);
            } else {
                if (actual != Blocks.air || tile != null || !world.checkNoEntityCollision(
                    AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1))) throw conflict("位置已占用");
                if (kind == Kind.CHEST && world.getBlock(x, y + 1, z) != Blocks.air)
                    throw conflict("箱子上方需要留空");
            }
            if (kind != Kind.CHEST) return;
            // Vanilla auto-joins chests and rewrites the facing of an existing neighbour.
            for (int[] side : SIDES) {
                int nx = x + side[0], nz = z + side[1];
                if (world.getBlock(nx, y, nz) != Blocks.chest) continue;
                boolean paired = false;
                for (Cell cell : cells) {
                    if (cell.kind == Kind.CHEST && cell.x == nx && cell.z == nz) paired = true;
                }
                if (!paired) throw conflict(remove ? "请用双箱蓝图整体回收" : "请与已有箱子留出间隔");
            }
        }

        TileEntity verifyPart(WorldServer world, PlatformSite site) throws ActionProblem {
            TileEntity tile = tile(site);
            if (world.getBlock(x, y, z) != kind.block || world.getBlockMetadata(x, y, z) != meta
                || tile == null || !kind.smelteryTile.equals(tile.getClass().getName()) || tile.isInvalid()
                || tile.getWorldObj() != world || tile.xCoord != x || tile.yCoord != y || tile.zCoord != z)
                throw conflict(kind.label + "验收失败");
            return tile;
        }

        void checkEmpty(WorldServer world, TileEntity tile) throws ActionProblem {
            if (meta == 0) {
                if (tile != null || world.getBlockMetadata(x, y, z) != 0)
                    throw conflict(kind == Kind.CAULDRON ? "请先排空炼药锅" : "工作台状态异常");
                return;
            }
            Class<?> expected = kind == Kind.CHEST ? TileEntityChest.class : TileEntityFurnace.class;
            if (tile == null || tile.getClass() != expected || tile.isInvalid() || tile.getWorldObj() != world
                || tile.xCoord != x || tile.yCoord != y || tile.zCoord != z) throw conflict("容器实体异常");
            IInventory inventory = (IInventory) tile;
            if (inventory.hasCustomInventoryName()) throw conflict("不能回收已命名的容器");
            for (int i = 0; i < inventory.getSizeInventory(); i++) {
                if (inventory.getStackInSlot(i) != null) throw conflict("请先清空" + kind.label);
            }
            if (kind == Kind.CHEST) {
                if (((TileEntityChest) tile).numPlayersUsing != 0) throw conflict("请先关闭箱子");
            } else {
                TileEntityFurnace furnace = (TileEntityFurnace) tile;
                if (furnace.furnaceBurnTime != 0 || furnace.furnaceCookTime != 0) throw conflict("熔炉尚未停止");
            }
            for (Object raw : world.playerEntities) {
                EntityPlayer player = (EntityPlayer) raw;
                if (player.openContainer != null && player.openContainer.getSlotFromInventory(inventory, 0) != null)
                    throw conflict("请先关闭容器");
            }
        }

        void capture(WorldServer world, PlatformSite site) {
            oldMeta = world.getBlockMetadata(x, y, z);
            TileEntity tile = tile(site);
            if (tile != null) {
                oldTile = new NBTTagCompound();
                tile.writeToNBT(oldTile);
            }
        }

        void orient(WorldServer world, int value) throws ActionProblem {
            if (world.getBlock(x, y, z) != kind.block) throw conflict("方块验收失败");
            if (world.getBlockMetadata(x, y, z) != value
                && !world.setBlockMetadataWithNotify(x, y, z, value, 2)) throw conflict("设置朝向失败");
        }
    }

    // The native validator binds even partial rings as servants. Reserve the air in its upward
    // probe as well as the cavity and the spaces below the four walls (e.g. chest lids).
    private static void checkClearance(WorldServer world, PlatformSite site, Cell[] cells) throws ActionProblem {
        for (Cell wall : cells) {
            if (wall.kind == Kind.FAUCET || wall.kind == Kind.BASIN) continue;
            for (int y = Y; y <= Y + 2; y++) {
                if (y == wall.y) continue;
                Cell space = new Cell(wall.x, y, wall.z, wall.kind, 0);
                space.check(world, site, cells, false);
            }
        }
    }

    private static void formSmeltery(WorldServer world, PlatformSite site, Cell[] cells) throws ActionProblem {
        checkClearance(world, site, cells);
        try {
            for (Cell cell : cells) {
                TileEntity tile = cell.verifyPart(world, site);
                if (cell.facing == 0) continue;
                // Mantle passes yaw * 4. The int overload is a no-op on controller and drain.
                float yaw = cell.facing == 2 ? 0 : cell.facing == 5 ? 90 : cell.facing == 3 ? 180 : 270;
                Class<?> type = tile.getClass();
                type.getMethod("setDirection", float.class, float.class, EntityLivingBase.class)
                    .invoke(tile, yaw * 4, 0F, null);
                if (((Number) type.getMethod("getRenderDirection").invoke(tile)).intValue() != cell.facing)
                    throw cell.conflict("冶炼炉部件朝向错误");
            }
            TileEntity controller = cells[0].tile(site);
            Class<?> type = controller.getClass();
            type.getMethod("checkValidPlacement").invoke(controller);
            if (!type.getField("validStructure").getBoolean(controller)
                || type.getField("layers").getInt(controller) != 1
                || ((IInventory) controller).getSizeInventory() != 1) throw cells[0].conflict("冶炼炉未成型");
        } catch (ReflectiveOperationException | LinkageError failure) {
            GtnhWebTerminal.LOG.error("TConstruct smeltery placement failed", failure);
            throw new ActionProblem(409, "匠魂冶炼炉初始化失败");
        }
    }

    private static void apply(WorldServer world, PlatformSite site, Cell[] cells, boolean remove, BackpackTxn bag)
        throws ActionProblem {
        if (world.captureBlockSnapshots || world.restoringBlockSnapshots) throw new ActionProblem(409, "世界忙，请稍后重试");
        for (Cell cell : cells) cell.capture(world, site);
        int attempted = 0;
        boolean committed = false;
        try {
            for (Cell cell : cells) {
                cell.check(world, site, cells, remove);
                attempted++;
                if (!world.setBlock(cell.x, cell.y, cell.z, remove ? Blocks.air : cell.kind.block,
                    remove ? 0 : cell.meta, 2))
                    throw cell.conflict("写入方块失败");
            }
            // A furnace or the second half of a chest can change metadata during onBlockAdded.
            if (cells[0].kind == Kind.CONTROLLER) formSmeltery(world, site, cells);
            else if (!remove) for (Cell cell : cells) cell.orient(world, cell.meta);
            for (Cell cell : cells) {
                if (remove) {
                    if (world.getBlock(cell.x, cell.y, cell.z) != Blocks.air || cell.tile(site) != null)
                        throw cell.conflict("回收验收失败");
                } else if (cell.kind.smelteryTile != null) {
                    cell.verifyPart(world, site).markDirty();
                    world.markBlockForUpdate(cell.x, cell.y, cell.z);
                } else {
                    cell.check(world, site, cells, true);
                    if (world.getBlockMetadata(cell.x, cell.y, cell.z) != cell.meta) throw cell.conflict("朝向验收失败");
                }
            }
            bag.commit();
            committed = true;
        } finally {
            if (!committed) rollback(world, site, cells, attempted, remove);
        }
    }

    private static void rollback(WorldServer world, PlatformSite site, Cell[] cells, int attempted, boolean remove)
        throws ActionProblem {
        boolean failed = false;
        // Restore all blocks before restoring metadata and NBT: a chest can rotate its other half.
        for (int i = attempted - 1; i >= 0; i--) {
            Cell cell = cells[i];
            try {
                Block before = remove ? cell.kind.block : Blocks.air;
                Block current = world.getBlock(cell.x, cell.y, cell.z);
                if (current == before) continue;
                if ((cell.kind.smelteryTile != null && world.getBlockMetadata(cell.x, cell.y, cell.z) != cell.meta)
                    || current != (remove ? Blocks.air : cell.kind.block)
                    || !world.setBlock(cell.x, cell.y, cell.z, before, cell.oldMeta, 2)) throw cell.conflict("方块回滚失败");
            } catch (Exception failure) {
                failed = true;
                GtnhWebTerminal.LOG.error("Workshop rollback failed at " + cell.describe(), failure);
            }
        }
        for (int i = 0; i < attempted; i++) {
            Cell cell = cells[i];
            try {
                if (remove) cell.orient(world, cell.oldMeta);
                TileEntity tile = cell.tile(site);
                if (cell.oldTile != null && tile != null) {
                    tile.readFromNBT(cell.oldTile);
                    tile.updateContainingBlockInfo();
                    world.markBlockForUpdate(cell.x, cell.y, cell.z);
                }
                if (world.getBlock(cell.x, cell.y, cell.z) != (remove ? cell.kind.block : Blocks.air)
                    || world.getBlockMetadata(cell.x, cell.y, cell.z) != cell.oldMeta
                    || (tile == null) != (cell.oldTile == null)) throw cell.conflict("回滚验收失败");
            } catch (Exception failure) {
                failed = true;
                GtnhWebTerminal.LOG.error("Workshop restore failed at " + cell.describe(), failure);
            }
        }
        if (failed) throw new ActionProblem(500, "建造回滚异常，请联系服主检查平台");
    }
}
