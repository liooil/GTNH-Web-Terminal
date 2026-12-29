package dev.liooil.gtnhwebterminal;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.TreeSet;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** Optimistic concurrency token for the exact stack the player saw. Never send raw stack NBT. */
final class SlotStamp {
    private SlotStamp() {}

    // A compound is unordered. Stack.copy() can change the iteration order of its nested maps.
    private static void writeCanonical(NBTBase value, DataOutputStream data) throws IOException {
        data.writeByte(value.getId());
        if (value instanceof NBTTagCompound) {
            NBTTagCompound compound = (NBTTagCompound) value;
            TreeSet<String> keys = new TreeSet<>(compound.func_150296_c());
            data.writeInt(keys.size());
            for (String key : keys) {
                data.writeUTF(key);
                writeCanonical(compound.getTag(key), data);
            }
        } else if (value instanceof NBTTagList) {
            NBTTagList list = (NBTTagList) value;
            data.writeInt(list.tagCount());
            data.writeByte(list.func_150303_d());
            // 1.7.10 has no generic indexed getter. Only mutate a detached list, in reverse order.
            NBTTagList copy = (NBTTagList) list.copy();
            while (copy.tagCount() > 0) writeCanonical(copy.removeTag(copy.tagCount() - 1), data);
        } else {
            NBTTagCompound wrapper = new NBTTagCompound();
            wrapper.setTag("v", value);
            CompressedStreamTools.write(wrapper, data);
        }
    }

    static String of(ItemStack stack) {
        if (stack == null) return "empty";
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(buffer);
            data.writeInt(stack.stackSize);
            writeCanonical(stack.writeToNBT(new NBTTagCompound()), data);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray());
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot fingerprint stack", e);
        }
    }
}
