package dev.liooil.gtnhwebterminal;

import java.util.Arrays;
import java.util.Collections;
import java.util.ArrayList;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import gregtech.api.util.GTShapedRecipe;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapedOreRecipe;

// Isolated unit test. No FML bootstrap, world, server, player or disk-backed inventory.
public final class PaperRegression {
    private static final String KEY = "minecraft:paper@0";
    private static final int ANY = OreDictionary.WILDCARD_VALUE;

    private static JsonObject plan(RecipeBook book, BackpackTxn bag, boolean bench, int count, boolean execute)
        throws Exception {
        return new CraftCenter(book.crafting, null, bench, bag).plan(KEY, count, execute);
    }

    private static void checkRow(JsonObject plan, int count, int times) {
        JsonArray steps = plan.getAsJsonArray("steps");
        assert steps.size() == 1 && plan.getAsJsonArray("missing").size() == 0 : plan;
        JsonObject step = steps.get(0).getAsJsonObject();
        assert step.get("recipeClass").getAsString().equals(GTShapedRecipe.class.getName()) : step;
        assert step.get("width").getAsInt() == 3 && step.get("bench").getAsBoolean() : step;
        assert step.get("times").getAsInt() == times && !step.has("webOnly") : step;
        assert step.getAsJsonArray("inputs").size() == 3;
        for (JsonElement e : step.getAsJsonArray("inputs")) {
            JsonObject s = e.getAsJsonObject();
            assert s.get("key").getAsString().equals("minecraft:reeds@0") && s.get("count").getAsInt() == 1 : s;
        }
        assert plan.get("runs").getAsInt() == times && plan.get("perRun").getAsInt() * times == count;
        assert plan.getAsJsonObject("output").get("count").getAsInt() == count : plan;
    }

    private static final java.util.UUID USER = java.util.UUID.randomUUID();
    private static final net.minecraft.server.MinecraftServer SERVER = new net.minecraft.server.MinecraftServer();

    // Inject only the crafting index. Full preload also reads GT machine maps, which need FML.
    private static JsonObject request(RecipeBook book, BackpackTxn bag, String stamp) throws Exception {
        return request(book, bag, 1, stamp);
    }

    private static JsonObject request(RecipeBook book, BackpackTxn bag, int runs, String stamp) throws Exception {
        var field = RecipeBook.class.getDeclaredField("index");
        field.setAccessible(true);
        field.set(null, book);
        BackpackTxn.current = bag;
        JsonObject request = new JsonObject();
        request.addProperty("type", stamp == null ? "craft.plan" : "craft.execute");
        request.addProperty("key", KEY);
        request.addProperty("count", runs);
        if (stamp != null) request.addProperty("planStamp", stamp);
        return CraftCenter.run(SERVER, request, USER, "fixture");
    }

    private static void rejectStamp(RecipeBook book, BackpackTxn bag, String stamp, String reason) throws Exception {
        rejectStamp(book, bag, 1, stamp, reason);
    }

    private static void rejectStamp(RecipeBook book, BackpackTxn bag, int runs, String stamp, String reason) throws Exception {
        int events = QuestEvents.crafted;
        try {
            request(book, bag, runs, stamp);
            throw new AssertionError("Accepted stale plan");
        } catch (ServerActions.ActionProblem e) {
            assert e.status == 409 && e.getMessage().contains(reason) : e;
            assert !bag.committed && events == QuestEvents.crafted;
        }
    }

    private static int amount(BackpackTxn bag, Item item) {
        int count = 0;
        for (ItemStack s : bag.slots) if (s != null && s.getItem() == item) count += s.stackSize;
        return count;
    }

    public static void main(String[] args) throws Exception {
        int next = 1;
        for (String id : Arrays.asList("paper", "reeds", "string", "feather", "clay_ball", "water_bucket", "bucket")) {
            Item.itemRegistry.addObject(next++, id, new Item());
        }
        Item wood = new Item();
        Item.itemRegistry.addObject(next, "gregtech:gt.metaitem.01", wood);

        // Real Forge and GT5U constructors. The two registrations stand for the two loading phases.
        int yield = Integer.parseInt(args[0]);
        GTShapedRecipe cane = new GTShapedRecipe(new ItemStack(Items.paper, yield), true, false, null, null,
            "XXX", 'X', new ItemStack(Items.reeds, 1, ANY));
        IRecipe pulp = new ShapedOreRecipe(new ItemStack(Items.paper, 2), "WWW", "WBW", "WWW",
            'W', new ItemStack(wood, 1, 2809), 'B', Items.water_bucket);
        assert cane.getInput().length == 3;
        for (Object cell : cane.getInput()) assert ((ItemStack) cell).getItemDamage() == ANY;

        CraftingManager manager = CraftingManager.getInstance();
        BackpackTxn bag = new BackpackTxn(20);
        manager.recipes = Collections.singletonList(cane);
        RecipeBook book = new RecipeBook();
        book.indexCrafting();
        assert manager.getRecipeList().equals(Collections.singletonList(cane));
        assert book.crafting.entries.get(KEY).get(0).recipe == cane;
        assert book.crafting.search("paper", 0).getAsJsonArray("items").get(0).getAsJsonObject()
            .get("count").getAsInt() == yield;
        JsonArray uses = book.query(bag.slots[0], true, 0).getAsJsonArray("recipes");
        assert uses.size() == 1 : uses;
        JsonObject use = uses.get(0).getAsJsonObject();
        assert use.get("width").getAsInt() == 3 && use.get("height").getAsInt() == 1 && !use.has("webOnly");
        assert use.getAsJsonArray("outputs").get(0).getAsJsonObject().get("item").getAsString().equals("minecraft:paper");

        JsonObject blocked = plan(book, bag, false, 1, false);
        checkRow(blocked, yield, 1);
        assert !blocked.get("ready").getAsBoolean() && blocked.get("reason").getAsString().contains("工作台");
        try {
            plan(book, bag, false, 1, true);
            throw new AssertionError("Crafted without bench");
        } catch (ServerActions.ActionProblem e) {
            assert e.status == 409 && e.getMessage().contains("工作台");
        }
        JsonObject preview = plan(book, bag, true, 1, false);
        checkRow(preview, yield, 1);
        assert preview.get("ready").getAsBoolean() && !bag.committed && bag.slots[0].stackSize == 20;
        checkRow(plan(book, bag, true, 1, true), yield, 1);
        assert bag.committed && bag.slots[0].stackSize == 17;
        assert bag.slots[1].getItem() == Items.clay_ball && bag.slots[1].stackSize == 48;
        assert bag.slots[2].getItem() == Items.paper && bag.slots[2].stackSize == yield;
        BackpackTxn exact = new BackpackTxn(3);
        checkRow(plan(book, exact, true, 1, true), yield, 1);
        assert exact.slots[0].getItem() == Items.paper && exact.slots[0].stackSize == yield;
        BackpackTxn batch = new BackpackTxn(20);
        checkRow(plan(book, batch, true, 2, true), 2 * yield, 2);
        assert batch.slots[0].stackSize == 14;
        BackpackTxn shortBag = new BackpackTxn(2);
        try {
            plan(book, shortBag, true, 1, true);
            throw new AssertionError("Crafted with only two reeds");
        } catch (ServerActions.ActionProblem e) {
            assert e.status == 409 && !shortBag.committed && shortBag.slots[0].stackSize == 2;
        }

        // A second click needs a new preview of the committed slots, including the first output.
        BackpackTxn first = new BackpackTxn(12);
        for (int runs : new int[] {0, 65}) {
            try {
                request(book, first, runs, null);
                throw new AssertionError("Out-of-range runs");
            } catch (ServerActions.ActionProblem e) {
                assert e.status == 400 && e.getMessage().contains("合成次数") && !first.committed;
            }
        }
        String wrongCount = request(book, first, 1, null).get("planStamp").getAsString();
        rejectStamp(book, first, 2, wrongCount, "背包或配方已变化");
        assert amount(first, Items.reeds) == 12;
        String firstStamp = request(book, first, 2, null).get("planStamp").getAsString();
        assert request(book, first, 2, firstStamp).get("executed").getAsBoolean();
        assert first.committed && amount(first, Items.reeds) == 6 && amount(first, Items.paper) == 2 * yield;
        BackpackTxn second = new BackpackTxn(0);
        System.arraycopy(first.slots, 0, second.slots, 0, first.slots.length);
        String secondStamp = request(book, second, 2, null).get("planStamp").getAsString();
        assert !firstStamp.equals(secondStamp);
        rejectStamp(book, second, 2, firstStamp, "背包或配方已变化");
        assert request(book, second, 2, secondStamp).get("executed").getAsBoolean();
        assert second.committed && amount(second, Items.reeds) == 0 && amount(second, Items.paper) == 4 * yield;
        JsonObject depleted = request(book, second, 2, null);
        assert !depleted.get("ready").getAsBoolean() && !depleted.has("planStamp");
        assert depleted.getAsJsonArray("missing").get(0).getAsJsonObject().get("count").getAsInt() == 6;

        // Exact keys precede wildcard rows in the paged uses lookup.
        manager.recipes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            manager.recipes.add(new ShapedOreRecipe(new ItemStack(Items.feather), "X", 'X', Items.reeds));
        }
        manager.recipes.add(cane); // The wildcard row must really exist to appear on page two.
        RecipeBook paged = new RecipeBook();
        paged.indexCrafting();
        JsonObject page = paged.query(bag.slots[0], true, 0);
        assert page.get("more").getAsBoolean();
        assert paged.query(bag.slots[0], true, page.get("nextOffset").getAsInt()).get("recipes").equals(uses);

        manager.recipes = Arrays.asList(cane, pulp);
        RecipeBook unchanged = new RecipeBook();
        unchanged.indexCrafting();
        assert unchanged.crafting.entries.get(KEY).size() == 2;
        assert !unchanged.query(bag.slots[0], true, 0).getAsJsonArray("recipes").get(0).getAsJsonObject().has("webOnly");

        // A complete alternative wins if cane is insufficient, without depending on branch order.
        BackpackTxn both = new BackpackTxn(2);
        both.slots[2] = new ItemStack(wood, 8, 2809);
        both.slots[3] = new ItemStack(Items.water_bucket);
        JsonObject woodPlan = plan(unchanged, both, true, 1, false);
        assert woodPlan.get("ready").getAsBoolean() && woodPlan.toString().contains("water_bucket") : woodPlan;

        // One cane run is possible, but only the second row can complete both runs.
        // Its yield is two even when the first registered recipe makes five.
        BackpackTxn alternate = new BackpackTxn(3);
        alternate.slots[2] = new ItemStack(wood, 16, 2809);
        alternate.slots[3] = new ItemStack(Items.water_bucket);
        alternate.slots[4] = new ItemStack(Items.water_bucket);
        JsonObject two = request(unchanged, alternate, 2, null);
        assert two.get("ready").getAsBoolean() && two.get("perRun").getAsInt() == 2 : two;
        assert two.getAsJsonObject("output").get("count").getAsInt() == 4 : two;
        assert two.getAsJsonArray("steps").size() == 1 && !two.toString().contains("minecraft:reeds");
        request(unchanged, alternate, 2, two.get("planStamp").getAsString());
        assert alternate.committed && amount(alternate, Items.reeds) == 3 && amount(alternate, wood) == 0;
        assert amount(alternate, Items.bucket) == 2 && amount(alternate, Items.paper) == 4;

        // Exercise the public action path. A stale index cannot rescue a removed object.
        BackpackTxn pending = new BackpackTxn(20);
        String stamp = request(book, pending, null).get("planStamp").getAsString();
        // The result still matches the grid, but object identity changed under the preview.
        manager.recipes = Collections.singletonList(new GTShapedRecipe(new ItemStack(Items.paper, yield),
            true, false, null, null, "XXX", 'X', new ItemStack(Items.reeds, 1, ANY)));
        rejectStamp(book, pending, stamp, "注册配方已变化");
        manager.recipes = Collections.singletonList(cane);
        stamp = request(book, pending, null).get("planStamp").getAsString();
        manager.recipes = Collections.singletonList(pulp);
        rejectStamp(book, pending, stamp, "注册配方已变化");
        assert amount(pending, Items.reeds) == 20 && amount(pending, Items.paper) == 0;

        for (boolean enabled : new boolean[]{false, true}) {
            Config.allowProgression = enabled;
            RecipeBook late = new RecipeBook();
            late.indexCrafting();
            assert manager.getRecipeList().equals(Collections.singletonList(pulp));
            assert late.crafting.entries.get(KEY).size() == 1 && late.crafting.entries.get(KEY).get(0).recipe == pulp;
            assert late.query(pending.slots[0], true, 0).getAsJsonArray("recipes").size() == 0;
            JsonObject broken = plan(late, pending, true, 1, false);
            assert !broken.get("ready").getAsBoolean() && broken.getAsJsonArray("missing").size() == 2 : broken;
            assert broken.toString().contains("gregtech:gt.metaitem.01@2809") && broken.toString().contains("water_bucket");
            assert !broken.toString().contains("webOnly") && !broken.toString().contains("minecraft:reeds");
            try {
                plan(late, pending, true, 1, true);
                throw new AssertionError("Deleted cane row was revived");
            } catch (ServerActions.ActionProblem e) {
                assert e.status == 409 && !pending.committed && amount(pending, Items.reeds) == 20;
            }
        }

        RecipeBook live = new RecipeBook();
        live.indexCrafting();
        JsonObject available = request(live, both, null);
        assert available.get("ready").getAsBoolean() && !available.toString().contains("webOnly");
        stamp = available.get("planStamp").getAsString();
        PlotClaims.bench = false;
        JsonObject noBench = request(live, both, null);
        assert !noBench.has("planStamp") && noBench.get("reason").getAsString().contains("工作台");
        rejectStamp(live, both, stamp, "背包或配方已变化");
        PlotClaims.bench = true;
        stamp = request(live, both, null).get("planStamp").getAsString();
        both.slots[1].stackSize--; // Other client changed a slot while the plan was open.
        rejectStamp(live, both, stamp, "背包或配方已变化");
        assert both.slots[1].stackSize == 47 && both.slots[2].stackSize == 8;
        stamp = request(live, both, null).get("planStamp").getAsString();
        int events = QuestEvents.crafted;
        JsonObject done = request(live, both, stamp);
        assert done.get("executed").getAsBoolean() && both.committed && QuestEvents.crafted == events + 1;
        assert amount(both, wood) == 0 && amount(both, Items.water_bucket) == 0;
        assert amount(both, Items.bucket) == 1 && amount(both, Items.paper) == 2;
        assert amount(both, Items.reeds) == 2 && amount(both, Items.clay_ball) == 47;
        // Restore identical inputs to distinguish nonce consumption from a changed fingerprint.
        BackpackTxn replay = new BackpackTxn(2);
        replay.slots[1].stackSize = 47;
        replay.slots[2] = new ItemStack(wood, 8, 2809);
        replay.slots[3] = new ItemStack(Items.water_bucket);
        rejectStamp(live, replay, stamp, "背包或配方已变化");

        // No output-specific ban or grant. This isolated test row is never installed into GTNH.
        String stringKey = "minecraft:string@0";
        assert !live.crafting.entries.containsKey(stringKey);
        IRecipe thread = new ShapedOreRecipe(new ItemStack(Items.string), "X", 'X', Items.reeds);
        manager.recipes = Collections.singletonList(thread);
        RecipeBook threadBook = new RecipeBook();
        threadBook.indexCrafting();
        BackpackTxn threadBag = new BackpackTxn(3);
        new CraftCenter(threadBook.crafting, null, false, threadBag).plan(stringKey, 3, true);
        assert threadBag.committed && amount(threadBag, Items.reeds) == 0 && amount(threadBag, Items.string) == 3;
        assert !threadBook.crafting.entries.containsKey(KEY);

        // A changed native count invalidates the previous sample. Only a fresh index can accept it.
        manager.recipes = Collections.singletonList(cane);
        cane.getRecipeOutput().stackSize = yield + 1;
        BackpackTxn dynamic = new BackpackTxn(3);
        try {
            plan(book, dynamic, true, 1, true);
            throw new AssertionError("Accepted changed native count without reindexing");
        } catch (ServerActions.ActionProblem e) {
            assert e.status == 409 && !dynamic.committed && amount(dynamic, Items.reeds) == 3;
        }
        RecipeBook refreshed = new RecipeBook();
        refreshed.indexCrafting();
        checkRow(plan(refreshed, dynamic, true, 1, true), yield + 1, 1);
        assert amount(dynamic, Items.paper) == yield + 1;
        cane.getRecipeOutput().stackSize = yield;

        // Keep the row registered so rejection must depend on matches, not removal.
        cane.getInput()[1] = new ItemStack(Items.clay_ball);
        BackpackTxn changed = new BackpackTxn(20);
        try {
            plan(book, changed, true, 1, true);
            throw new AssertionError("Ignored native mismatch");
        } catch (ServerActions.ActionProblem e) {
            assert e.status == 409 && !changed.committed && changed.slots[0].stackSize == 20;
        }
        System.out.println("PASS removed, stale, replay, pulp return and registry-only string");
        RecipeBook.reset();
        System.out.println("GT5U paper passed, native count=" + yield);
    }
}

// The local doubles below isolate persistent inventory and display hooks. RecipeBook, CraftCenter, ItemStack,
// InventoryCrafting, GTShapedRecipe and ShapedOreRecipe are the production implementations.
final class BackpackTxn {
    final ItemStack[] slots = new ItemStack[36];
    static BackpackTxn current;
    boolean committed;
    BackpackTxn(int reeds) {
        slots[0] = new ItemStack(Items.reeds, reeds);
        slots[1] = new ItemStack(Items.clay_ball, 48);
    }
    void commit() { assert !committed; committed = true; }
    static BackpackTxn open(net.minecraft.server.MinecraftServer server, java.util.UUID id, String name) {
        return current;
    }
}

final class GtnhI18n {
    static int labels;
    static String item(ItemStack stack) {
        labels++;
        if (stack.hasTagCompound()) return "Variant " + stack.getTagCompound().getInteger("serial");
        throw new UnsupportedOperationException("No display hooks in unit test");
    }
}

final class PlotClaims {
    static boolean bench = true;
    static boolean hasBench(net.minecraft.world.WorldServer world, java.util.UUID user) { return bench; }
}

final class TinkerCraft {
    static int calls;
    static void register(CraftCenter.Catalog catalog) { calls++; } // No special stations in this grid-only fixture.
}

final class QuestEvents {
    static int crafted;
    static void crafted(ItemStack output) { crafted++; }
}
