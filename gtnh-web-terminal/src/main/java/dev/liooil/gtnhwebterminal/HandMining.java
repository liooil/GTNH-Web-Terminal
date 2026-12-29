package dev.liooil.gtnhwebterminal;

import java.io.IOException;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import com.google.gson.JsonObject;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

/** A hold is an expiring server-tick lease, not a background producer. */
public final class HandMining {
    private static final Map<UUID, Task> TASKS = new HashMap<>();
    private static final int TIMEOUT_TICKS = 20;
    private static final int MAX_CREDIT = 6; // Even the fastest item requires multiple live heartbeats.
    private static final Random WEAR = new Random();
    private static long ticks;

    private HandMining() {}

    public static synchronized void reset() {
        TASKS.clear();
        ticks = 0;
    }

    static synchronized boolean busy(UUID uuid) { return TASKS.containsKey(uuid); }

    public static synchronized void cancel(UUID uuid) {
        TASKS.remove(uuid);
    }

    /** Exactly once per server END tick. No heartbeat means no inventory changes, ever. */
    public static synchronized void tick(MinecraftServer server) {
        ticks++;
        TASKS.values().removeIf(t -> ticks - t.heartbeat >= TIMEOUT_TICKS);
    }

    public static synchronized JsonObject run(MinecraftServer server, JsonObject request, UUID uuid, String name)
        throws ActionProblem {
        if (uuid == null) throw new ActionProblem(401, "请先登录");
        try {
            return dispatch(server, request, uuid, name);
        } catch (IOException | com.google.gson.JsonParseException e) {
            throw new ActionProblem(500, "探索记录读写失败，请刷新核对，勿重复采集");
        }
    }

    private static MiningStore store(MinecraftServer server, UUID uuid) {
        return new MiningStore(server.worldServers[0].getSaveHandler().getWorldDirectory().toPath(), uuid);
    }

    private static int number(JsonObject request, String key) throws ActionProblem {
        try {
            int value = Integer.parseInt(field(request, key));
            if (value >= 0) return value;
        } catch (NumberFormatException ignored) {}
        throw new ActionProblem(400, "无效参数：" + key);
    }

    private static JsonObject dispatch(MinecraftServer server, JsonObject request, UUID uuid, String name)
        throws ActionProblem, IOException {
        Task task = TASKS.get(uuid);
        String type = field(request, "type");
        if ("mine.stop".equals(type) || "mine.reset".equals(type)) {
            if (task != null && task.id.equals(field(request, "id"))) cancel(uuid);
            JsonObject idle = new JsonObject();
            idle.addProperty("state", "idle");
            idle.addProperty("active", false);
            return idle;
        }
        if ("mine.list".equals(type)) return store(server, uuid).list(
            request.has("before") ? number(request, "before") : Integer.MAX_VALUE);
        if ("mine.read".equals(type)) {
            MiningRegion record = store(server, uuid).read(number(request, "region"));
            if (record.removed) throw new ActionProblem(404, "记录已移除");
            return record.view();
        }
        if (SpiderHunt.blocksMining(uuid)) {
            cancel(uuid);
            throw new ActionProblem(409, "冒险战斗中，请先逃跑或击败敌人再采集");
        }
        if ("mine.heartbeat".equals(type) || "mine.tick".equals(type)) {
            if (task == null || !task.id.equals(field(request, "id"))) {
                throw new ActionProblem(404, "采集已结束或超时，请重新按住");
            }
            if (task.sequenced) {
                int seq = number(request, "seq");
                if (seq != task.seq + 1) throw new ActionProblem(409, "采集心跳过期，请松手刷新");
                task.seq = seq;
            }
            task.progress += (int) Math.min(MAX_CREDIT, ticks - task.heartbeat);
            task.heartbeat = ticks;
            if (task.progress < task.required) return task.status(false);

            // Fail closed: neither a full backpack, changed tool nor a mod exception leaves a payable task.
            TASKS.remove(uuid);
            boolean done = task.collect(server, uuid, name);
            if (!done) TASKS.put(uuid, task);
            return task.status(done);
        }
        if (task != null) throw new ActionProblem(409, "已有采集任务，请先松开");
        if ("mine.explore".equals(type)) {
            return store(server, uuid).explore(number(request, "latest"), UUID.randomUUID().getLeastSignificantBits()).view();
        }
        if ("mine.remove".equals(type)) {
            store(server, uuid).remove(number(request, "region"), number(request, "revision"));
            JsonObject removed = new JsonObject();
            removed.addProperty("removed", true);
            return removed;
        }
        if (!"mine.start".equals(type)) throw new ActionProblem(400, "未知采集操作");
        String key = field(request, "resource");
        boolean digging = "dig".equals(key);
        Resource resource = digging ? Resource.COBBLESTONE : Resource.parse(key);
        MiningRegion record = null;
        String face = key;
        int level = 0;
        if (digging || resource == Resource.LOG || resource == Resource.REEDS || resource == Resource.CLAY) {
            if (!request.has("region")) throw new ActionProblem(409, "请先探索 48×48 并选择区域");
            record = store(server, uuid).current(number(request, "region"), number(request, "revision"));
            if (resource == Resource.LOG) face = "log:" + number(request, "wood");
            if (digging) {
                face = field(request, "face");
                if ("along".equals(face)) level = number(request, "level");
                else if (!"down".equals(face) && !face.startsWith("out:")) throw new ActionProblem(400, "无效矿面");
            }
            if (record.target(face, level) == null) throw new ActionProblem(409, "当前没有可采目标");
        }
        int slot = -1;
        if (request.has("toolSlot")) {
            try {
                slot = Integer.parseInt(field(request, "toolSlot"));
            } catch (NumberFormatException ex) {
                throw new ActionProblem(400, "工具栏位无效");
            }
        }
        BackpackTxn bag = BackpackTxn.open(server, uuid, name);
        if (slot < -1 || slot >= bag.slots.length) throw new ActionProblem(400, "工具栏位无效");
        ItemStack tool = slot < 0 ? null : bag.slots[slot];
        if (slot >= 0 && tool == null) throw new ActionProblem(409, "工具栏位为空");
        if (record != null && slot >= 0 && !request.has("toolStamp")) throw new ActionProblem(400, "请重新选择工具");
        if (request.has("toolStamp") && !SlotStamp.of(tool).equals(field(request, "toolStamp"))) {
            throw new ActionProblem(409, "工具已变动，请重新选择");
        }
        validate(resource, tool);
        task = new Task(resource, slot, tool);
        task.record = record;
        task.face = face;
        task.level = level;
        task.sequenced = record != null || request.has("seq");
        if (task.sequenced && number(request, "seq") != 0) throw new ActionProblem(400, "请重新按住");
        task.checkOre(tool);
        TASKS.put(uuid, task);
        return task.status(false);
    }

    private static String field(JsonObject request, String key) throws ActionProblem {
        if (!request.has(key) || !request.get(key).isJsonPrimitive()) throw new ActionProblem(400, "无效参数：" + key);
        return request.get(key).getAsString();
    }

    private enum Resource {
        LOG(Blocks.log, "axe", 24), GRAVEL(Blocks.gravel, "shovel", 18),
        REEDS(Blocks.reeds, null, 12), SAND(Blocks.sand, "shovel", 12),
        DIRT(Blocks.dirt, "shovel", 12), CLAY(Blocks.clay, "shovel", 18),
        WATER(Blocks.water, null, 24), COBBLESTONE(Blocks.cobblestone, "pickaxe", 24);

        final Block block;
        final String toolClass;
        final int duration;

        Resource(Block block, String toolClass, int duration) {
            this.block = block;
            this.toolClass = toolClass;
            this.duration = duration;
        }

        String key() { return name().toLowerCase(Locale.ROOT); }

        static Resource parse(String value) throws ActionProblem {
            for (Resource r : values()) if (r.key().equals(value)) return r;
            throw new ActionProblem(400, "不支持此地表方块");
        }

        ItemStack drop(Random random) throws ActionProblem {
            if (this == WATER) throw new AssertionError("Water requires a container");
            // The virtual gravel deposit supplies gravel for crafting flint. Clay and
            // reeds instead use the block's zero-fortune item and quantity contracts.
            if (this != CLAY && this != REEDS) return new ItemStack(block);
            Item item = block.getItemDropped(0, random, 0);
            int count = block.quantityDropped(random);
            if (item == null || count <= 0) throw new ActionProblem(409, "方块未提供有效掉落");
            return new ItemStack(item, count, block.damageDropped(0));
        }
    }

    // GT generated tools encode identity in metadata and require a separate damage API.
    // Only accept starter tools whose Forge damage and harvest contracts are known.
    private static void validate(Resource resource, ItemStack tool) throws ActionProblem {
        if (resource == Resource.WATER) {
            if (tool == null || tool.stackSize <= 0 || tool.getItemDamage() != 0 || tool.hasTagCompound()
                || !"IguanaTweaksTConstruct:clayBucketFired".equals(Item.itemRegistry.getNameForObject(tool.getItem()))) {
                throw new ActionProblem(409, "取水需要烧制过的空陶桶");
            }
            return;
        }
        if (tool == null) {
            if (resource == Resource.COBBLESTONE) throw new ActionProblem(409, "圆石需要一把未损坏的镐");
            return;
        }
        String id = Item.itemRegistry.getNameForObject(tool.getItem());
        if (id == null || resource.toolClass == null || !tool.isItemStackDamageable() || tool.stackSize != 1) {
            throw new ActionProblem(409, "请选择合适的采集工具");
        }
        id = id.toLowerCase(Locale.ROOT);
        if (id.startsWith("tconstruct:")) {
            String expected = "axe".equals(resource.toolClass) ? "hatchet" : resource.toolClass;
            if (!id.equals("tconstruct:" + expected)) throw new ActionProblem(409, "工具类型不匹配");
            NBTTagCompound root = tool.getTagCompound();
            if (root == null || !root.hasKey("InfiTool", 10)) throw new ActionProblem(409, "匠魂工具数据缺失");
            NBTTagCompound stats = root.getCompoundTag("InfiTool");
            int used = stats.getInteger("Damage");
            if (stats.getBoolean("Broken") || !stats.hasKey("Damage", 99) || used < 0
                || used >= stats.getInteger("TotalDurability")) throw new ActionProblem(409, "匠魂工具已损坏或数据无效");
        } else if (!id.startsWith("minecraft:") || tool.getItemDamage() < 0 || tool.getItemDamage() >= tool.getMaxDamage()) {
            throw new ActionProblem(409, "工具已损坏或不支持");
        }
        if (!tool.getItem().getToolClasses(tool).contains(resource.toolClass)
            || (resource == Resource.COBBLESTONE && tool.getItem().getHarvestLevel(tool, "pickaxe")
                < Math.max(0, Blocks.cobblestone.getHarvestLevel(0)))) {
            throw new ActionProblem(409, "工具类型或采掘等级不匹配");
        }
    }

    private static final class Task {
        final String id = UUID.randomUUID().toString();
        final Resource resource;
        final int slot, required;
        long heartbeat = ticks;
        ItemStack expected;
        int progress, completed, collected, seq, level;
        boolean sequenced;
        String face, last = "", reason;
        MiningRegion record;

        boolean digging() { return record != null && resource == Resource.COBBLESTONE; }

        List<ItemStack> checkOre(ItemStack tool) throws ActionProblem {
            if (!digging()) return null;
            String material = record.target(face, level);
            if (!MiningRegion.ore(material)) return null;
            String source = record.source(face);
            int pos = "down".equals(source) ? record.depth : "along".equals(source)
                ? record.positions.getOrDefault(level, 0) : record.left.get(source);
            return MiningOre.harvest(material, tool, record.salt ^ ((long) source.hashCode() << 32)
                ^ ((long) level << 20) ^ pos);
        }

        Task(Resource resource, int slot, ItemStack tool) {
            this.resource = resource;
            this.slot = slot;
            this.expected = tool;
            this.required = tool == null ? resource.duration : Math.max(8, resource.duration / 2);
        }

        boolean collect(MinecraftServer server, UUID uuid, String name) throws ActionProblem, IOException {
            BackpackTxn bag = BackpackTxn.open(server, uuid, name);
            boolean broken = false;
            List<ItemStack> ores = null;
            if (slot >= 0) {
                ItemStack tool = bag.slots[slot];
                if (!ItemStack.areItemStacksEqual(expected, tool)) throw new ActionProblem(409, "工具已变动，请重新选择");
                validate(resource, tool);
                ores = checkOre(tool);
                if (resource == Resource.WATER) {
                    // One timed fill. Only the registered bucket conversion may create a filled item.
                    ItemStack unit = tool.splitStack(1);
                    if (tool.stackSize == 0) bag.slots[slot] = null;
                    FluidStack water = new FluidStack(FluidRegistry.WATER, FluidContainerRegistry.BUCKET_VOLUME);
                    ItemStack filled = FluidContainerRegistry.fillFluidContainer(water, unit);
                    if (filled == null || filled.stackSize != 1 || !"IguanaTweaksTConstruct:clayBucketWater"
                        .equals(Item.itemRegistry.getNameForObject(filled.getItem()))) {
                        throw new ActionProblem(409, "服务器未注册陶桶装水");
                    }
                    bag.add(filled);
                    bag.commit();
                    QuestEvents.harvested();
                    collected += filled.stackSize;
                    completed++;
                    progress = 0;
                    return true;
                }
                // Forge dispatches setDamage to ToolCore → AbilityHelper.damageTool (including reinforcement).
                // Its displayed damage is a percentage, never an NBT wear counter.
                boolean destroyed = tool.attemptDamageItem(1, WEAR);
                NBTTagCompound tag = tool.getTagCompound();
                if (tag != null && tag.hasKey("InfiTool", 10)) {
                    NBTTagCompound stats = tag.getCompoundTag("InfiTool");
                    broken = stats.getBoolean("Broken") || stats.getInteger("Damage") >= stats.getInteger("TotalDurability");
                    if (broken) stats.setBoolean("Broken", true); // Keep the repairable tool.
                } else if (destroyed || tool.getItemDamage() >= tool.getMaxDamage()) {
                    bag.slots[slot] = null;
                    broken = true;
                }
            }
            last = "";
            int amount = 0;
            if (ores != null) {
                for (ItemStack stack : ores) {
                    bag.add(stack);
                    amount += stack.stackSize;
                    last += (last.isEmpty() ? "" : "、") + GtnhI18n.item(stack) + " ×" + stack.stackSize;
                }
            } else {
                ItemStack drop = resource.drop(server.worldServers[0].rand);
                if (resource == Resource.LOG) {
                    int wood = Integer.parseInt(face.substring(4));
                    drop = new ItemStack(wood < 4 ? Blocks.log : Blocks.log2, 1, wood % 4);
                }
                bag.add(drop);
                amount = drop.stackSize;
                last = GtnhI18n.item(drop) + " ×" + amount;
            }
            boolean end = false;
            if (record != null) {
                boolean exhausted = record.exhausted;
                end = record.take(face, level);
                if (end) reason = !exhausted && record.exhausted ? "这条矿脉已采尽"
                    : digging() ? "这一面已采完" : "本区这项材料已采完";
                store(server, uuid).commit(record, bag::commit);
            } else bag.commit();
            QuestEvents.harvested();
            collected += amount;
            completed++;
            progress = 0;
            if (slot >= 0 && !broken) expected = bag.slots[slot].copy();
            if (broken) reason = "工具已损坏";
            return broken || end;
        }

        JsonObject status(boolean done) {
            JsonObject out = new JsonObject();
            out.addProperty("id", id);
            out.addProperty("resource", digging() ? "dig" : resource.key());
            if (record != null && progress == 0) out.add("region", record.view());
            if (!last.isEmpty()) out.addProperty("last", last);
            out.addProperty("active", !done);
            out.addProperty("done", done);
            out.addProperty("state", done ? "complete" : "mining");
            if (done) out.addProperty("reason", resource == Resource.WATER ? "已装满一桶水" : reason);
            out.addProperty("progress", progress);
            out.addProperty("progressMax", required);
            out.addProperty("completed", completed); // blocks, or a single bucket fill
            out.addProperty("collected", collected); // actual items committed
            return out;
        }
    }
}
