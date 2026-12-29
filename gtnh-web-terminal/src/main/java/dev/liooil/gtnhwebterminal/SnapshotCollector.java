package dev.liooil.gtnhwebterminal;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.recipe.RecipeMap;
import net.minecraft.block.Block;
import java.util.UUID;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

/**
 * Builds a small, versioned projection of the live server on the server thread.
 * <p>
 * Scope is resolved before touching any blocks or inventories.
 */
public final class SnapshotCollector {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private SnapshotCollector() {}

    public static String collectJson(MinecraftServer server, long revision, UUID owner) {
        return GSON.toJson(collect(server, revision, owner));
    }

    public static JsonObject collect(MinecraftServer server, long revision, UUID owner) {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("ready", true);
        root.addProperty("revision", revision);
        root.addProperty("generatedAt", System.currentTimeMillis());
        root.addProperty("scope", "terminal_claims");

        JsonObject meta = new JsonObject();
        meta.addProperty("name", GtnhWebTerminal.NAME);
        meta.addProperty("version", Tags.VERSION);
        meta.addProperty("minecraftVersion", "1.7.10");
        root.add("meta", meta);

        JsonArray dimensions = new JsonArray();
        JsonArray nodes = new JsonArray();
        int machineCount = 0;
        int containerCount = 0;
        boolean truncated = false;

        WorldServer world = server.worldServers[0];
        root.addProperty("progression", Config.allowProgression);
        PlotClaims.describe(world, owner, root);
        if (owner != null) {
            root.addProperty("guidePref", GuidePreferences.read(world, owner));
            if (Config.allowProgression) root.add("homestead", RanchService.summary(world, owner));
        }
        PlatformSite.snapshot(world, root);
        for (com.google.gson.JsonElement entry : root.getAsJsonArray("platforms")) {
            JsonObject platform = entry.getAsJsonObject();
            PlatformSite site = PlatformSite.at(world, platform.get("cx").getAsInt(), platform.get("cz").getAsInt());
            if (site == null) continue;
            if (dimensions.size() == 0) {
                JsonObject dimension = new JsonObject();
                dimension.addProperty("id", 0);
                dimension.addProperty("name", world.provider.getDimensionName());
                dimensions.add(dimension);
            }
            for (Object raw : site.chunk.chunkTileEntityMap.values().toArray()) {
                if (!(raw instanceof TileEntity)) continue;
                TileEntity tile = (TileEntity) raw;
                if (!site.allowsBasic(tile.xCoord, tile.yCoord, tile.zCoord)) continue;
                if (nodes.size() >= Config.maxNodes) { truncated = true; break; }
                try {
                    Block block = loadedBlock(world, tile);
                    JsonObject node = null;
                    if (tile instanceof BaseMetaTileEntity && block == GregTechAPI.sBlockMachines)
                        node = machineNode((BaseMetaTileEntity) tile, world, 0);
                    else if (tile instanceof TileEntityFurnace && (block == Blocks.furnace || block == Blocks.lit_furnace))
                        node = furnaceNode((TileEntityFurnace) tile, 0, true);
                    else if (tile instanceof TileEntityChest && Config.includeChests && Config.containerRadius > 0)
                        node = chestNode((TileEntityChest) tile, world, 0);
                    if (node != null) {
                        nodes.add(node);
                        if (tile instanceof TileEntityChest) containerCount++;
                    }
                } catch (RuntimeException | LinkageError e) {
                    GtnhWebTerminal.LOG.warn("Skipping unavailable workshop node", e);
                }
            }
            if (truncated || collectBasicBlocks(site.chunk, nodes)) {
                truncated = true;
                break;
            }
        }
        machineCount = nodes.size() - containerCount;

        root.add("dimensions", dimensions);
        root.add("nodes", nodes);
        root.add("edges", new JsonArray());
        JsonObject stats = new JsonObject();
        stats.addProperty("machines", machineCount);
        stats.addProperty("containers", containerCount);
        stats.addProperty("truncated", truncated);
        root.add("stats", stats);
        return root;
    }

    // Look up only chunks already resident on the server. Neither provideChunk nor getTileEntity is a pure read.
    static Chunk loadedChunk(WorldServer world, int cx, int cz) {
        long key = ChunkCoordIntPair.chunkXZ2Int(cx, cz);
        Chunk chunk = (Chunk) world.theChunkProviderServer.loadedChunkHashMap.getValueByKey(key);
        return chunk != null && chunk.isChunkLoaded ? chunk : null;
    }

    private static Block loadedBlock(WorldServer world, TileEntity tile) {
        if (tile.isInvalid() || tile.getWorldObj() != world) return null;
        Chunk chunk = loadedChunk(world, tile.xCoord >> 4, tile.zCoord >> 4);
        return chunk == null ? null : chunk.getBlock(tile.xCoord & 15, tile.yCoord, tile.zCoord & 15);
    }

    // Workbenches and cauldrons have no TileEntity. Scan only the existing platform floors.
    private static boolean collectBasicBlocks(Chunk chunk, JsonArray nodes) {
        final int y = PlatformPlan.Y;
        Block controller = Config.allowProgression
            ? cpw.mods.fml.common.registry.GameRegistry.findBlock("TConstruct", "Smeltery") : null;
        for (int dx = 1; dx < 15; dx++) {
            for (int dz = 1; dz < 15; dz++) {
                if (controller != null && controller != Blocks.air && chunk.getBlock(dx, y + 1, dz) == controller
                    && chunk.getBlockMetadata(dx, y + 1, dz) == 0) {
                    if (nodes.size() >= Config.maxNodes) return true;
                    nodes.add(readOnly(machineHeader(0, (chunk.xPosition << 4) + dx, y + 1,
                        (chunk.zPosition << 4) + dz, "smeltery", "匠魂冶炼炉")));
                }
                Block block = chunk.getBlock(dx, y, dz);
                if (block != Blocks.crafting_table && block != Blocks.cauldron) continue;
                if (nodes.size() >= Config.maxNodes) return true;
                int x = (chunk.xPosition << 4) + dx;
                int z = (chunk.zPosition << 4) + dz;
                String type = block == Blocks.crafting_table ? "bench" : "cauldron";
                JsonObject node = machineHeader(0, x, y, z, type, GtnhI18n.item(IdleMachine.resolve(type)));
                nodes.add(readOnly(node));
            }
        }
        return false;
    }

    private static JsonObject machineHeader(int dim, int x, int y, int z, String visualType, String label) {
        JsonObject node = new JsonObject();
        node.addProperty("id", nodeId(dim, x, y, z));
        node.addProperty("kind", "machine");
        node.addProperty("label", label);
        if (visualType != null) node.addProperty("visualType", visualType);
        node.addProperty("dim", dim);
        node.addProperty("x", x);
        node.addProperty("y", y);
        node.addProperty("z", z);
        return node;
    }

    private static JsonObject readOnly(JsonObject node) {
        node.addProperty("readOnly", true);
        node.add("input", range(0, 0));
        node.add("output", range(0, 0));
        node.add("slots", new JsonArray());
        return node;
    }

    private static void horizontalFacing(JsonObject node, TileEntity tile) {
        switch (tile.getBlockMetadata()) {
            case 2: node.addProperty("facing", "north"); break;
            case 3: node.addProperty("facing", "south"); break;
            case 4: node.addProperty("facing", "west"); break;
            case 5: node.addProperty("facing", "east"); break;
        }
    }

    private static JsonObject furnaceNode(TileEntityFurnace furnace, int dim, boolean onPlatform) {
        String label = furnace.hasCustomInventoryName() ? furnace.getInventoryName()
            : GtnhI18n.name(furnace.getInventoryName());
        JsonObject node = machineHeader(dim, furnace.xCoord, furnace.yCoord, furnace.zCoord, "furnace", label);
        node.addProperty("active", furnace.isBurning());
        horizontalFacing(node, furnace);
        node.addProperty("burnTime", furnace.furnaceBurnTime);
        node.addProperty("burnTimeMax", furnace.currentItemBurnTime);
        node.addProperty("progress", furnace.furnaceCookTime);
        node.addProperty("progressMax", 200);
        if (!Config.allowProgression || !onPlatform) return readOnly(node);
        node.add("input", range(0, 1));
        node.add("fuel", range(1, 1));
        node.add("output", range(2, 1));
        node.add("slots", slots(furnace, 0, 1, 2, 1));
        return node;
    }

    private static JsonObject machineNode(BaseMetaTileEntity base, WorldServer world, int dim) {
        IMetaTileEntity meta = base.getMetaTileEntity();
        if (meta == null || meta.getBaseMetaTileEntity() != base) return null;
        String visualType = IdleMachine.visualType(base.getMetaTileID());
        if (!(meta instanceof MTEBasicMachine) && visualType == null) return null;
        JsonObject node = machineHeader(dim, base.xCoord, base.yCoord, base.zCoord, visualType,
            GtnhI18n.name(base.getInventoryName()));
        node.addProperty("metaTileId", base.getMetaTileID());
        node.addProperty("tickTimer", base.mTickTimer);
        node.addProperty("worldTime", world.getTotalWorldTime());
        node.addProperty("raining", world.isRaining());
        node.addProperty("active", base.isActive());
        node.addProperty("working", base.isAllowedToWork());

        JsonObject energy = new JsonObject();
        energy.addProperty("stored", base.getStoredEU());
        energy.addProperty("capacity", base.getEUCapacity());
        energy.addProperty("inputVoltage", base.getInputVoltage());
        energy.addProperty("inputAmperage", base.getInputAmperage());
        energy.addProperty("outputVoltage", base.getOutputVoltage());
        energy.addProperty("outputAmperage", base.getOutputAmperage());
        node.add("energy", energy);

        if (!(meta instanceof MTEBasicMachine)) return readOnly(node);
        MTEBasicMachine machine = (MTEBasicMachine) meta;
        node.addProperty("progress", machine.getProgresstime());
        node.addProperty("progressMax", machine.maxProgresstime());
        node.addProperty("eut", machine.mEUt);
        RecipeMap<?> map = machine.getRecipeMap();
        if (map != null) node.addProperty("recipeMap", map.unlocalizedName);

        int inputStart = machine.getInputSlot();
        int inputCount = machine.mInputSlotCount;
        int outputStart = machine.getOutputSlot();
        int outputCount = machine.mOutputItems.length;
        node.add("input", range(inputStart, inputCount));
        node.add("output", range(outputStart, outputCount));
        node.add("slots", slots(machine, inputStart, inputCount, outputStart, outputCount));
        return node;
    }

    private static JsonObject chestNode(TileEntityChest chest, WorldServer world, int dim) {
        Block block = loadedBlock(world, chest);
        if (block != Blocks.chest && block != Blocks.trapped_chest) return null;
        JsonArray slots = slots(chest, 0, 0, 0, 0);

        JsonObject node = new JsonObject();
        node.addProperty("id", nodeId(dim, chest.xCoord, chest.yCoord, chest.zCoord));
        node.addProperty("kind", "container");
        node.addProperty("containerType", "chest");
        horizontalFacing(node, chest);
        node.addProperty("chestKind", block == Blocks.trapped_chest ? "trapped" : "normal");
        node.addProperty("label", chest.hasCustomInventoryName() ? chest.getInventoryName()
            : GtnhI18n.name(chest.getInventoryName()));
        node.addProperty("capacity", chest.getSizeInventory());
        node.addProperty("dim", dim);
        node.addProperty("x", chest.xCoord);
        node.addProperty("y", chest.yCoord);
        node.addProperty("z", chest.zCoord);
        node.add("slots", slots);
        return node;
    }

    private static JsonObject range(int start, int count) {
        JsonObject range = new JsonObject();
        range.addProperty("start", start);
        range.addProperty("count", count);
        return range;
    }

    private static JsonArray slots(IInventory inventory, int inputStart, int inputCount, int outputStart, int outputCount) {
        JsonArray slots = new JsonArray();
        int size = inventory.getSizeInventory();
        for (int i = 0; i < size; i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack == null) continue;
            JsonObject slot = new JsonObject();
            slot.addProperty("index", i);
            slot.addProperty("role", inventory instanceof TileEntityFurnace && i == 1 ? "fuel"
                : slotRole(i, inputStart, inputCount, outputStart, outputCount));
            String itemName = Item.itemRegistry.getNameForObject(stack.getItem());
            slot.addProperty("item", itemName == null ? "unknown" : itemName);
            slot.addProperty("meta", stack.getItemDamage());
            slot.addProperty("count", stack.stackSize);
            slot.addProperty("label", GtnhI18n.item(stack));
            slot.addProperty("stamp", SlotStamp.of(stack));
            slot.addProperty("maxStack", stack.getMaxStackSize());
            ItemFacts.add(slot, stack);
            String icon = GtnhArtwork.iconUrlForStack(stack);
            if (icon != null) slot.addProperty("icon", icon);
            slots.add(slot);
        }
        return slots;
    }

    private static String slotRole(int index, int inputStart, int inputCount, int outputStart, int outputCount) {
        if (inputCount > 0 && index >= inputStart && index < inputStart + inputCount) return "input";
        if (outputCount > 0 && index >= outputStart && index < outputStart + outputCount) return "output";
        return inputCount == 0 && outputCount == 0 ? "storage" : "other";
    }

    public static String nodeId(int dim, int x, int y, int z) {
        return "block:" + dim + ":" + x + ":" + y + ":" + z;
    }
}
