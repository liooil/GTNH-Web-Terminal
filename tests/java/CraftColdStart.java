package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

import com.google.gson.JsonObject;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.nbt.NBTTagCompound;

/** Grid-only cold JVM. No game, FML, world, player or network. */
public final class CraftColdStart {
    public static void main(String[] args) throws Exception {
        int rows = Integer.parseInt(args[0]);
        int outputs = rows / 2;
        Item.itemRegistry.addObject(1, "paper", new Item());
        Item.itemRegistry.addObject(2, "feather", new Item());
        Item.itemRegistry.addObject(3, "reeds", new Item());
        Item variant = new Item();
        Item.itemRegistry.addObject(4, "fixture:variant", variant);
        CraftingManager manager = CraftingManager.getInstance();
        manager.recipes = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            int n = i % outputs;
            int meta = n % 3 == 1 ? n % 24000 : n - (n + 1) / 3;
            ItemStack stack = n == 0 ? new ItemStack(Items.paper) : new ItemStack(variant, 1, meta);
            if (n % 3 == 1) {
                NBTTagCompound tag = new NBTTagCompound();
                tag.setInteger("serial", n);
                tag.setString("material", "test");
                stack.setTagCompound(tag);
            }
            manager.recipes.add(new ShapedRecipes(1, 1, new ItemStack[] { new ItemStack(Items.reeds) }, stack));
        }
        Collections.shuffle(manager.recipes, new Random(42));
        long start = System.nanoTime();
        RecipeBook.warmUp();
        long ready = System.nanoTime();
        CraftCenter.Catalog catalog = RecipeBook.crafting();
        assert catalog.entries.size() == outputs;
        assert TinkerCraft.calls == 1 && GtnhI18n.labels == outputs - 1;
        Item.idReads = 0;
        long requested = System.nanoTime();
        JsonObject page = catalog.search("", 0);
        long blank = System.nanoTime();
        int reads = Item.idReads;
        JsonObject again = catalog.search("", 0);
        long repeat = System.nanoTime();
        int labels = GtnhI18n.labels;
        assert catalog.search("no-match", 0).getAsJsonArray("items").size() == 0;
        long filter = System.nanoTime();
        assert catalog.search("no-match", 0).getAsJsonArray("items").size() == 0;
        long end = System.nanoTime();
        System.out.printf("rows=%d keys=%d warm=%.2f blank=%.2f again=%.2f filter=%.2f repeat=%.2f ms idReads=%d%n",
            rows, catalog.entries.size(), (ready-start)/1e6, (blank-requested)/1e6, (repeat-blank)/1e6,
            (filter-repeat)/1e6, (end-filter)/1e6, reads);
        assert reads == 0 && GtnhI18n.labels == labels : "repeated hashing or label scan on request";
        assert page.equals(again);
        assert page.getAsJsonArray("items").size() == 24 && page.get("more").getAsBoolean();
        assert page.getAsJsonArray("items").get(0).getAsJsonObject().get("key").getAsString().equals("minecraft:paper@0");
        assert catalog.search("variant 1", 0).getAsJsonArray("items").size() > 0;
        assert catalog.search("", outputs - 2).getAsJsonArray("items").size() == 2;
        if (rows <= 1000) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (;;) {
                for (com.google.gson.JsonElement item : page.getAsJsonArray("items"))
                    assert seen.add(item.getAsJsonObject().get("key").getAsString());
                assert page.get("nextOffset").getAsInt() == seen.size();
                if (!page.get("more").getAsBoolean()) break;
                assert page.getAsJsonArray("items").size() == 24;
                page = catalog.search("", seen.size());
            }
            assert seen.equals(catalog.entries.keySet());
        }
        // Same registry size, different identities. Warm-up must not cache availability.
        Collections.fill(manager.recipes, manager.recipes.stream()
            .filter(row -> row.getRecipeOutput().getItem() == Items.paper).findFirst().get());
        JsonObject request = new JsonObject();
        request.addProperty("type", "craft.search");
        JsonObject current = CraftCenter.run(new net.minecraft.server.MinecraftServer(), request,
            java.util.UUID.randomUUID(), "fixture");
        assert current.getAsJsonArray("items").size() == 1 && !current.get("more").getAsBoolean();
        assert TinkerCraft.calls == 1;
        RecipeBook.reset();
        manager.recipes.clear();
        RecipeBook.warmUp();
        assert RecipeBook.crafting().entries.isEmpty() && TinkerCraft.calls == 2;
        System.out.println("PASS craft catalog");
    }
}
