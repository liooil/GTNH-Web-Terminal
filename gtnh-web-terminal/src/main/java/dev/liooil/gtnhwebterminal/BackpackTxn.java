package dev.liooil.gtnhwebterminal;

import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;

/**
 * Detached, all-or-nothing edit of the 36 writable backpack slots.  A transaction
 * never exposes the live InventoryPlayer; callers may freely change {@link #slots}
 * and the live inventory is touched only by the final commit.
 */
public final class BackpackTxn {

    public final ItemStack[] slots;
    private final MinecraftServer server;
    private final PlayerInventoryAccess.Handle handle;
    private final ItemStack[] before;
    private final net.minecraft.nbt.NBTTagCompound experience;
    private boolean committed;

    BackpackTxn(MinecraftServer server, PlayerInventoryAccess.Handle handle)
        throws ServerActions.ActionProblem {
        if (handle == null || !handle.exists || handle.inventory == null
            || handle.inventory.mainInventory.length < PlayerInventoryAccess.MAIN_SIZE) {
            throw new ServerActions.ActionProblem(404, "GTNH player inventory is unavailable");
        }
        this.server = server;
        this.handle = handle;
        this.experience = PlayerInventoryAccess.experienceOf(handle);
        this.before = new ItemStack[PlayerInventoryAccess.MAIN_SIZE];
        this.slots = new ItemStack[PlayerInventoryAccess.MAIN_SIZE];
        for (int i = 0; i < PlayerInventoryAccess.MAIN_SIZE; i++) {
            ItemStack stack = handle.inventory.mainInventory[i];
            if (stack != null && (stack.getItem() == null || stack.stackSize <= 0
                || stack.stackSize > Math.min(handle.inventory.getInventoryStackLimit(), stack.getMaxStackSize()))) {
                throw new ServerActions.ActionProblem(409, "Invalid stack in backpack slot " + i);
            }
            before[i] = stack == null ? null : stack.copy();
            slots[i] = stack == null ? null : stack.copy();
        }
    }

    /** Open a detached transaction for the authenticated player only. */
    public static BackpackTxn open(MinecraftServer server, UUID uuid, String name)
        throws ServerActions.ActionProblem {
        return new BackpackTxn(server, PlayerInventoryAccess.open(server, uuid, name));
    }

    /**
     * Add a stack to the detached backpack, merging compatible stacks first.  The
     * operation is itself atomic: a stack that cannot fit is rejected unchanged.
     */
    public void add(ItemStack input) throws ServerActions.ActionProblem {
        if (committed) throw new ServerActions.ActionProblem(409, "Backpack transaction is already committed");
        if (input == null || input.getItem() == null || input.stackSize <= 0) {
            throw new ServerActions.ActionProblem(400, "Invalid stack to add");
        }
        ItemStack[] addBefore = new ItemStack[slots.length];
        for (int i = 0; i < slots.length; i++) addBefore[i] = slots[i] == null ? null : slots[i].copy();
        int remaining = input.stackSize;
        int limit = Math.min(handle.inventory.getInventoryStackLimit(), input.getMaxStackSize());
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            ItemStack current = slots[i];
            if (current != null && current.isItemEqual(input) && ItemStack.areItemStackTagsEqual(current, input)
                && current.stackSize < Math.min(limit, current.getMaxStackSize())) {
                int room = Math.min(limit, current.getMaxStackSize()) - current.stackSize;
                int moved = Math.min(room, remaining);
                current.stackSize += moved;
                remaining -= moved;
            }
        }
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            if (slots[i] == null) {
                int moved = Math.min(limit, remaining);
                slots[i] = input.copy();
                slots[i].stackSize = moved;
                remaining -= moved;
            }
        }
        if (remaining != 0) {
            // Restore the detached copy so a failed add never leaves a partial edit.
            for (int i = 0; i < slots.length; i++) slots[i] = addBefore[i] == null ? null : addBefore[i].copy();
            throw new ServerActions.ActionProblem(409, "Backpack has no room for the requested items");
        }
    }

    // Debits are durable before credit. Rewards are reserved first and only paid after
    // BQ has durably closed the claim for all recipients, including the native client.
    void quest(int levels, int points, String reason, boolean payout) throws ServerActions.ActionProblem {
        if (committed) throw new ServerActions.ActionProblem(409, "交易已提交");
        PlayerInventoryAccess.questCommit(server, handle, before, slots, experience, levels, points, reason, payout);
        committed = true;
    }

    void commitHunt(HuntVitals vitals, ItemStack[] armor) throws ServerActions.ActionProblem {
        if (committed) throw new ServerActions.ActionProblem(409, "Backpack transaction is already committed");
        PlayerInventoryAccess.commitTransaction(server, handle, before, slots, vitals, armor);
        committed = true;
    }

    /** Revalidate and atomically publish the complete detached backpack. */
    public void commit() throws ServerActions.ActionProblem {
        if (committed) throw new ServerActions.ActionProblem(409, "Backpack transaction is already committed");
        PlayerInventoryAccess.commitTransaction(server, handle, before, slots);
        committed = true;
    }
}
