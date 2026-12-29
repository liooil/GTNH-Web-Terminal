package dev.liooil.gtnhwebterminal;

import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * Explicit, server-side actions for the first vertical slice. Everything here is called on the server thread.
 * <p>
 * The action layer never accepts NBT, item creation or arbitrary commands. It only moves existing stacks
 * between the player-accessible slots of real blocks, and toggles the real machine's working flag.
 */
public final class ServerActions {

    private ServerActions() {}

    public static final class ActionProblem extends Exception {

        public final int status;

        public ActionProblem(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    public static JsonObject execute(MinecraftServer server, JsonObject request, UUID actorUuid, String actorName) throws ActionProblem {
        String type = requireString(request, "type");
        if ("guide.save".equals(type) && actorUuid != null)
            return GuidePreferences.save(server.worldServers[0], actorUuid, requireString(request, "choice"));
        if (type.startsWith("quest.")) return QuestEngine.request(server, actorUuid, actorName, request, type);
        QuestEvents events = QuestEvents.begin();
        try {
            JsonObject result = dispatch(server, request, actorUuid, actorName, type);
            events.publish(server, actorUuid, actorName, type, result);
            return result;
        } finally {
            QuestEvents.end();
        }
    }

    private static JsonObject dispatch(MinecraftServer server, JsonObject request, UUID actorUuid, String actorName,
        String type) throws ActionProblem {
        if (Config.allowProgression && actorUuid != null) {
            if (type.startsWith("plot.")) return PlotClaims.run(server, request, actorUuid, actorName);
            if (type.startsWith("ranch.") || type.startsWith("mine."))
                SpiderHunt.restore(server.worldServers[0], actorUuid);
            if (type.startsWith("ranch.")) {
                if (!PlotClaims.claimed(server, actorUuid)) throw new ActionProblem(409, "请先恢复本人申领地");
                return RanchService.run(server, request, actorUuid, actorName, type.substring(6));
            }
            if ((type.equals("hunt.start") || type.equals("mine.start") || type.equals("mine.heartbeat")
                || type.equals("mine.tick")) && RanchService.tracking(server.worldServers[0], actorUuid))
                throw new ActionProblem(409, "请先在牧场结束追踪");
            if (type.startsWith("hunt.") || type.startsWith("craft.") || type.startsWith("build.") || type.startsWith("mine.") || type.startsWith("foundry.")) {
                if (!PlotClaims.claimed(server, actorUuid)) throw new ActionProblem(409, "请先领取露天区块");
                if (type.startsWith("hunt.")) return SpiderHunt.run(server, request, actorUuid, actorName);
                if ("foundry.lava".equals(type)) return LavaGather.run(server, request, actorUuid, actorName);
                if (type.startsWith("foundry.")) return GlassFoundry.run(server, request, actorUuid, actorName);
                if (type.startsWith("craft.")) return CraftCenter.run(server, request, actorUuid, actorName);
                if (type.startsWith("build.")) return WorkshopBuild.run(server, request, actorUuid, actorName);
                return HandMining.run(server, request, actorUuid, actorName);
            }
        }
        switch (type) {
            case "platform.quote":
            case "platform.build":
                PlotClaims.verifyStamp(server.worldServers[0], actorUuid, requireInt(request,"cx"),
                    requireInt(request,"cz"), requireString(request,"stamp"));
                return PlatformBuild.run(server, actorUuid, actorName, "platform.build".equals(type),
                    requireInt(request, "cx"), requireInt(request, "cz"), requireBoolean(request, "upgrade"),
                    requireString(request, "floor"), requireBoolean(request, "roof"), requireString(request, "lighting"),
                    request.has("glassType") ? requireString(request, "glassType") : "vanilla");
            case "machine.setWorking":
                return setWorking(server, request, actorUuid);
            case "inventory.move":
                return moveInventory(server, request, actorUuid, actorName);
            default:
                throw new ActionProblem(400, "Unknown action type: " + type);
        }
    }

    /** Resolve only the session player or a loaded inventory and check the exact stack shown. */
    static JsonObject recipes(MinecraftServer server, JsonObject request, UUID uuid, String name) throws ActionProblem {
        String from = requireString(request, "from");
        int index = requireInt(request, "fromSlot");
        String stamp = requireString(request, "expectedFrom");
        boolean uses = requireBoolean(request, "uses");
        int offset = request.has("offset") ? requireInt(request, "offset") : 0;
        if (offset < 0 || offset > 1000000) throw new ActionProblem(400, "Invalid recipe offset");
        IInventory inventory;
        if (PlayerInventoryAccess.ENDPOINT.equals(from)) {
            PlayerInventoryAccess.Handle handle = PlayerInventoryAccess.open(server, uuid, name);
            if (!handle.exists) throw new ActionProblem(404, "Missing playerdata");
            inventory = handle.inventory;
        } else {
            inventory = findNode(server, from, uuid).inventory;
        }
        if (index < 0 || index >= inventory.getSizeInventory()) throw new ActionProblem(400, "Invalid inventory slot");
        ItemStack stack = inventory.getStackInSlot(index);
        if (stack == null || !stamp.equals(SlotStamp.of(stack))) {
            throw new ActionProblem(409, "Slot has changed; refresh before querying recipes");
        }
        return RecipeBook.lookup(stack.copy(), uses, offset);
    }

    private static JsonObject setWorking(MinecraftServer server, JsonObject request, UUID uuid) throws ActionProblem {
        Node node = findNode(server, requireString(request, "node"), uuid);
        if (node.machine == null) throw new ActionProblem(400, "Node is not a supported GT basic machine");
        boolean working = requireBoolean(request, "working");
        if (node.base.getMetaTileID() != requireInt(request, "expectedMachine")
            || node.base.isAllowedToWork() != requireBoolean(request, "expectedWorking"))
            throw new ActionProblem(409, "设备或运行状态已变化，请重新确认");
        if (working) node.base.enableWorking();
        else node.base.disableWorking();

        JsonObject result = new JsonObject();
        result.addProperty("node", node.id);
        result.addProperty("working", node.base.isAllowedToWork());
        return result;
    }

    private static JsonObject moveInventory(MinecraftServer server, JsonObject request, UUID actorUuid, String actorName)
        throws ActionProblem {
        String fromId = requireString(request, "from");
        String toId = requireString(request, "to");
        boolean fromPlayer = PlayerInventoryAccess.ENDPOINT.equals(fromId);
        boolean toPlayer = PlayerInventoryAccess.ENDPOINT.equals(toId);
        int fromSlot = requireInt(request, "fromSlot");
        boolean explicitSlot = request.has("toSlot");
        int toSlot = explicitSlot ? requireInt(request, "toSlot") : -1;
        boolean explicitCount = request.has("count");
        int count = explicitCount ? requireInt(request, "count") : 0;
        if (explicitCount && count <= 0) throw new ActionProblem(400, "count must be positive");
        String expectedFrom = request.has("expectedFrom") ? requireString(request, "expectedFrom") : null;
        String expectedTo = request.has("expectedTo") ? requireString(request, "expectedTo") : null;
        if (expectedTo != null && !explicitSlot) throw new ActionProblem(400, "expectedTo requires toSlot");

        PlayerInventoryAccess.Handle playerHandle = null;
        if (fromPlayer || toPlayer) {
            if (actorUuid == null) throw new ActionProblem(400, "A player session is required for a backpack move");
            playerHandle = PlayerInventoryAccess.open(server, actorUuid, actorName);
            if (!playerHandle.exists) {
                throw new ActionProblem(404, "No GTNH playerdata for " + actorName);
            }
        }

        Node from = fromPlayer ? new Node(playerHandle) : findNode(server, fromId, actorUuid);
        Node to = toPlayer ? new Node(playerHandle) : findNode(server, toId, actorUuid);
        if (expectedFrom == null || (explicitSlot && expectedTo == null))
            throw new ActionProblem(400, "Inventory moves require stamps for all selected slots");
        boolean samePlayer = fromPlayer && toPlayer;
        if (!samePlayer && (fromId.equals(toId) || from.inventory == to.inventory)) {
            throw new ActionProblem(400, "Source and destination must be different inventories");
        }
        if (fromSlot < 0 || fromSlot >= from.inventory.getSizeInventory()) {
            throw new ActionProblem(400, "fromSlot is out of range");
        }
        if (explicitSlot) {
            if (toSlot < 0 || toSlot >= to.inventory.getSizeInventory()) {
                throw new ActionProblem(400, "toSlot is out of range");
            }
            if (to.player != null && toSlot >= to.player.inventory.mainInventory.length) {
                throw new ActionProblem(400, "Use hunt.equip or hunt.unequip for armor");
            }
            if (samePlayer && fromSlot == toSlot) throw new ActionProblem(400, "Cannot move a slot to itself");
        }
        requireSourceSlotAllowed(from, fromSlot);
        Slot source = new Slot(from, fromSlot, expectedFrom);
        if (source.before == null) throw new ActionProblem(409, "Source slot is empty");
        int requested = explicitCount ? count : source.before.stackSize;
        int available = Math.min(requested, source.before.stackSize);
        if (!explicitSlot) {
            toSlot = findDestinationSlot(to, source.before, available, samePlayer ? fromSlot : -1);
            if (toSlot < 0) throw new ActionProblem(409, "Destination has no compatible space");
        }
        Slot destination = new Slot(to, toSlot, expectedTo);
        boolean swap = samePlayer && explicitSlot && !explicitCount && destination.before != null
            && !sameItem(source.before, destination.before);
        int moved = 0;
        ItemStack sourceAfter;
        ItemStack destinationAfter;
        if (swap) {
            if (!fits(from, fromSlot, destination.before) || !fits(to, toSlot, source.before)) {
                throw new ActionProblem(409, "Both stacks must fit to swap");
            }
            sourceAfter = destination.before;
            destinationAfter = source.before;
        } else {
            moved = Math.min(available, spaceFor(to, toSlot, source.before, destination.before));
            if (moved <= 0) throw new ActionProblem(409, "Destination has no compatible space");
            sourceAfter = withCount(source.before, source.before.stackSize - moved);
            int existing = destination.before == null ? 0 : destination.before.stackSize;
            destinationAfter = withCount(source.before, existing + moved);
        }

        // Even modded item naming code can throw. Build the complete response before any writes.
        JsonObject result = new JsonObject();
        result.addProperty("from", from.id);
        result.addProperty("to", to.id);
        result.addProperty("fromSlot", fromSlot);
        result.addProperty("toSlot", toSlot);
        result.addProperty("moved", moved);
        result.addProperty("item", Item.itemRegistry.getNameForObject(source.before.getItem()));
        result.addProperty("label", GtnhI18n.item(source.before.copy()));
        if (swap) {
            result.addProperty("swapped", true);
            result.addProperty("toItem", Item.itemRegistry.getNameForObject(destination.before.getItem()));
            result.addProperty("toLabel", GtnhI18n.item(destination.before.copy()));
        } else {
            result.addProperty("requested", requested);
            result.addProperty("partial", moved < requested);
        }

        source.verify(source.before);
        destination.verify(destination.before);
        try {
            if (swap) {
                source.set(sourceAfter);
            } else {
                ItemStack released = from.inventory.decrStackSize(fromSlot, moved);
                if (released == null || released.stackSize != moved || !sameItem(source.before, released)) {
                    throw new ActionProblem(500, "Source did not release the expected items");
                }
            }
            destination.set(destinationAfter);
            from.inventory.markDirty();
            if (to.inventory != from.inventory) to.inventory.markDirty();
            source.verify(sourceAfter);
            destination.verify(destinationAfter);
            // Last fallible operation: never retry a failed playerdata write with the modified handle.
            if (playerHandle != null) {
                PlayerInventoryAccess.commit(server, playerHandle, fromPlayer ? fromSlot : -1, toPlayer ? toSlot : -1);
            }
        } catch (Throwable failure) {
            // Always attempt both restores, even when one inventory throws during rollback.
            boolean restored = destination.restore() & source.restore();
            if (!restored) {
                GtnhWebTerminal.LOG.error("Inventory rollback incomplete: " + fromId + "[" + fromSlot + "] -> "
                    + toId + "[" + toSlot + "]", failure);
                throw new ActionProblem(500, "Inventory rollback incomplete; contact a server operator before retrying");
            }
            throw failure;
        }
        if (toPlayer && from.inventory instanceof TileEntityFurnace && fromSlot == 2)
            QuestEvents.smelted(withCount(source.before, moved));
        return result;
    }

    private static ItemStack withCount(ItemStack stack, int count) {
        if (count == 0) return null;
        ItemStack copy = stack.copy();
        copy.stackSize = count;
        return copy;
    }

    /** Immutable before-image; never give a mutable snapshot to an inventory setter. */
    private static final class Slot {
        private final IInventory inventory;
        private final int index;
        private final ItemStack before;

        private Slot(Node node, int index, String expected) throws ActionProblem {
            this.inventory = node.inventory;
            this.index = index;
            ItemStack stack = inventory.getStackInSlot(index);
            if (expected != null && !expected.equals(SlotStamp.of(stack))) {
                throw new ActionProblem(409, "Slot has changed; refresh before moving items");
            }
            if (stack != null && (stack.getItem() == null || stack.stackSize <= 0
                || stack.stackSize > inventory.getInventoryStackLimit())) {
                throw new ActionProblem(409, "Invalid stack in slot " + index);
            }
            this.before = stack == null ? null : stack.copy();
        }

        private void set(ItemStack stack) {
            inventory.setInventorySlotContents(index, stack == null ? null : stack.copy());
        }

        private void verify(ItemStack expected) throws ActionProblem {
            if (!ItemStack.areItemStacksEqual(expected, inventory.getStackInSlot(index))) {
                throw new ActionProblem(500, "Inventory did not retain the expected stack in slot " + index);
            }
        }

        private boolean restore() {
            try {
                set(before);
                inventory.markDirty();
                verify(before);
                return true;
            } catch (Throwable failure) {
                GtnhWebTerminal.LOG.error("Failed to restore slot " + index, failure);
                return false;
            }
        }
    }

    private static void requireSourceSlotAllowed(Node from, int slot) throws ActionProblem {
        if (from.player != null) {
            if (slot < 0 || slot >= from.player.inventory.mainInventory.length) {
                throw new ActionProblem(400, "Use hunt.unequip for armor");
            }
            return;
        }
        if (from.machine != null) {
            int start = from.machine.getOutputSlot();
            int end = start + from.machine.mOutputItems.length;
            if (slot < start || slot >= end) {
                throw new ActionProblem(400, "Only a machine's output slots may be taken from the web");
            }
        }
    }

    private static boolean isAllowedDestinationSlot(Node to, int slot) {
        if (to.player != null) return slot >= 0 && slot < to.player.inventory.mainInventory.length;
        if (to.inventory instanceof TileEntityFurnace) return slot == 0 || slot == 1;
        if (to.machine == null) return true;
        int start = to.machine.getInputSlot();
        return slot >= start && slot < start + to.machine.mInputSlotCount;
    }

    private static int findDestinationSlot(Node to, ItemStack stack, int limit, int skipSlot) {
        // Prefer full merges, then empty slots. If no slot fits, use the largest partial fit.
        int best = -1;
        int bestSpace = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int slot = 0; slot < to.inventory.getSizeInventory(); slot++) {
                if (slot == skipSlot || !isAllowedDestinationSlot(to, slot)) continue;
                ItemStack existing = to.inventory.getStackInSlot(slot);
                if ((pass == 0) != (existing != null)) continue;
                int space = spaceFor(to, slot, stack, existing);
                if (space >= limit) return slot;
                if (space > bestSpace) {
                    best = slot;
                    bestSpace = space;
                }
            }
        }
        return best;
    }

    private static boolean fits(Node to, int slot, ItemStack stack) {
        return spaceFor(to, slot, stack, null) >= stack.stackSize;
    }

    private static int spaceFor(Node to, int slot, ItemStack stack, ItemStack existing) {
        if (!isAllowedDestinationSlot(to, slot)) return 0;
        if (existing != null && (existing.stackSize <= 0 || !sameItem(stack, existing))) return 0;
        // Vanilla accepts anything in slot 0. Require a real server recipe so auto-routing can also reach fuel.
        if (to.inventory instanceof TileEntityFurnace && slot == 0
            && FurnaceRecipes.smelting().getSmeltingResult(stack.copy()) == null) return 0;
        // TileEntityFurnace validates slot 1 against the live Forge/GTNH fuel handlers.
        if (!to.inventory.isItemValidForSlot(slot, stack.copy())) return 0;
        int max = Math.min(to.inventory.getInventoryStackLimit(), stack.getMaxStackSize());
        return max - (existing == null ? 0 : existing.stackSize);
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        return a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    private static Node findNode(MinecraftServer server, String id, UUID uuid) throws ActionProblem {
        String[] parts = id.split(":", -1);
        if (parts.length != 5 || !"block".equals(parts[0])) {
            throw new ActionProblem(400, "Invalid node id: " + id);
        }
        int dim;
        int x;
        int y;
        int z;
        try {
            dim = Integer.parseInt(parts[1]);
            x = Integer.parseInt(parts[2]);
            y = Integer.parseInt(parts[3]);
            z = Integer.parseInt(parts[4]);
        } catch (NumberFormatException e) {
            throw new ActionProblem(400, "Invalid node id: " + id);
        }
        if (!id.equals(SnapshotCollector.nodeId(dim, x, y, z))) {
            throw new ActionProblem(400, "Invalid node id: " + id);
        }

        WorldServer world = server.worldServers[0];
        if (dim != 0 || !PlotClaims.owns(world, uuid, x >> 4, z >> 4))
            throw new ActionProblem(403, "该位置未获 Terminal 授权");
        PlatformSite site = PlatformSite.at(world,x >> 4,z >> 4);
        if (site == null || !site.allowsBasic(x,y,z)) throw new ActionProblem(403,"只能操作工坊范围内的设备");
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null || tile.isInvalid() || tile.xCoord != x || tile.yCoord != y || tile.zCoord != z) {
            throw new ActionProblem(404, "Block has no valid tile entity");
        }

        Block block = world.getBlock(x, y, z);
        if (Config.allowProgression && tile instanceof TileEntityFurnace
            && (block == Blocks.furnace || block == Blocks.lit_furnace)) {
            return new Node(id, null, (IInventory) tile, null, null);
        }
        if (Config.includeChests && Config.containerRadius > 0 && tile instanceof TileEntityChest && (block == Blocks.chest || block == Blocks.trapped_chest)) {
            return new Node(id, null, (IInventory) tile, null, null);
        }
        if (tile instanceof BaseMetaTileEntity && block == GregTechAPI.sBlockMachines) {
            BaseMetaTileEntity base = (BaseMetaTileEntity) tile;
            if (base.getMetaTileEntity() instanceof MTEBasicMachine) {
                MTEBasicMachine machine = (MTEBasicMachine) base.getMetaTileEntity();
                return new Node(id, null, machine, base, machine);
            }
        }
        throw new ActionProblem(400, "Node is not a supported machine or chest");
    }

    static BaseMetaTileEntity placeFixtureMachine(WorldServer world, int mx, int my, int mz) throws ActionProblem {
        if (!PlatformSite.sheltered(world, mx, my, mz)) throw new ActionProblem(409, "Requires a roofed machine slot");
        ItemStack macerator = ItemList.Machine_LV_Macerator.get(1L);
        if (macerator == null) throw new ActionProblem(500, "GT5U LV Macerator is not registered");
        short machineId = (short) macerator.getItemDamage();
        IMetaTileEntity prototype = GregTechAPI.METATILEENTITIES[machineId];
        if (prototype == null) throw new ActionProblem(500, "GT5U machine prototype is missing");

        if (!world.isAirBlock(mx, my, mz) || world.getTileEntity(mx, my, mz) != null) {
            throw new ActionProblem(409, "Machine position occupied");
        }
        Block machineBlock = Block.getBlockFromItem(macerator.getItem());
        if (!world.setBlock(mx, my, mz, machineBlock, prototype.getTileEntityBaseType(), 3)) {
            throw new ActionProblem(500, "Could not place the GT5U Macerator");
        }
        TileEntity machineTile = world.getTileEntity(mx, my, mz);
        if (!(machineTile instanceof BaseMetaTileEntity)) {
            throw new ActionProblem(500, "Macerator TileEntity was not created");
        }
        BaseMetaTileEntity base = (BaseMetaTileEntity) machineTile;
        base.setInitialValuesAsNBT(null, machineId);
        // initDefaultModes() looks up a client preference by owner UUID; a valid non-null fixture owner is required.
        base.setOwnerName("GTNH Web Terminal Fixture");
        base.setOwnerUuid(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        base.setFrontFacing(ForgeDirection.WEST);
        if (!(base.getMetaTileEntity() instanceof MTEBasicMachine)) {
            throw new ActionProblem(500, "Macerator was not initialised as a GT5U basic machine");
        }
        base.getMetaTileEntity().initDefaultModes(null);
        base.enableWorking();
        base.setStoredEU(base.getEUCapacity());
        return base;
    }

    /**
     * Development fixture: place a real LV Macerator and a single chest with two oak logs, and charge the machine.
     * The command is limited to server operators. It is deliberately not reachable over HTTP.
     */
    public static JsonObject setupFixture(MinecraftServer server) throws ActionProblem {
        WorldServer world = server.worldServers[0];
        ChunkCoordinates spawn = world.getSpawnPoint();
        int mx = spawn.posX + 8;
        int mz = spawn.posZ + 8;
        int my = 200;
        int cx = mx + 1;
        if (!world.getChunkProvider().chunkExists(mx >> 4, mz >> 4)) {
            throw new ActionProblem(409, "Fixture chunk is not loaded");
        }

        if (!PlatformSite.sheltered(world, mx, my, mz) || world.getBlock(cx, my, mz) == Blocks.torch) {
            throw new ActionProblem(409, "Requires an intact platform roof and unreserved fixture positions");
        }
        world.setBlockToAir(mx, my, mz);
        world.setBlockToAir(cx, my, mz);
        placeFixtureMachine(world, mx, my, mz);

        if (!world.setBlock(cx, my, mz, Blocks.chest, 0, 3)) {
            throw new ActionProblem(500, "Could not place the chest");
        }
        TileEntity chestTile = world.getTileEntity(cx, my, mz);
        if (!(chestTile instanceof TileEntityChest)) {
            throw new ActionProblem(500, "Chest TileEntity was not created");
        }
        IInventory chest = (IInventory) chestTile;
        chest.setInventorySlotContents(0, new ItemStack(Blocks.log, 2, 0));
        chest.markDirty();

        JsonObject result = new JsonObject();
        result.addProperty("machine", SnapshotCollector.nodeId(0, mx, my, mz));
        result.addProperty("chest", SnapshotCollector.nodeId(0, cx, my, mz));
        result.addProperty("machinePos", mx + "," + my + "," + mz);
        result.addProperty("chestPos", cx + "," + my + "," + mz);
        return result;
    }

    static String requireString(JsonObject object, String name) throws ActionProblem {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new ActionProblem(400, "Missing or invalid string field: " + name);
        }
        return element.getAsString();
    }

    private static boolean requireBoolean(JsonObject object, String name) throws ActionProblem {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new ActionProblem(400, "Missing or invalid boolean field: " + name);
        }
        return element.getAsBoolean();
    }

    static int requireInt(JsonObject object, String name) throws ActionProblem {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new ActionProblem(400, "Missing or invalid integer field: " + name);
        }
        try {
            // Gson getAsInt() coerces fractions and silently wraps values outside the int range.
            return Integer.parseInt(element.getAsString());
        } catch (NumberFormatException e) {
            throw new ActionProblem(400, "Invalid integer field: " + name);
        }
    }

    private static final class Node {

        private final String id;
        private final PlayerInventoryAccess.Handle player;
        private final IInventory inventory;
        private final BaseMetaTileEntity base;
        private final MTEBasicMachine machine;

        private Node(PlayerInventoryAccess.Handle player) {
            this(PlayerInventoryAccess.ENDPOINT, player, player.inventory, null, null);
        }

        private Node(String id, PlayerInventoryAccess.Handle player, IInventory inventory, BaseMetaTileEntity base,
            MTEBasicMachine machine) {
            this.id = id;
            this.player = player;
            this.inventory = inventory;
            this.base = base;
            this.machine = machine;
        }
    }
}
