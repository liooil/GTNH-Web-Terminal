package dev.liooil.gtnhwebterminal;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.tileentity.TileEntityFurnace;

/** Kitchen discovery only. Costs, alternatives and results belong to the live recipe registries. */
final class Kitchen {
    private static final List<String> DISHES = Arrays.asList(
        "minecraft:bowl@0","minecraft:stick@0","gregtech:gt.metatool.01@34","gregtech:gt.metatool.01@14",
        "gregtech:gt.metatool.01@24","iguanatweakstconstruct:claybucketunfired@0",
        "minecraft:bucket@0","minecraft:shears@0","gregtech:gt.metaitem.02@32200","gregtech:gt.metaitem.02@32201",
        "natura:berrymedley@0","harvestcraft:freshwateritem@0","harvestcraft:boiledwateritem@0",
        "harvestcraft:teaitem@0","harvestcraft:blueberrysmoothieitem@0","harvestcraft:raisinsitem@0",
        "harvestcraft:pamapplesapling@0","harvestcraft:teaseeditem@0","harvestcraft:grapeseeditem@0",
        "harvestcraft:blueberryseeditem@0","minecraft:bread@0","harvestcraft:juiceritem@0",
        "harvestcraft:potitem@0","harvestcraft:butteritem@0","harvestcraft:cheeseitem@0");
    static boolean includes(String key) { return DISHES.contains(key); }

    // Main-thread single-use confirmations. Expiry/eviction only requires a fresh preview.
    private static final java.util.LinkedHashMap<String,String> previews = new java.util.LinkedHashMap<>();

    static void clearPreviews() { previews.clear(); }

    static String offer(String fingerprint) {
        if (previews.size() >= 512) previews.remove(previews.keySet().iterator().next());
        String nonce = UUID.randomUUID().toString();
        previews.put(nonce,fingerprint);
        return nonce;
    }

    static boolean consume(String nonce,String fingerprint) {
        return fingerprint.equals(previews.remove(nonce));
    }

    static String stamp(UUID user, ItemStack[] bag, String key, int count, JsonObject plan) {
        StringBuilder raw = new StringBuilder().append(user).append('/').append(key).append('/').append(count);
        for (ItemStack stack:bag) raw.append('/').append(SlotStamp.of(stack));
        return UUID.nameUUIDFromBytes(raw.append(plan).toString().getBytes(StandardCharsets.UTF_8)).toString();
    }

    static JsonObject menu(CraftCenter.Catalog book, net.minecraft.server.MinecraftServer server, UUID uuid,
        String name) throws ServerActions.ActionProblem {
        PlayerInventoryAccess.Handle handle = PlayerInventoryAccess.open(server,uuid,name);
        BackpackTxn txn = new BackpackTxn(server,handle);
        JsonObject out = new JsonObject();
        Meals.describe(handle,txn.slots,out);
        JsonArray dishes = new JsonArray(), heat = new JsonArray();
        java.util.BitSet live = book.liveRows();
        for (String key: DISHES) {
            List<CraftCenter.Pattern> choices = book.entries.get(key);
            if (choices == null) continue;
            for (CraftCenter.Pattern pattern: choices) {
                if (pattern.recipe == null || !pattern.available(live)) continue;
                JsonObject row = CraftCenter.item(pattern.out, pattern.out.stackSize);
                row.addProperty("key",key);
                dishes.add(row);
                break;
            }
        }
        for (int i=0;i<txn.slots.length;i++) {
            ItemStack stack = txn.slots[i];
            if (stack == null) continue;
            ItemStack product = FurnaceRecipes.smelting().getSmeltingResult(stack.copy());
            boolean fuel = TileEntityFurnace.isItemFuel(stack.copy());
            if (product == null && !fuel) continue;
            JsonObject row = new JsonObject();
            row.addProperty("slot",i);
            row.addProperty("stamp",SlotStamp.of(stack));
            row.addProperty("fuel",fuel);
            if (product != null) row.add("result",RecipeBook.item(product,product.stackSize));
            heat.add(row);
        }
        out.add("dishes",dishes);
        out.add("heat",heat);
        return out;
    }
}
