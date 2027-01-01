package dev.liooil.gtnhwebterminal;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;

/**
 * Per-player access to the real GTNH backpack. The player is identified only by the authenticated
 * web session UUID; HTTP input never chooses another player.
 * <p>
 * An online player is read/mutated through their live EntityPlayerMP.inventory. An offline player
 * uses world/playerdata/&lt;uuid&gt;.dat. Only the dedicated hunt transaction may write armor and vitals.
 */
public final class PlayerInventoryAccess {

    public static final String ENDPOINT = "player";
    public static final int MAIN_SIZE = 36;
    public static final int ARMOR_START = 36;
    public static final int ARMOR_SIZE = 4;
    public static final int TOTAL_SIZE = MAIN_SIZE + ARMOR_SIZE;
    private static final String[] ARMOR_ROLES = { "boots", "leggings", "chestplate", "helmet" };

    private PlayerInventoryAccess() {}

    public static final class Handle {

        public final UUID uuid;
        public final String name;
        public final boolean online;
        public final boolean exists;
        public final InventoryPlayer inventory;
        public final EntityPlayerMP onlinePlayer;
        private NBTTagCompound offlineTag;
        private final File offlineFile;
        private String trade;
        private ItemStack[] reserved, expected;
        private NBTTagCompound priorXp, rewardXp;

        private Handle(UUID uuid, String name, boolean online, boolean exists, InventoryPlayer inventory,
            EntityPlayerMP onlinePlayer, NBTTagCompound offlineTag, File offlineFile) {
            this.uuid = uuid;
            this.name = name;
            this.online = online;
            this.exists = exists;
            this.inventory = inventory;
            this.onlinePlayer = onlinePlayer;
            this.offlineTag = offlineTag;
            this.offlineFile = offlineFile;
        }

        NBTTagCompound foodData() { return offlineTag; }

        HuntVitals vitals() {
            return online ? HuntVitals.live(onlinePlayer) : HuntVitals.load(offlineTag);
        }

        int dimensionId() {
            if (online) return onlinePlayer.dimension;
            return offlineTag == null ? 0 : offlineTag.getInteger("Dimension");
        }

        // Loading a stack can normalize negative Damage to zero or discard an invalid tag.
        // Only charge an offline slot if the raw entry really is a plain vanilla stack.
        boolean plainSlot(int index) {
            if (online) return true;
            NBTTagList list = offlineTag.getTagList("Inventory", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                if ((entry.getByte("Slot") & 255) != index) continue;
                NBTTagCompound plain = inventory.mainInventory[index].writeToNBT(new NBTTagCompound());
                plain.setByte("Slot", (byte) index);
                return !entry.hasKey("tag") && entry.equals(plain);
            }
            return false;
        }
    }

    static EntityPlayerMP live(MinecraftServer server, UUID uuid) {
        if (server != null && server.getConfigurationManager() != null) {
            for (EntityPlayerMP player : server.getConfigurationManager().playerEntityList)
                if (player != null && uuid.equals(player.getUniqueID())) return player;
        }
        return null;
    }

    private static void verifyOwner(MinecraftServer server, Handle h) throws ServerActions.ActionProblem {
        EntityPlayerMP p = live(server, h.uuid);
        if (p != h.onlinePlayer || (p != null && (p.inventory != h.inventory || p.isDead
            || p.playerNetServerHandler == null || !p.playerNetServerHandler.netManager.isChannelOpen())))
            throw new ServerActions.ActionProblem(409, "玩家状态已变化，请刷新");
    }

    /** Finds the live player first, otherwise loads their saved GTNH playerdata. */
    public static Handle open(MinecraftServer server, UUID uuid, String fallbackName) throws ServerActions.ActionProblem {
        if (server == null || uuid == null) throw new ServerActions.ActionProblem(400, "Player identity is missing");
        EntityPlayerMP player = live(server, uuid);
        if (player != null)
            return new Handle(uuid, player.getCommandSenderName(), true, true, player.inventory, player, null, null);
        File file = playerDataFile(server, uuid);
        String name = fallbackName == null ? uuid.toString() : fallbackName;
        if (Files.notExists(file.toPath())) return new Handle(uuid, name, false, false, null, null, null, file);
        if (!file.isFile()) throw new ServerActions.ActionProblem(500, "Playerdata is not a regular file");
        try {
            NBTTagCompound tag = readNbt(file, uuid);
            if (!tag.hasKey("Inventory", 9)) throw new IOException("Missing inventory list");
            NBTTagList list = tag.getTagList("Inventory", 10);
            if (((NBTTagList) tag.getTag("Inventory")).tagCount() != list.tagCount()) {
                throw new IOException("Unexpected inventory entry type");
            }
            InventoryPlayer inventory = new InventoryPlayer((EntityPlayer) null);
            inventory.readFromNBT(list);
            // An unresolved item must not be mistaken for an empty destination.
            boolean[] seen = new boolean[256];
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                if (!entry.hasKey("Slot", 1)) throw new IOException("Invalid slot tag");
                int slot = entry.getByte("Slot") & 255;
                boolean armor = slot >= 100 && slot < 100 + inventory.armorInventory.length;
                if (!armor && slot >= inventory.mainInventory.length) continue;
                ItemStack stack = armor ? inventory.armorInventory[slot - 100] : inventory.mainInventory[slot];
                if (seen[slot] || stack == null || (armor && stack.stackSize != 1)) {
                    throw new IOException("Duplicate or unrecognized item in slot " + slot);
                }
                seen[slot] = true;
            }
            int held = tag.getInteger("SelectedItemSlot");
            inventory.currentItem = held >= 0 && held <= 8 ? held : 0;
            return new Handle(uuid, name, false, true, inventory, null, tag, file);
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not read GTNH playerdata for {}", uuid, e);
            throw new ServerActions.ActionProblem(500, "Could not read GTNH playerdata for " + name);
        }
    }

    /** Immutable JSON view for GET /api/v1/player/inventory. */
    public static JsonObject describe(MinecraftServer server, UUID uuid, String fallbackName)
        throws ServerActions.ActionProblem {
        Handle handle = open(server, uuid, fallbackName);
        JsonObject out = new JsonObject();
        out.addProperty("exists", handle.exists);
        out.addProperty("editable", handle.exists);
        out.addProperty("name", handle.name);
        out.addProperty("uuid", uuid.toString());
        int mainSize = handle.exists ? handle.inventory.mainInventory.length : MAIN_SIZE;
        int armorSize = handle.exists ? handle.inventory.armorInventory.length : ARMOR_SIZE;
        int armorStart = mainSize;
        out.addProperty("mainSize", mainSize);
        out.addProperty("mainCount", mainSize);
        out.addProperty("hotbarStart", 0);
        out.addProperty("hotbarCount", 9);
        out.addProperty("armorStart", armorStart);
        out.addProperty("armorSize", armorSize);
        out.addProperty("heldSlot", handle.exists ? handle.inventory.currentItem : -1);
        if (Config.allowProgression && handle.exists) SpiderHunt.describe(server, handle, out);

        JsonArray slots = new JsonArray();
        int used = 0;
        int total = 0;
        if (handle.exists) {
            for (int i = 0; i < mainSize + armorSize; i++) {
                JsonObject slot = new JsonObject();
                slot.addProperty("index", i);
                slot.addProperty("section", i < 9 ? "hotbar" : i < mainSize ? "main" : "armor");
                if (i >= armorStart) {
                    int armorIndex = i - armorStart;
                    slot.addProperty("role", armorIndex < ARMOR_ROLES.length ? ARMOR_ROLES[armorIndex] : "armor_" + armorIndex);
                }
                ItemStack stack = handle.inventory.getStackInSlot(i);
                if (stack != null && stack.stackSize > 0) {
                    slot.addProperty("stamp", SlotStamp.of(stack));
                    stack = stack.copy();
                    slot.addProperty("item", itemName(stack));
                    slot.addProperty("meta", stack.getItemDamage());
                    slot.addProperty("count", stack.stackSize);
                    slot.addProperty("label", GtnhI18n.item(stack));
                    ItemFacts.add(slot, stack);
                    if (Config.allowProgression && i < MAIN_SIZE) {
                        try {
                            if (HuntGear.repairable(stack)) slot.addProperty("repairable",true);
                            if (HuntGear.weapon(stack)) {
                                slot.addProperty("attack",HuntGear.damage(stack.copy()));
                                slot.addProperty("reach",HuntGear.reach(stack));
                            }
                            if (HuntGear.shield(stack)>0) slot.addProperty("block",HuntGear.shield(stack));
                            if (HuntGear.edible(stack)) {
                                slot.addProperty("food", true);
                                slot.addProperty("canEat", HuntGear.canEat(handle.vitals(),stack));
                            }
                            int armor = HuntGear.armorIndex(handle.inventory, stack);
                            if (armor >= 0) slot.addProperty("armorIndex", armor);
                        } catch (RuntimeException | LinkageError ignored) {
                            // Optional item hooks cannot block the rest of the inventory.
                        }
                    }
                    slot.addProperty("maxStack", Math.min(64, stack.getMaxStackSize()));
                    String icon = GtnhArtwork.iconUrlForStack(stack);
                    if (icon != null) slot.addProperty("icon", icon);
                    if (i < mainSize) {
                        used++;
                        total += stack.stackSize;
                    }
                } else {
                    slot.addProperty("count", 0);
                    slot.addProperty("stamp", SlotStamp.of(null));
                }
                slots.add(slot);
            }
        }
        out.add("slots", slots);
        JsonObject stats = new JsonObject();
        stats.addProperty("usedSlots", used);
        stats.addProperty("totalItems", total);
        stats.addProperty("capacity", mainSize);
        out.add("stats", stats);
        return out;
    }

    /**
     * Persists a mutation after the caller has changed Handle.inventory on the server thread.
     * Online players are synced through their open container; offline players get an atomic
     * playerdata write and a single previous-version backup.
     */
    public static void commit(MinecraftServer server, Handle handle, int fromSlot, int toSlot)
        throws ServerActions.ActionProblem {
        if (handle == null || !handle.exists || handle.inventory == null) {
            throw new ServerActions.ActionProblem(404, "GTNH player inventory is unavailable");
        }
        verifyOwner(server, handle);
        handle.inventory.markDirty();
        if (handle.online) {
            try {
                if (handle.onlinePlayer != null && handle.onlinePlayer.openContainer != null) {
                    handle.onlinePlayer.openContainer.detectAndSendChanges();
                }
            } catch (RuntimeException e) {
                GtnhWebTerminal.LOG.warn("Could not push the backpack change to the online player's client", e);
            }
            return;
        }
        if (handle.offlineTag == null || handle.offlineFile == null) {
            throw new ServerActions.ActionProblem(500, "GTNH playerdata is not loaded");
        }
        try {
            if (!handle.offlineTag.equals(readNbt(handle.offlineFile, handle.uuid)))
                throw new ServerActions.ActionProblem(409, "玩家数据已变化");
        } catch (IOException failure) {
            throw new ServerActions.ActionProblem(500, "无法核对玩家数据");
        }
        // Keep every untouched NBT compound, including armor and mod-defined extra slots.
        NBTTagList previous = handle.offlineTag.getTagList("Inventory", 10);
        NBTTagList next = new NBTTagList();
        for (int i = 0; i < previous.tagCount(); i++) {
            NBTTagCompound entry = previous.getCompoundTagAt(i);
            int index = entry.getByte("Slot") & 255;
            if (index != fromSlot && index != toSlot) next.appendTag(entry);
        }
        for (int index : new int[] { fromSlot, toSlot }) {
            if (index < 0) continue;
            ItemStack stack = handle.inventory.mainInventory[index];
            if (stack == null) continue;
            NBTTagCompound entry = stack.writeToNBT(new NBTTagCompound());
            entry.setByte("Slot", (byte) index);
            next.appendTag(entry);
        }
        handle.offlineTag.setTag("Inventory", next);
        try {
            writeNbt(handle.offlineFile, handle.offlineTag, handle.uuid);
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not write GTNH playerdata for {}", handle.uuid, e);
            throw new ServerActions.ActionProblem(500, "Could not save GTNH playerdata for " + handle.name);
        }
    }

    /**
     * Publish a complete detached backpack transaction.  The before image is
     * checked immediately before mutation so a stale web request cannot overwrite
     * a newer online/offline inventory. Hunt changes publish vitals, main and armor together.
     */
    static void commitTransaction(MinecraftServer server, Handle handle, ItemStack[] before, ItemStack[] next)
        throws ServerActions.ActionProblem {
        commitTransaction(server, handle, before, next, null, null);
    }

    static void commitTransaction(MinecraftServer server, Handle handle, ItemStack[] before, ItemStack[] next,
        HuntVitals vitals, ItemStack[] armor) throws ServerActions.ActionProblem {
        if (handle == null || !handle.exists || handle.inventory == null
            || before == null || next == null || before.length != MAIN_SIZE || next.length != MAIN_SIZE) {
            throw new ServerActions.ActionProblem(400, "Invalid backpack transaction");
        }
        verifyOwner(server, handle);
        for (int i = 0; i < MAIN_SIZE; i++) {
            ItemStack current = handle.inventory.mainInventory[i];
            if (!ItemStack.areItemStacksEqual(before[i], current)) {
                throw new ServerActions.ActionProblem(409, "Backpack changed; refresh before committing");
            }
            ItemStack replacement = next[i];
            if (replacement != null && (replacement.getItem() == null || replacement.stackSize <= 0
                || replacement.stackSize > Math.min(handle.inventory.getInventoryStackLimit(), replacement.getMaxStackSize()))) {
                throw new ServerActions.ActionProblem(400, "Invalid stack in backpack transaction");
            }
        }
        if (!handle.online) {
            if (handle.offlineTag == null || handle.offlineFile == null) {
                throw new ServerActions.ActionProblem(500, "GTNH playerdata is not loaded");
            }
            try {
                if (!handle.offlineTag.equals(readNbt(handle.offlineFile, handle.uuid))) {
                    throw new ServerActions.ActionProblem(409, "Playerdata changed; refresh before committing");
                }
                NBTTagCompound root = (NBTTagCompound) handle.offlineTag.copy();
                patchInventory(root, before, next, handle.inventory.armorInventory, armor);
                if (vitals != null) vitals.save(root);
                writeNbt(handle.offlineFile, root, handle.uuid);
                System.arraycopy(next, 0, handle.inventory.mainInventory, 0, MAIN_SIZE);
                if (armor != null) System.arraycopy(armor, 0, handle.inventory.armorInventory, 0, ARMOR_SIZE);
                handle.offlineTag.setTag("Inventory", root.getTag("Inventory"));
                if (vitals != null) vitals.save(handle.offlineTag);
                return;
            } catch (IOException e) {
                GtnhWebTerminal.LOG.warn("Could not save backpack transaction for {}", handle.uuid, e);
                throw new ServerActions.ActionProblem(500, "Could not save backpack transaction");
            }
        }
        HuntVitals previous = vitals == null ? null : handle.vitals();
        ItemStack[] oldArmor = handle.inventory.armorInventory.clone();
        ItemStack[] rollback = new ItemStack[MAIN_SIZE];
        for (int i = 0; i < MAIN_SIZE; i++) rollback[i] = handle.inventory.mainInventory[i];
        try {
            for (int i = 0; i < MAIN_SIZE; i++) {
                if (!ItemStack.areItemStacksEqual(before[i], next[i]))
                    handle.inventory.mainInventory[i] = ItemStack.copyItemStack(next[i]);
            }
            if (armor != null) for (int i = 0; i < ARMOR_SIZE; i++) {
                if (!ItemStack.areItemStacksEqual(oldArmor[i], armor[i])) handle.inventory.armorInventory[i] = armor[i];
            }
            if (vitals != null) vitals.publish(handle.onlinePlayer);
            handle.inventory.markDirty();
            if (handle.onlinePlayer != null && handle.onlinePlayer.openContainer != null) {
                handle.onlinePlayer.openContainer.detectAndSendChanges();
            }
        } catch (Throwable failure) {
            System.arraycopy(rollback, 0, handle.inventory.mainInventory, 0, MAIN_SIZE);
            System.arraycopy(oldArmor, 0, handle.inventory.armorInventory, 0, oldArmor.length);
            if (previous != null) previous.publish(handle.onlinePlayer);
            handle.inventory.markDirty();
            try {
                if (handle.onlinePlayer != null && handle.onlinePlayer.openContainer != null) {
                    handle.onlinePlayer.openContainer.detectAndSendChanges();
                }
            } catch (Throwable rollbackFailure) {
                GtnhWebTerminal.LOG.error("Could not synchronize backpack rollback", rollbackFailure);
            }
            throw new ServerActions.ActionProblem(500, "Could not synchronize backpack transaction");
        }
    }

    // Preserve raw NBT of untouched slots, including unidentified mod extensions. Armor uses
    // persistent slot IDs 100..103 even when a mod expands mainInventory to 37 slots.
    static void patchInventory(NBTTagCompound root, ItemStack[] before, ItemStack[] next,
        ItemStack[] worn, ItemStack[] armor) {
        NBTTagList list = root.getTagList("Inventory", 10);
        for (int i = 0; i < MAIN_SIZE; i++) replaceSlot(list, i, before[i], next[i]);
        if (armor != null) for (int i = 0; i < ARMOR_SIZE; i++) replaceSlot(list, 100 + i, worn[i], armor[i]);
        root.setTag("Inventory", list);
    }

    private static void replaceSlot(NBTTagList list, int index, ItemStack before, ItemStack after) {
        if (ItemStack.areItemStacksEqual(before, after)) return;
        for (int i = list.tagCount() - 1; i >= 0; i--) {
            if ((list.getCompoundTagAt(i).getByte("Slot") & 255) == index) list.removeTag(i);
        }
        if (after != null) {
            NBTTagCompound entry = after.writeToNBT(new NBTTagCompound());
            entry.setByte("Slot", (byte) index);
            list.appendTag(entry);
        }
    }

    /** Apply the entire debit to detached NBT, preserving the order and content of all other entries. */
    static void chargeOffline(Handle handle, int[] debit) throws ServerActions.ActionProblem {
        NBTTagCompound next = (NBTTagCompound) handle.offlineTag.copy();
        NBTTagList slots = next.getTagList("Inventory", 10);
        for (int i = slots.tagCount() - 1; i >= 0; i--) {
            NBTTagCompound entry = slots.getCompoundTagAt(i);
            int index = entry.getByte("Slot") & 255;
            if (index >= debit.length || debit[index] == 0) continue;
            int left = entry.getByte("Count") - debit[index];
            if (left == 0) slots.removeTag(i);
            else entry.setByte("Count", (byte) left);
        }

        Path target = handle.offlineFile.toPath();
        Path temp = null, previous = null;
        try {
            temp = Files.createTempFile(target.getParent(), "gtweb-", ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                CompressedStreamTools.writeCompressed(next, out);
            }
            previous = Files.createTempFile(target.getParent(), "gtweb-", ".bak");
            Files.copy(target, previous, StandardCopyOption.REPLACE_EXISTING);
            if (!handle.offlineTag.equals(readNbt(handle.offlineFile, handle.uuid))) {
                throw new ServerActions.ActionProblem(409, "Playerdata changed during platform payment");
            }
            // No non-atomic fallback: the caller must be able to undo placement on any failure.
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            temp = null;
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not save platform payment for {}", handle.uuid, e);
            throw new ServerActions.ActionProblem(500, "Could not save platform payment");
        } finally {
            if (temp != null) {
                discardStagedFile(temp);
                if (previous != null) discardStagedFile(previous);
            }
        }
        // Rotate the backup only on success. A backup rename failure must not undo a paid build.
        try {
            Path backup = target.resolveSibling(target.getFileName() + ".gtweb.bak");
            Files.move(previous, backup, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            GtnhWebTerminal.LOG.warn("Platform payment succeeded; previous save kept at {}", previous, e);
        }
    }

    private static void discardStagedFile(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not clean up staged platform payment file {}", path, e);
        }
    }

    private static final String BAG = "GtWebIdleBag";

    private static NBTTagCompound child(NBTTagCompound parent, String key) throws ServerActions.ActionProblem {
        if (parent.hasKey(key) && !parent.hasKey(key, 10)) {
            throw new ServerActions.ActionProblem(409, "Unexpected player tag: " + key);
        }
        return parent.getCompoundTag(key);
    }

    /** Server thread only. Stage additions in the detached offline NBT, never rewrite untouched slots. */
    static String importBag(MinecraftServer server, UUID uuid, String name, String file, String mode)
        throws ServerActions.ActionProblem {
        Handle handle = open(server, uuid, name);
        if (!handle.exists || handle.offlineTag == null)
            throw new ServerActions.ActionProblem(409, "Trial import requires a detached playerdata record");
        NBTTagCompound root = handle.offlineTag;
        NBTTagCompound forge = child(root, "ForgeData");
        NBTTagCompound persisted = child(forge, "PlayerPersisted");
        boolean imported = persisted.hasKey(BAG);
        NBTTagCompound bag = child(persisted, BAG);
        if (root.hasKey("GTWebIdleImportSource") || root.hasKey("GTWebIdlePending")) {
            throw new ServerActions.ActionProblem(409, "Legacy import detected; review playerdata before proceeding");
        }
        if (imported && "apply".equals(mode)) {
            throw new ServerActions.ActionProblem(409, "Backpack already imported; use claim for remaining stacks");
        }
        if (!imported && "claim".equals(mode)) throw new ServerActions.ActionProblem(409, "Nothing imported");

        NBTTagList queue;
        if (imported) {
            if (!file.equals(bag.getString("Source")) || !bag.hasKey("Pending", 9) || !bag.hasKey("Count", 3)) {
                throw new ServerActions.ActionProblem(409, "Wrong source name or invalid pending data");
            }
            queue = bag.getTagList("Pending", 10);
            if (queue.tagCount() != ((NBTTagList) bag.getTag("Pending")).tagCount() || queue.tagCount() > 1024) {
                throw new ServerActions.ActionProblem(409, "Invalid pending list");
            }
        } else {
            queue = new NBTTagList();
            for (ItemStack stack : GtIdleImport.backpackStacks(file)) {
                queue.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
        }

        NBTTagList slots = root.getTagList("Inventory", 10);
        NBTTagList pending = new NBTTagList();
        ItemStack[] main = handle.inventory.mainInventory;
        int slot = 0, moved = 0, remaining = 0;
        for (int i = 0; i < queue.tagCount(); i++) {
            NBTTagCompound entry = queue.getCompoundTagAt(i);
            ItemStack stack = ItemStack.loadItemStackFromNBT(entry);
            if (stack == null || stack.stackSize <= 0 || stack.stackSize > Math.min(64, stack.getMaxStackSize())
                || stack.stackSize > handle.inventory.getInventoryStackLimit() || entry.hasKey("Slot")) {
                throw new ServerActions.ActionProblem(409, "Invalid pending stack; no changes");
            }
            while (slot < main.length && main[slot] != null) slot++;
            if (slot == main.length) {
                pending.appendTag(entry);
                remaining += stack.stackSize;
            } else {
                NBTTagCompound addition = (NBTTagCompound) entry.copy();
                addition.setByte("Slot", (byte) slot++);
                slots.appendTag(addition);
                moved += stack.stackSize;
            }
        }
        if (imported && bag.getInteger("Count") != moved + remaining) {
            throw new ServerActions.ActionProblem(409, "Pending count mismatch; no changes");
        }
        String report = " player=" + name + " importedBefore=" + imported + " stacks=" + queue.tagCount()
            + " addedSlots=" + (queue.tagCount() - pending.tagCount()) + " items=" + moved
            + " pendingStacks=" + pending.tagCount() + " pendingItems=" + remaining;
        if ("check".equals(mode) || moved == 0) return "GTIdle backpack (no changes):" + report;
        bag.setString("Source", file);
        bag.setTag("Pending", pending);
        bag.setInteger("Count", remaining);
        persisted.setTag(BAG, bag);
        forge.setTag("PlayerPersisted", persisted);
        root.setTag("ForgeData", forge);
        root.setTag("Inventory", slots);
        try {
            writeNbt(handle.offlineFile, root, uuid);
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not save GTIdle backpack for {}", uuid, e);
            throw new ServerActions.ActionProblem(500, "Could not save backpack");
        }
        return "GTIdle backpack " + mode + ":" + report;
    }

    /**
     * First-time web onboarding: create a real, empty GTNH playerdata record for the
     * authenticated player without requiring a Minecraft client login. The same offline UUID
     * (or Microsoft UUID) is used by the game when that player later joins.
     */
    public static JsonObject initialize(MinecraftServer server, UUID uuid, String fallbackName)
        throws ServerActions.ActionProblem {
        Handle current = open(server, uuid, fallbackName);
        if (current.exists) {
            JsonObject existing = describe(server, uuid, fallbackName);
            existing.addProperty("created", false);
            return existing;
        }
        WorldServer world = server.worldServers == null || server.worldServers.length == 0 ? null : server.worldServers[0];
        if (world == null) throw new ServerActions.ActionProblem(503, "The overworld is not available");
        String name = current.name;
        NBTTagCompound tag = initialData(uuid, world.getSpawnPoint(), world.getWorldInfo().getGameType().getID());
        verifyOwner(server, current);
        try {
            // Never replace a save that appeared after the initial existence check.
            writeNew(current.offlineFile.toPath(), tag);
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not initialize GTNH playerdata for {}", uuid, e);
            throw new ServerActions.ActionProblem(500, "Could not initialize GTNH playerdata for " + name);
        }
        GtnhWebTerminal.LOG.info("Initialized empty GTNH playerdata for {} ({}) from the Web Terminal", name, uuid);
        JsonObject created = describe(server, uuid, fallbackName);
        created.addProperty("created", true);
        return created;
    }

    /**
     * Operator-only local test fixture: create/replace an offline player's saved backpack with a
     * deterministic, full player NBT record (36 main slots + two worn pieces). It never touches an
     * online player's live inventory.
     */
    public static JsonObject setupFixture(MinecraftServer server, String rawName) throws ServerActions.ActionProblem {
        String name = rawName == null ? "" : rawName.trim();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) {
            throw new ServerActions.ActionProblem(400, "Player name must be 3-16 letters, digits or underscores");
        }
        UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        File file = playerDataFile(server, uuid);
        Handle current = open(server, uuid, name);
        if (current.exists && current.offlineTag == null)
            throw new ServerActions.ActionProblem(409, "Fixture requires a detached playerdata record");

        NBTTagCompound tag;
        InventoryPlayer inventory;
        if (current.exists) {
            tag = current.offlineTag;
            inventory = current.inventory;
        } else {
            WorldServer world = server.worldServers[0];
            tag = initialData(uuid, world.getSpawnPoint(), world.getWorldInfo().getGameType().getID());
            inventory = new InventoryPlayer((EntityPlayer) null);
        }

        for (int i = 0; i < inventory.mainInventory.length; i++) inventory.mainInventory[i] = null;
        for (int i = 0; i < inventory.armorInventory.length; i++) inventory.armorInventory[i] = null;
        inventory.mainInventory[0] = new ItemStack(Items.diamond_pickaxe, 1);
        inventory.mainInventory[0].setItemDamage(137);
        inventory.mainInventory[0].addEnchantment(Enchantment.efficiency, 2);
        inventory.mainInventory[1] = new ItemStack(Items.diamond_sword, 1);
        inventory.mainInventory[2] = new ItemStack(Items.bread, 5);
        inventory.mainInventory[3] = new ItemStack(Items.stick, 32);
        inventory.mainInventory[4] = new ItemStack(Items.apple, 3);
        inventory.mainInventory[10] = new ItemStack(Items.apple, 2);
        inventory.mainInventory[12] = new ItemStack(Items.iron_ingot, 4);
        inventory.mainInventory[15] = new ItemStack(Items.redstone, 8);
        inventory.mainInventory[20] = new ItemStack(Items.coal, 16);
        inventory.mainInventory[21] = new ItemStack(Items.coal, 8);
        inventory.mainInventory[30] = new ItemStack(Items.gold_ingot, 2);
        inventory.armorInventory[0] = new ItemStack(Items.leather_boots, 1);
        inventory.armorInventory[3] = new ItemStack(Items.leather_helmet, 1);
        inventory.currentItem = 0;
        tag.setTag("Inventory", inventory.writeToNBT(new NBTTagList()));
        tag.setInteger("SelectedItemSlot", 0);

        try {
            writeNbt(file, tag, uuid);
        } catch (IOException e) {
            GtnhWebTerminal.LOG.warn("Could not write the backpack fixture for {}", uuid, e);
            throw new ServerActions.ActionProblem(500, "Could not write the backpack fixture for " + name);
        }
        return describe(server, uuid, name);
    }

    // Vanilla 1.7.10 persistent defaults. Absent mod properties initialize through their own
    // normal load hooks. No entity construction, chunk lookup, login event or quest credit.
    static NBTTagCompound initialData(UUID uuid, ChunkCoordinates spawn, int mode) {
        NBTTagCompound root = new NBTTagCompound();
        root.setLong("UUIDMost", uuid.getMostSignificantBits());
        root.setLong("UUIDLeast", uuid.getLeastSignificantBits());
        root.setInteger("Dimension", 0);
        root.setInteger("playerGameType", mode);
        NBTTagList pos = new NBTTagList(), motion = new NBTTagList(), rotation = new NBTTagList();
        for (double coordinate : new double[] { spawn.posX + 0.5D, spawn.posY + 1D, spawn.posZ + 0.5D }) {
            pos.appendTag(new net.minecraft.nbt.NBTTagDouble(coordinate));
            motion.appendTag(new net.minecraft.nbt.NBTTagDouble(0D));
        }
        rotation.appendTag(new net.minecraft.nbt.NBTTagFloat(0F));
        rotation.appendTag(new net.minecraft.nbt.NBTTagFloat(0F));
        root.setTag("Pos", pos);
        root.setTag("Motion", motion);
        root.setTag("Rotation", rotation);
        root.setShort("Air", (short) 300);
        root.setShort("Fire", (short) -1);
        root.setTag("Inventory", new NBTTagList());
        root.setTag("EnderItems", new NBTTagList());
        root.setInteger("SelectedItemSlot", 0);
        root.setInteger("XpLevel", 0);
        root.setInteger("XpTotal", 0);
        root.setFloat("XpP", 0F);
        HuntVitals vitals = new HuntVitals();
        vitals.health = vitals.maxHealth;
        vitals.save(root);
        net.minecraft.entity.player.PlayerCapabilities abilities = new net.minecraft.entity.player.PlayerCapabilities();
        net.minecraft.world.WorldSettings.GameType.getByID(mode).configurePlayerCapabilities(abilities);
        abilities.writeCapabilitiesToNBT(root);
        NBTTagCompound forge = new NBTTagCompound();
        forge.setTag("PlayerPersisted", new NBTTagCompound());
        root.setTag("ForgeData", forge);
        return root;
    }

    private static File playerDataFile(MinecraftServer server, UUID uuid) throws ServerActions.ActionProblem {
        WorldServer[] worlds = server.worldServers;
        WorldServer world = worlds == null || worlds.length == 0 ? null : worlds[0];
        if (world == null || world.getSaveHandler() == null) {
            throw new ServerActions.ActionProblem(503, "The overworld save handler is not available");
        }
        File directory = new File(world.getSaveHandler().getWorldDirectory(), "playerdata");
        return new File(directory, uuid.toString() + ".dat");
    }

    private static NBTTagCompound readNbt(File file, UUID uuid) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            NBTTagCompound tag = CompressedStreamTools.readCompressed(in);
            if (tag == null) throw new IOException("Empty playerdata: " + uuid);
            return tag;
        }
    }

    private static void writeNew(Path target, NBTTagCompound tag) throws IOException {
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "gtweb-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                CompressedStreamTools.writeCompressed(tag, out);
            }
            Files.move(temp, target);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void writeNbt(File target, NBTTagCompound tag, UUID uuid) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create playerdata directory");
        }
        if (target.isFile()) {
            File backup = new File(parent, target.getName() + ".gtweb.bak");
            Files.copy(target.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Path temp = target.toPath().resolveSibling(target.getName() + ".gtweb.tmp");
        try (OutputStream out = Files.newOutputStream(temp)) {
            CompressedStreamTools.writeCompressed(tag, out);
        }
        try {
            Files.move(
                temp,
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static final String PENDING = "GTWebQuestPending";
    private static final String HOST_RECEIPT = "GTWebHostQuest";

    // An integrated owner reloads from level.dat before playerdata. Keep one durable high-water mark
    // outside both files. Never try to decide an ambiguous BQ transaction by replaying it.
    private static Path hostReceipt(MinecraftServer server, Handle h) throws ServerActions.ActionProblem {
        if (!h.online || server.isDedicatedServer() || !h.name.equals(server.getServerOwner())) return null;
        return playerDataFile(server, h.uuid).toPath().resolveSibling(h.uuid + ".gtweb-quest");
    }

    static void checkHostReceipt(MinecraftServer server, Handle h) throws ServerActions.ActionProblem {
        Path marker = hostReceipt(server, h);
        if (marker == null || Files.notExists(marker)) return;
        String loaded = h.onlinePlayer.getEntityData().getCompoundTag("PlayerPersisted").getString(HOST_RECEIPT);
        try {
            if (!loaded.isEmpty() && Files.size(marker) <= 512
                && loaded.equals(new String(Files.readAllBytes(marker), StandardCharsets.UTF_8))) return;
        } catch (IOException unreadable) {
            throw new ServerActions.ActionProblem(500, "房主任务凭据读取失败，请核对存档");
        }
        throw new ServerActions.ActionProblem(409, "房主任务凭据与已加载背包不一致，请核对世界、玩家与任务存档");
    }

    private static void recordIntent(Path marker, String token) throws IOException {
        Files.createDirectories(marker.getParent());
        Path temporary = marker.resolveSibling(marker.getFileName() + ".tmp");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(temporary.toFile())) {
            out.write(token.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        Files.move(temporary, marker, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static NBTTagCompound experienceOf(Handle h) {
        NBTTagCompound xp = new NBTTagCompound();
        EntityPlayerMP p = h.onlinePlayer;
        xp.setInteger("XpLevel", p == null ? h.offlineTag.getInteger("XpLevel") : p.experienceLevel);
        xp.setInteger("XpTotal", p == null ? h.offlineTag.getInteger("XpTotal") : p.experienceTotal);
        xp.setFloat("XpP", p == null ? h.offlineTag.getFloat("XpP") : p.experience);
        return xp;
    }

    static boolean questPending(Handle h) {
        if (h.trade != null || (h.offlineTag != null && h.offlineTag.hasKey(PENDING))) return true;
        NBTTagCompound forge = h.online ? h.onlinePlayer.getEntityData() : h.offlineTag.getCompoundTag("ForgeData");
        return forge.getCompoundTag("PlayerPersisted").hasKey(PENDING);
    }

    static void questCommit(MinecraftServer server, Handle h, ItemStack[] before, ItemStack[] next,
        NBTTagCompound xp, int levels, int points, String reason, boolean payout) throws ServerActions.ActionProblem {
        if (questPending(h)) throw new ServerActions.ActionProblem(409, "上次任务交易待核对");
        checkHostReceipt(server, h);
        NBTTagCompound reward = (NBTTagCompound) xp.copy();
        QuestRules.experience(reward, levels, points);
        ItemStack[] result = new ItemStack[MAIN_SIZE];
        for (int i = 0; i < MAIN_SIZE; i++) {
            ItemStack stack = next[i];
            if (stack != null && (stack.getItem() == null || stack.stackSize <= 0 ||
                stack.stackSize > Math.min(h.inventory.getInventoryStackLimit(), stack.getMaxStackSize())))
                throw new ServerActions.ActionProblem(409, "无效物品数量");
            result[i] = ItemStack.copyItemStack(stack);
        }
        String token = reason + "/" + UUID.randomUUID();
        h.expected = payout ? before : result;
        h.reserved = result;
        h.priorXp = xp;
        h.rewardXp = reward;
        persistQuest(server, h, before, h.expected, xp, token);
    }

    static void finishQuest(MinecraftServer server, Handle h) throws ServerActions.ActionProblem {
        if (h.trade == null) throw new ServerActions.ActionProblem(409, "交易凭据已失效");
        persistQuest(server, h, h.expected, h.reserved, h.rewardXp, null);
        h.expected = h.reserved = null;
        h.priorXp = h.rewardXp = null;
    }

    private static void validateQuest(MinecraftServer server, Handle h, ItemStack[] before)
        throws ServerActions.ActionProblem {
        verifyOwner(server, h);
        if (!experienceOf(h).equals(h.priorXp)) throw new ServerActions.ActionProblem(409, "经验已变化");
        for (int i = 0; i < MAIN_SIZE; i++)
            if (!ItemStack.areItemStacksEqual(before[i], h.inventory.mainInventory[i]))
                throw new ServerActions.ActionProblem(409, "背包已变化");
    }

    private static void persistQuest(MinecraftServer server, Handle h, ItemStack[] before, ItemStack[] next,
        NBTTagCompound xp, String token) throws ServerActions.ActionProblem {
        validateQuest(server, h, before);
        EntityPlayerMP player = h.onlinePlayer;
        File file = h.online ? playerDataFile(server, h.uuid) : h.offlineFile;
        Path marker = hostReceipt(server, h);
        try {
            NBTTagCompound snapshot = h.offlineTag;
            if (h.online) {
                // Always serialize the current entity. Disk data is never a base for a live write.
                snapshot = new NBTTagCompound();
                player.writeToNBT(snapshot);
            }
            NBTTagCompound root = (NBTTagCompound) snapshot.copy();
            NBTTagCompound forge = child(root, "ForgeData"), persisted = child(forge, "PlayerPersisted");
            if (token == null) {
                if (!h.trade.equals(persisted.getCompoundTag(PENDING).getString("token")))
                    throw new ServerActions.ActionProblem(409, "任务交易已变化");
                persisted.removeTag(PENDING);
                if (marker != null) persisted.setString(HOST_RECEIPT, h.trade);
            } else {
                if (persisted.hasKey(PENDING)) throw new ServerActions.ActionProblem(409, "任务交易待核对");
                NBTTagCompound receipt = new NBTTagCompound();
                receipt.setString("token", token);
                receipt.setTag("xp", h.rewardXp.copy());
                NBTTagCompound plan = (NBTTagCompound) root.copy();
                patchInventory(plan, before, h.reserved, null, null);
                receipt.setTag("inventory", plan.getTag("Inventory"));
                persisted.setTag(PENDING, receipt);
            }
            forge.setTag("PlayerPersisted", persisted);
            root.setTag("ForgeData", forge);
            patchInventory(root, before, next, null, null);
            if (!xp.equals(h.priorXp)) {
                root.setInteger("XpLevel", xp.getInteger("XpLevel"));
                root.setInteger("XpTotal", xp.getInteger("XpTotal"));
                root.setFloat("XpP", xp.getFloat("XpP"));
            }
            ItemStack[] publish = new ItemStack[MAIN_SIZE];
            for (int i = 0; i < MAIN_SIZE; i++) publish[i] = ItemStack.copyItemStack(next[i]);
            validateQuest(server, h, before);
            if (!h.online && !h.offlineTag.equals(readNbt(file, h.uuid)))
                throw new ServerActions.ActionProblem(409, "玩家数据已变化");
            if (marker != null && token != null) recordIntent(marker, token);
            writeNbt(file, root, h.uuid);
            h.trade = token;
            if (!h.online) h.offlineTag = root;
            for (int i = 0; i < MAIN_SIZE; i++)
                if (!ItemStack.areItemStacksEqual(before[i], next[i])) h.inventory.mainInventory[i] = publish[i];
            if (h.online) {
                NBTTagCompound live = player.getEntityData();
                NBTTagCompound data = live.getCompoundTag("PlayerPersisted");
                if (token == null) {
                    data.removeTag(PENDING);
                    if (marker != null) data.setString(HOST_RECEIPT, persisted.getString(HOST_RECEIPT));
                } else data.setTag(PENDING, persisted.getTag(PENDING));
                live.setTag("PlayerPersisted", data);
                player.experienceLevel = xp.getInteger("XpLevel");
                player.experienceTotal = xp.getInteger("XpTotal");
                player.experience = xp.getFloat("XpP");
                try {
                    h.inventory.markDirty();
                    if (player.inventoryContainer != null) player.inventoryContainer.detectAndSendChanges();
                    if (player.openContainer != null && player.openContainer != player.inventoryContainer)
                        player.openContainer.detectAndSendChanges();
                    if (!xp.equals(h.priorXp)) player.playerNetServerHandler.sendPacket(
                        new net.minecraft.network.play.server.S1FPacketSetExperience(
                            player.experience, player.experienceTotal, player.experienceLevel));
                } catch (RuntimeException | LinkageError failure) {
                    GtnhWebTerminal.LOG.warn("Quest transaction saved, client refresh deferred for {}", h.uuid, failure);
                }
            }
        } catch (IOException e) {
            throw new ServerActions.ActionProblem(500, "任务背包保存失败，请核对");
        }
    }

    private static String itemName(ItemStack stack) {
        String name = Item.itemRegistry.getNameForObject(stack.getItem());
        return name == null ? "unknown" : name;
    }
}
