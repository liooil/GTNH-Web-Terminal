package dev.liooil.gtnhwebterminal;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;

import dev.liooil.gtnhwebterminal.PlayerInventoryAccess.Handle;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Server thread only. Reserve nothing during the quote; commit once, after placement succeeds. */
final class PlatformPayment {
    private final MinecraftServer server;
    private final Handle player;
    private final Map<Block, Integer> missing = new LinkedHashMap<>();
    private final ItemStack[] before = new ItemStack[PlayerInventoryAccess.MAIN_SIZE];
    private final int[] debit = new int[PlayerInventoryAccess.MAIN_SIZE];
    private boolean attempted;

    private PlatformPayment(MinecraftServer server, Handle player) {
        this.server = server;
        this.player = player;
    }

    static PlatformPayment prepare(MinecraftServer server, UUID uuid, String name, Map<Block, Integer> cost)
        throws ActionProblem {
        Handle player = PlayerInventoryAccess.open(server, uuid, name);
        PlatformPayment payment = new PlatformPayment(server, player);
        for (Map.Entry<Block, Integer> material : cost.entrySet()) {
            Block block = material.getKey();
            int needed = material.getValue();
            Item item = Item.getItemFromBlock(block);
            String id = Block.blockRegistry.getNameForObject(block);
            if (needed < 0 || item == null || id == null || (!id.startsWith("minecraft:")
                && block != PlatformPlan.clearGlass())) {
                throw new ActionProblem(500, "Invalid platform material");
            }
            if (player.exists) needed = payment.plan(item, needed);
            if (needed > 0) payment.missing.put(block, needed);
        }
        return payment;
    }

    private int plan(Item item, int needed) {
        ItemStack[] main = player.inventory.mainInventory;
        // GTNH can append slots to mainInventory. Never charge those, armor or the cursor.
        for (int i = 0; i < Math.min(main.length, debit.length) && needed > 0; i++) {
            ItemStack stack = main[i];
            if (stack == null || stack.getItem() != item || stack.getItemDamage() != 0 || stack.hasTagCompound()
                || stack.stackSize <= 0 || stack.stackSize > stack.getMaxStackSize() || !player.plainSlot(i)) continue;
            int take = Math.min(needed, stack.stackSize - debit[i]);
            before[i] = stack.copy();
            debit[i] += take;
            needed -= take;
        }
        return needed;
    }

    Map<Block, Integer> missing() {
        return Collections.unmodifiableMap(missing);
    }

    void commit() throws ActionProblem {
        if (attempted) throw new ActionProblem(409, "Platform payment already attempted");
        attempted = true;
        if (!missing.isEmpty()) throw new ActionProblem(409, "Missing platform materials");
        Handle current = PlayerInventoryAccess.open(server, player.uuid, player.name);
        if (!current.exists || current.onlinePlayer != player.onlinePlayer
            || (current.online && current.inventory != player.inventory)) {
            throw new ActionProblem(409, "Player inventory changed during placement");
        }
        ItemStack[] main = current.inventory.mainInventory;
        for (int i = 0; i < debit.length; i++) {
            if (debit[i] == 0) continue;
            if (i >= main.length || !ItemStack.areItemStacksEqual(before[i], main[i]) || !current.plainSlot(i)) {
                throw new ActionProblem(409, "Platform materials changed in slot " + i);
            }
        }
        if (current.online) chargeOnline(current);
        else PlayerInventoryAccess.chargeOffline(current, debit);
    }

    private void chargeOnline(Handle current) throws ActionProblem {
        ItemStack[] main = current.inventory.mainInventory;
        ItemStack[] original = main.clone();
        boolean dirty = current.inventory.inventoryChanged;
        try {
            for (int i = 0; i < debit.length; i++) {
                if (debit[i] == 0) continue;
                int left = before[i].stackSize - debit[i];
                main[i] = left == 0 ? null : before[i].copy();
                if (left > 0) main[i].stackSize = left;
            }
            current.inventory.markDirty();
            sync(current);
        } catch (Throwable failure) {
            for (int i = 0; i < debit.length; i++) {
                if (debit[i] != 0) main[i] = original[i];
            }
            current.inventory.inventoryChanged = dirty;
            try {
                sync(current);
            } catch (Throwable retry) {
                GtnhWebTerminal.LOG.warn("Could not sync restored platform materials", retry);
            }
            GtnhWebTerminal.LOG.warn("Rolled back platform payment for {}", current.uuid, failure);
            throw new ActionProblem(500, "Could not charge platform materials");
        }
    }

    private static void sync(Handle current) {
        if (current.onlinePlayer.openContainer != null) {
            current.onlinePlayer.openContainer.detectAndSendChanges();
        } else if (current.onlinePlayer.inventoryContainer != null) {
            current.onlinePlayer.inventoryContainer.detectAndSendChanges();
        }
    }
}
