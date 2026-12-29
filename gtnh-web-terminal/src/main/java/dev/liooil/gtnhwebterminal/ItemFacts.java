package dev.liooil.gtnhwebterminal;

import java.util.Locale;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.Materials;
import gregtech.api.items.MetaGeneratedItemX32;
import gregtech.api.items.MetaGeneratedTool;
import gregtech.api.objects.ItemData;
import gregtech.api.util.GTOreDictUnificator;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** Optional, bounded slot details. Never invoke client tooltips or serialize arbitrary tags. */
public final class ItemFacts {
    private static final Pattern FORMATTING = Pattern.compile("(?i)\u00a7[0-9a-fk-or]|\\p{Cntrl}");

    private ItemFacts() {}

    public static void add(JsonObject slot, ItemStack stack) {
        if (slot == null || stack == null || stack.stackSize <= 0) return;
        // Even damage getters can initialize NBT in third-party items. Only pass a copy to mod code.
        ItemStack copy;
        try {
            if (stack.getItem() == null) return;
            copy = stack.copy();
        } catch (RuntimeException | LinkageError ignored) {
            return;
        }

        NBTTagCompound tag = copy.getTagCompound();
        NBTTagCompound tool = null;
        if (tag != null) {
            try {
                // Read the GT5U counters directly: invoking MetaGeneratedTool methods requires
                // optional Forestry, Railcraft and BuildCraft interfaces at compile time.
                if (tag.hasKey("GT.ToolStats", 10) && copy.getItem() instanceof MetaGeneratedTool) {
                    tool = tag.getCompoundTag("GT.ToolStats");
                }
                addTags(slot, tag);
            } catch (RuntimeException | LinkageError ignored) {
                // Malformed display data must not discard the rest of the slot.
            }
        }
        try {
            addDurability(slot, copy, tool);
        } catch (RuntimeException | LinkageError ignored) {
            // A broken damage hook does not preclude material data.
        }
        try {
            addMaterial(slot, copy, tool);
        } catch (RuntimeException | LinkageError ignored) {
            // An unavailable ore association or icon is not fatal to an inventory scan.
        }
    }

    private static void addTags(JsonObject slot, NBTTagCompound tag) {
        if (tag.getBoolean("Unbreakable")) slot.addProperty("unbreakable", true);
        int cost = tag.getInteger("RepairCost");
        if (cost > 0) slot.addProperty("repairCost", cost);
        if (tag.hasKey("GT.ItemCharge", 4)) {
            long charge = tag.getLong("GT.ItemCharge");
            if (charge >= 0) slot.addProperty("chargeEU", charge);
        }
        if (tag.hasKey("display", 10)) {
            NBTTagList lines = tag.getCompoundTag("display").getTagList("Lore", 8);
            JsonArray lore = new JsonArray();
            for (int i = 0; i < Math.min(lines.tagCount(), 16); i++) {
                String text = plain(lines.getStringTagAt(i));
                if (!text.isEmpty()) lore.add(new JsonPrimitive(text));
            }
            if (lore.size() > 0) slot.add("lore", lore);
        }
        if (tag.hasKey("ench", 9) || tag.hasKey("StoredEnchantments", 9)) {
            JsonArray enchants = new JsonArray();
            addEnchants(enchants, tag.getTagList("ench", 10));
            addEnchants(enchants, tag.getTagList("StoredEnchantments", 10));
            if (enchants.size() > 0) slot.add("enchants", enchants);
        }
    }

    private static void addEnchants(JsonArray out, NBTTagList list) {
        for (int i = 0; i < Math.min(list.tagCount(), 32) && out.size() < 32; i++) {
            try {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                if (!entry.hasKey("id", 99)) continue;
                int id = entry.getInteger("id");
                int level = entry.getInteger("lvl");
                if (id < 0 || id >= Enchantment.enchantmentsList.length || level <= 0) continue;
                Enchantment enchantment = Enchantment.enchantmentsList[id];
                if (enchantment == null) continue;
                String name = plain(GtnhI18n.name(enchantment.getName()));
                String key = "enchantment.level." + level;
                String rank = GtnhI18n.name(key);
                if (!name.isEmpty()) out.add(new JsonPrimitive(name + " " + (key.equals(rank) ? level : rank)));
            } catch (RuntimeException | LinkageError ignored) {
                // A missing mod enchantment must not hide the remaining entries.
            }
        }
    }

    private static String plain(String text) {
        if (text.length() > 256) text = text.substring(0, Character.isHighSurrogate(text.charAt(255)) ? 255 : 256);
        return FORMATTING.matcher(text).replaceAll("").trim();
    }

    private static void addDurability(JsonObject slot, ItemStack stack, NBTTagCompound tool) {
        if (slot.has("unbreakable")) return;
        long max, used;
        if (tool != null) {
            // GT uses metadata for tool identity and keeps wear in separate long counters.
            max = tool.getLong("MaxDamage");
            used = tool.getLong("Damage");
        } else {
            if (!stack.isItemStackDamageable()) return;
            max = stack.getMaxDamage();
            used = stack.getItemDamageForDisplay();
        }
        if (max <= 0) return;
        JsonObject durability = new JsonObject();
        durability.addProperty("remaining", Math.max(0, max - Math.max(0, used)));
        durability.addProperty("max", max);
        slot.add("durability", durability);
    }

    private static void addMaterial(JsonObject slot, ItemStack stack, NBTTagCompound tool) {
        if (stack.getItem() instanceof ItemArmor) {
            ItemArmor armor = (ItemArmor) stack.getItem();
            if (armor.getArmorMaterial() == ItemArmor.ArmorMaterial.CLOTH) {
                slot.addProperty("tint", hex(armor.getColor(stack)));
            }
        }

        Materials material;
        if (tool != null) {
            material = Materials.getRealMaterial(tool.getString("PrimaryMaterial"));
        } else {
            ItemData data = GTOreDictUnificator.getAssociation(stack);
            if (data == null) return;
            material = data.mMaterial.mMaterial;
        }
        if (material == null || material == Materials._NULL || material == Materials.Empty) return;
        String key = material.getLocalizedNameKey().toLowerCase(Locale.ROOT);
        String label = GtnhI18n.name(key);
        if (key.equals(label)) label = material.getDefaultLocalName();
        if (label != null && !label.isEmpty()) slot.addProperty("material", plain(label));

        // An ore dictionary match alone does not make e.g. a vanilla iron ingot tintable.
        if (!(stack.getItem() instanceof MetaGeneratedItemX32)) return;
        int meta = stack.getItemDamage();
        if (!Materials.isMaterialItem(meta) || GregTechAPI.sGeneratedMaterials[meta % 1000] != material) return;
        String icon = GtnhArtwork.iconUrlForStack(stack);
        if (icon == null || !GtnhArtwork.gray(icon)) return;
        short[] rgb = material.mRGBa;
        slot.addProperty("tint", hex((rgb[0] << 16) | (rgb[1] << 8) | rgb[2]));
    }

    private static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06x", rgb & 0xffffff);
    }
}
