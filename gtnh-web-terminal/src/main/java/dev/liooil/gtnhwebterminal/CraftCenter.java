package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.liooil.gtnhwebterminal.RecipeBook.Choices;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraftforge.oredict.OreDictionary;

/** Server-thread station catalogue. The client selects an indexed result, never a recipe, cost or stack. */
final class CraftCenter {
    private static final int ANY = OreDictionary.WILDCARD_VALUE;
    private static final int MAX_RUNS = 64;
    private static final int MAX_STEPS = 384;
    private static final List<String> SUGGESTED = Arrays.asList(
        "minecraft:crafting_table", "minecraft:flint", "minecraft:planks", "minecraft:stick",
        "minecraft:chest", "minecraft:furnace", "tconstruct:pickaxe", "tconstruct:hatchet", "tconstruct:shovel",
        "minecraft:wooden_pickaxe", "minecraft:wooden_axe", "minecraft:wooden_shovel", "minecraft:wooden_hoe",
        "minecraft:wooden_sword", "minecraft:oak_stairs", "minecraft:stone_stairs", "etfuturum:white_bed",
        "battlegear2:shield.wood", "battlegear2:shield.hide", "battlegear2:spear.wood", "minecraft:torch", "minecraft:coal", "minecraft:coal_block", "minecraft:wooden_slab",
        "minecraft:fence", "minecraft:ladder", "minecraft:wool", "minecraft:bed",
        "minecraft:paper", "minecraft:wooden_door", "minecraft:trapdoor", "minecraft:stone_slab",
        "minecraft:stonebrick", "minecraft:brick_block", "minecraft:clay", "minecraft:bucket",
        "minecraft:bow", "minecraft:arrow", "minecraft:bowl", "minecraft:boat", "minecraft:sign",
        "minecraft:wooden_button", "minecraft:wooden_pressure_plate", "minecraft:lever", "minecraft:hopper",
        "tconstruct:blankpattern", "tconstruct:toolstationblock", "tconstruct:craftingstation");

    private static int meta(ItemStack s) { return Items.feather.getDamage(s); }

    private static String id(ItemStack s) {
        return Item.itemRegistry.getNameForObject(s.getItem()).toLowerCase(Locale.ROOT);
    }

    private static String key(ItemStack s) {
        String base = id(s) + "@" + meta(s);
        if (!s.hasTagCompound()) return base;
        // A single GT tool id represents many materials. Keep stable starter links for the original variants.
        if (tool(s)) {
            String material = s.getTagCompound().getCompoundTag("GT.ToolStats").getString("PrimaryMaterial");
            if ((meta(s)==14 && material.equals("Wood")) ||
                ((meta(s)==24 || meta(s)==34) && material.equals("Flint"))) return base;
        }
        if (id(s).startsWith("tconstruct:") && s.getTagCompound().hasKey("InfiTool")) return base;
        ItemStack unit=s.copy();
        unit.stackSize=1;
        return base+"~"+SlotStamp.of(unit);
    }

    private static boolean tool(ItemStack s) {
        return s.hasTagCompound() && s.getTagCompound().hasKey("GT.ToolStats");
    }

    // Display labels only. Never used to grant a recipe.
    private static String powder(ItemStack s) {
        if (!"gregtech:gt.metaitem.01".equals(id(s))) return null;
        switch (meta(s)) {
            case 2879: return "纸浆粉"; // GT5U MaterialsIDMap 879, dust prefix
            case 2890: return "玻璃粉";
            case 2939: return "石英砂粉";
            case 802: return "燧石小撮粉";
            case 1805: return "小堆黏土粉";
            case 2805: return "黏土粉";
            default: return null;
        }
    }


    private static String foundry(String key) {
        switch (key) {
            case "tconstruct:craftedsoil@1": return "砂浆";
            case "dreamcraft:unfiredsearedbrick@0": return "未烧制的焦黑砖坯";
            case "tconstruct:smeltery@0": return "冶炼炉控制器";
            case "tconstruct:smeltery@1": return "冶炼炉排液口";
            case "tconstruct:smeltery@2": return "焦黑砖块";
            case "tconstruct:lavatank@0": return "焦黑燃料槽";
            case "tconstruct:castingchannel@0": return "浇铸管道";
            case "tconstruct:searedblock@0": return "浇铸台";
            case "tconstruct:searedblock@1": return "浇铸龙头";
            case "tconstruct:searedblock@2": return "浇铸盆";
            default: return null;
        }
    }

    private static String alias(ItemStack s, String key) {
        if (tool(s) && !key.contains("~")) {
            switch (meta(s)) {
                case 34: return "燧石小刀";
                case 24: return "燧石研钵";
                case 14: return "木软锤";
                default: return null;
            }
        }
        switch (id(s)) {
            case "tconstruct:pickaxe": return "燧石镐";
            case "tconstruct:hatchet": return "燧石斧";
            case "tconstruct:shovel": return "燧石铲";
            case "minecraft:reeds": return "甘蔗";
            case "minecraft:paper": return "纸";
            case "minecraft:clay_ball": return "黏土球";
            case "dreamcraft:woodenbrickform": return "木制砖模";
            case "iguanatweakstconstruct:claybucketunfired": return "未烧制的陶桶";
            case "iguanatweakstconstruct:claybucketfired": return "空陶桶";
            case "iguanatweakstconstruct:claybucketwater": return "陶制水桶";
            case "tconstruct:materials": return meta(s) == 2 ? "焦黑砖（烧焦砖）" : null;
            case "gregtech:gt.metaitem.01": return powder(s);
            default: return foundry(key);
        }
    }

    static JsonObject item(ItemStack s, int count) {
        return item(s, count, key(s));
    }

    private static JsonObject item(ItemStack s, int count, String key) {
        JsonObject j = RecipeBook.item(s, count);
        j.addProperty("key", key);
        String label = alias(s, key);
        if (label != null) j.addProperty("label", label);
        return j;
    }

    static final class Catalog {
        final Map<String, List<Pattern>> entries = new LinkedHashMap<>();
        boolean initialized;
        private boolean reportedSearch;

        private final Map<Item,List<Pattern>> byItem = new java.util.IdentityHashMap<>();
        private final List<String> sortedKeys = new ArrayList<>();
        private final Map<String,String> labels = new java.util.HashMap<>();

        // Exact implementations only. An arbitrary subclass may need a machine, research or a custom GUI.
        static boolean gridRecipe(IRecipe recipe) {
            if (recipe == null) return false;
            Class<?> type = recipe.getClass();
            return type == net.minecraft.item.crafting.ShapedRecipes.class
                || type == net.minecraft.item.crafting.ShapelessRecipes.class
                || type == net.minecraftforge.oredict.ShapedOreRecipe.class
                || type == net.minecraftforge.oredict.ShapelessOreRecipe.class
                // CoreMod IScriptLoader registers ordinary grid recipes through these exact
                // Forge subclasses. RecipeBook reads their public inputs, and Pattern.apply
                // still requires the native matcher and result on the actual station grid.
                || type.getName().equals("com.dreammaster.recipes.ShapedUniversalRecipe")
                || type.getName().equals("com.dreammaster.recipes.ShapelessUniversalRecipe")
                || type.getName().equals("gregtech.api.util.GTShapedRecipe")
                || type.getName().equals("gregtech.api.util.GTShapelessRecipe");
        }

        void register(IRecipe recipe, ItemStack out, Object[] cells, int width) {
            if (!gridRecipe(recipe) || meta(out) == ANY || out.stackSize < 1 || out.stackSize > 64
                || cells.length == 0 || cells.length > 9 || width < 0 || width > 3
                || width > 0 && (cells.length % width != 0 || cells.length / width > 3)) return;
            boolean ingredient = false;
            for (Object cell:cells) {
                if (cell == null && width == 0) return;
                if (cell != null) ingredient = true;
            }
            if (!ingredient) return;
            // Universal recipes expose a padded 3x3 even for the two-by-two flint workbench.
            if (width > 0) {
                int left = width, top = 3, right = 0, bottom = 0;
                for (int i = 0; i < cells.length; i++) if (cells[i] != null) {
                    left = Math.min(left, i % width);
                    top = Math.min(top, i / width);
                    right = Math.max(right, i % width);
                    bottom = Math.max(bottom, i / width);
                }
                int w = right - left + 1;
                // Some shaped recipes (e.g. the unfired bucket) require the original empty
                // row above their ingredients. Preserve the registered grid for bench crafts.
                if (w > 2 || bottom - top + 1 > 2) {
                    add(new Pattern(recipe, out.copy(), cells, width));
                    return;
                }
                Object[] tight = new Object[w * (bottom - top + 1)];
                for (int y = top; y <= bottom; y++) {
                    System.arraycopy(cells, y * width + left, tight, (y - top) * w, w);
                }
                width = w;
                cells = tight;
            }
            add(new Pattern(recipe, out.copy(), cells, width));
        }

        // Identity, not equals or list length. A script can replace a row without changing either.
        // Keep only an index per recipe; a fresh bitset is enough for a whole recursive plan.
        private final Map<IRecipe,Integer> recipeIds = new java.util.IdentityHashMap<>();

        java.util.BitSet liveRows() {
            java.util.BitSet live = new java.util.BitSet(recipeIds.size());
            for (Object raw : net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()) {
                Integer index = recipeIds.get(raw);
                if (index != null) live.set(index);
            }
            return live;
        }

        void add(Pattern p) {
            if (p.recipe != null) p.registryIndex = recipeIds.computeIfAbsent(p.recipe, ignored -> recipeIds.size());
            entries.computeIfAbsent(key(p.out), k -> new ArrayList<>()).add(p);
            byItem.computeIfAbsent(p.out.getItem(), k -> new ArrayList<>()).add(p);
        }

        void initialize() {
            if (initialized) return;
            initialized = true;
            TinkerCraft.register(this);
        }

        private static int priority(String key, ItemStack sample) {
            if (tool(sample) && !key.contains("~")) return 10;
            if (powder(sample) != null || foundry(key) != null) return 40;
            int rank = SUGGESTED.indexOf(id(sample));
            return rank < 0 || meta(sample) > 0 ? 100 : rank;
        }

        void prepareOrder() {
            if (sortedKeys.size() == entries.size()) return;
            // Rank once per registered key. Rebuilding a tagged key inside the comparator
            // repeatedly copies, serializes and hashes the same stack throughout the sort.
            Map<Integer, List<String>> groups = new java.util.TreeMap<>();
            entries.forEach((key, patterns) -> groups
                .computeIfAbsent(priority(key, patterns.get(0).out), ignored -> new ArrayList<>()).add(key));
            sortedKeys.clear();
            for (List<String> keys : groups.values()) {
                keys.sort(null);
                sortedKeys.addAll(keys);
            }
        }

        private String label(String key, ItemStack sample) {
            return labels.computeIfAbsent(key, ignored -> {
                try {
                    String text = alias(sample, key);
                    if (text == null) text = GtnhI18n.item(sample.copy());
                    return text == null ? "" : text.toLowerCase(Locale.ROOT);
                } catch (RuntimeException | LinkageError unsupported) { return ""; }
            });
        }

        void prepareLabels() {
            entries.forEach((key, patterns) -> label(key, patterns.get(0).out));
        }

        JsonObject search(String query, int offset) {
            prepareOrder();
            java.util.BitSet live = liveRows();
            int matched=0;
            JsonArray page=new JsonArray();
            for(String k:sortedKeys) {
                ItemStack stack=null;
                for (Pattern p : entries.get(k)) if (p.available(live)) { stack=p.out; break; }
                if (stack==null) continue;
                if (!query.isEmpty() && !k.toLowerCase(Locale.ROOT).contains(query)
                    && !label(k, stack).contains(query)) continue;
                if(matched++<offset)continue;
                if(page.size()==24)break;
                page.add(item(stack,stack.stackSize,k));
            }
            JsonObject result = new JsonObject();
            result.add("items", page);
            result.addProperty("more", offset + page.size() < matched);
            result.addProperty("nextOffset", offset + page.size());
            return result;
        }
    }

    static class Pattern {
        final IRecipe recipe;
        private int registryIndex = -1;

        boolean available(java.util.BitSet live) {
            // A dedicated station adapter has no CraftingManager row.
            return recipe == null ? getClass() != Pattern.class : registryIndex >= 0 && live.get(registryIndex);
        }
        final ItemStack out;
        final Object[] cells;
        final int width;
        final boolean bench;
        Pattern(IRecipe recipe, ItemStack out, Object[] cells, int width) {
            this.recipe = recipe;
            this.out = out;
            this.cells = cells;
            this.width = width;
            bench = width == 0 ? cells.length > 4 : width > 2 || cells.length / width > 2;
        }

        String station() { return bench ? "工作台" : "随身"; }

        void estimateReturns(ItemStack[] inputs, List<ItemStack> returns) {
            for (ItemStack input : inputs) if (input != null && tool(input)) returns.add(input);
        }

        InventoryCrafting grid(ItemStack[] inputs) {
            int n = bench ? 3 : 2;
            InventoryCrafting grid = new InventoryCrafting(new Container() {
                @Override public boolean canInteractWith(EntityPlayer player) { return false; }
            }, n, n);
            for (int i = 0; i < inputs.length; i++) {
                if (inputs[i] == null) continue;
                grid.setInventorySlotContents(width == 0 ? i : i % width + n * (i / width), inputs[i].copy());
            }
            return grid;
        }

        ItemStack apply(ItemStack[] inputs, WorldServer world, List<ItemStack> returns)
            throws ReflectiveOperationException {
            InventoryCrafting grid=grid(inputs);
            if (!recipe.matches(grid, world)) return null;
            ItemStack result = recipe.getCraftingResult(grid);
            // Forge 1.7.10 SlotCrafting: consume one per occupied cell and process that stack, not an ore example.
            for (ItemStack s : inputs) if (s != null) {
                ItemStack unit = s.copy();
                if (!unit.getItem().hasContainerItem(unit)) continue;
                ItemStack back = unit.getItem().getContainerItem(unit);
                if (back != null && back.stackSize > 0
                    && (!back.isItemStackDamageable() || back.getItemDamage() <= back.getMaxDamage())) {
                    returns.add(back.copy());
                }
            }
            return result;
        }
    }

    private static boolean accepts(Object cell, ItemStack stack) {
        if (cell instanceof Choices) return ((Choices) cell).accepts(stack);
        ItemStack need = (ItemStack) cell;
        return need.getItem() == stack.getItem() && (meta(need) == ANY || meta(need) == meta(stack))
            && (!need.hasTagCompound() || ItemStack.areItemStackTagsEqual(need, stack));
    }

    private static final class Step {
        final Pattern pattern;
        final ItemStack[] inputs;
        final int depth;
        final ItemStack output;

        final List<ItemStack> returns;

        Step(Pattern pattern, int depth, ItemStack[] inputs, ItemStack output, List<ItemStack> returns) {
            this.returns=returns;
            this.pattern = pattern;
            this.depth = depth;
            this.inputs = inputs;
            this.output = output;
        }

        boolean same(Step other) {
            if (pattern != other.pattern || depth != other.depth || !ItemStack.areItemStacksEqual(output, other.output)) {
                return false;
            }
            for (int i = 0; i < inputs.length; i++) {
                if (!ItemStack.areItemStacksEqual(inputs[i], other.inputs[i])) return false;
            }
            return true;
        }

        JsonObject json(int times) {
            JsonObject j = new JsonObject();
            j.addProperty("depth", depth);
            j.addProperty("times", times);
            j.addProperty("width", pattern.width);
            j.addProperty("bench", pattern.bench);
            j.addProperty("station", pattern.station());
            if (pattern.recipe != null) {
                j.addProperty("recipeClass", pattern.recipe.getClass().getName());
                // The preview fingerprint must change even if a different indexed row looks identical.
                j.addProperty("recipeIndex", pattern.registryIndex);
            }
            j.add("output", item(output, times * output.stackSize));
            JsonArray in = new JsonArray();
            for (int i = 0; i < inputs.length; i++) {
                ItemStack s = inputs[i];
                if (s == null) {
                    in.add(JsonNull.INSTANCE);
                    continue;
                }
                JsonObject ingredient = item(s, 1);
                Object cell = pattern.cells[i];
                if (cell instanceof Choices) ingredient.addProperty("alternatives", ((Choices) cell).keys.size());
                in.add(ingredient);
            }
            j.add("inputs", in);
            JsonArray back=new JsonArray();
            for (ItemStack stack:returns) {
                JsonObject row=item(stack,stack.stackSize);
                if(stack.isItemStackDamageable())row.addProperty("wear",stack.getItemDamage());
                back.add(row);
            }
            j.add("returns",back);
            return j;
        }
    }

    // Branch-local stock. Slots are immutable between forks: take and put always replace rather than mutate.
    private static final class Stock {
        final ItemStack[] slots;
        final List<ItemStack> missing;
        final List<Step> steps;
        boolean needsBench;

        Stock(BackpackTxn txn) {
            slots = txn.slots.clone();
            missing = new ArrayList<>();
            steps = new ArrayList<>();
        }

        Stock(Stock prior) {
            slots = prior.slots.clone();
            missing = new ArrayList<>(prior.missing);
            steps = new ArrayList<>(prior.steps);
            needsBench = prior.needsBench;
        }

        ItemStack take(Object cell) {
            for (int i = 0; i < slots.length; i++) {
                ItemStack s = slots[i];
                if (s == null || !accepts(cell, s)) continue;
                ItemStack copy = s.copy();
                ItemStack unit = copy.splitStack(1);
                slots[i] = copy.stackSize == 0 ? null : copy;
                return unit;
            }
            return null;
        }

        void put(ItemStack output) throws ActionProblem {
            int left = output.stackSize;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < slots.length; i++) {
                    ItemStack s = slots[i];
                    if (pass == 0 ? s == null : s != null) continue;
                    if (s != null && (!s.isItemEqual(output) || !ItemStack.areItemStackTagsEqual(s, output))) continue;
                    int size = s == null ? 0 : s.stackSize;
                    int add = Math.min(left, Math.min(64, output.getMaxStackSize()) - size);
                    if (add <= 0) continue;
                    slots[i] = output.copy();
                    slots[i].stackSize = size + add;
                    left -= add;
                    if (left == 0) return;
                }
            }
            throw new ActionProblem(409, "背包空间不足，无法放入产物或返还物");
        }
    }


    private final Catalog catalog;
    private final WorldServer world;
    private final boolean bench;
    private final BackpackTxn txn;
    private final Set<String> path = new HashSet<>();
    private int budget = 2048;
    private Stock stock;
    private java.util.BitSet live;

    CraftCenter(Catalog catalog, WorldServer world, boolean bench, BackpackTxn txn) {
        this.txn = txn;
        this.catalog = catalog;
        this.world = world;
        this.bench = bench;
        stock = new Stock(txn);
    }

    private List<Pattern> sources(Object cell) {
        List<Pattern> options = new ArrayList<>();
        if (cell instanceof ItemStack) {
            ItemStack input=(ItemStack)cell;
            List<Pattern> rows=meta(input)==ANY || !input.hasTagCompound()
                ? catalog.byItem.getOrDefault(input.getItem(), java.util.Collections.emptyList())
                : catalog.entries.getOrDefault(key(input), java.util.Collections.emptyList());
            for (Pattern p:rows) {
                if (p.available(live) && accepts(cell,p.out)) options.add(p);
                if (options.size()>=128) break;
            }
        } else {
            Choices group = (Choices)cell;
            for (Item item : group.items) {
                for (Pattern p : catalog.byItem.getOrDefault(item, java.util.Collections.emptyList())) {
                    if (p.available(live) && group.accepts(p.out)) options.add(p);
                    if (options.size() >= 128) return options;
                }
            }
        }
        return options;
    }

    // Prefer real, accessible starter ingredients over opaque recycling recipes.
    private static final List<String> GATHERABLE = Arrays.asList("minecraft:log", "minecraft:gravel",
        "minecraft:sand", "minecraft:dirt", "minecraft:reeds", "minecraft:cobblestone",
        "minecraft:clay_ball");

    private static boolean gatherable(ItemStack s) {
        return GATHERABLE.contains(id(s)) && (meta(s) == 0 || meta(s) == ANY);
    }

    private int rank(Pattern p) {
        int rank = p.bench && !bench ? 100 : 0;
        for (Object cell : p.cells) if (cell != null) {
            boolean found = false;
            for (ItemStack s : stock.slots) if (s != null && accepts(cell, s)) {
                found = true;
                break;
            }
            if (!found) {
                ItemStack example = cell instanceof Choices ? ((Choices) cell).example : (ItemStack) cell;
                String id = id(example);
                if (gatherable(example)) rank += 1;
                else if (id.equals("tconstruct:toolstationblock") || id.equals("tconstruct:craftingstation")) rank += 35;
                else if (!catalog.byItem.containsKey(example.getItem()) && !(cell instanceof Choices)) rank += 250;
                else rank += tool(example) ? 16 : 1;
            }
        }
        return rank;
    }

    private ItemStack ingredient(Object cell, int depth) throws ActionProblem {
        ItemStack unit = stock.take(cell);
        if (unit != null) return unit;
        if (depth <= 10 && budget > 0 && craft(sources(cell), depth, 1) != null) {
            unit = stock.take(cell);
            if (unit != null) return unit;
        }
        ItemStack missing = (cell instanceof Choices ? ((Choices) cell).example : (ItemStack) cell).copy();
        // Show an obtainable stone variant when the registered ore list allows it. This is a missing
        // ingredient, not a replacement input: execution always requires stock and native matching.
        if (cell instanceof Choices && ((Choices) cell).accepts(new ItemStack(Blocks.stone))) {
            missing = new ItemStack(Blocks.stone);
        }
        missing.stackSize = 1;
        stock.missing.add(missing);
        return missing;
    }

    private ItemStack runOnce(Pattern p, int depth) throws ReflectiveOperationException, ActionProblem {
        if (budget <= 0) throw new ActionProblem(409, "计划过大，请减少合成次数");
        budget--;
        int missing = stock.missing.size();
        ItemStack[] inputs = new ItemStack[p.cells.length];
        for (int i = 0; i < inputs.length; i++) {
            if (p.cells[i] != null) inputs[i] = ingredient(p.cells[i], depth + 1);
        }
        if (stock.steps.size() >= MAX_STEPS) throw new ActionProblem(409, "计划过大，请减少合成次数");
        List<ItemStack> returns = new ArrayList<>();
        boolean estimate = stock.missing.size() > missing;
        if (estimate) p.estimateReturns(inputs, returns);
        ItemStack out = estimate ? p.out.copy() : p.apply(inputs, world, returns);
        if (out == null || out.getItem() != p.out.getItem() || meta(out) != meta(p.out)
            || (p.recipe != null && !ItemStack.areItemStackTagsEqual(out, p.out))
            || out.stackSize != p.out.stackSize || out.stackSize <= 0 || out.stackSize > 64) return null;
        for (ItemStack back : returns) stock.put(back);
        stock.put(out);
        stock.needsBench |= p.bench;
        stock.steps.add(new Step(p, depth, inputs, out, returns));
        return out;
    }

    // Try a whole batch per row, in stable rank/registration order. A rejected row spends
    // search budget but contributes no partial outputs, steps or shortages to the next one.
    private ItemStack craft(List<Pattern> candidates, int depth, int runs) throws ActionProblem {
        Stock before = stock, best = null;
        ItemStack result = null;
        ActionProblem failure = null;
        candidates.sort(Comparator.comparingInt(this::rank));
        int tried = 0;
        for (Pattern p : candidates) {
            if (!p.available(live)) continue;
            if (tried >= 12 || budget <= 0) break;
            String key = key(p.out);
            if (!path.add(key)) continue;
            tried++;
            stock = new Stock(before);
            try {
                ItemStack out = null;
                for (int run = 0; run < runs; run++) {
                    out = runOnce(p, depth);
                    if (out == null) break;
                }
                if (out == null) continue;
                boolean complete = stock.missing.size() == before.missing.size() && (bench || !stock.needsBench);
                if (complete || best == null || score(stock) < score(best)) {
                    best = stock;
                    result = out;
                }
                if (complete) break;
            } catch (ActionProblem e) {
                failure = e;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Only native results count. An incompatible hook invalidates this branch, never grants its sample.
            } finally {
                path.remove(key);
            }
        }
        stock = best == null ? before : best;
        if (best == null && failure != null) throw failure;
        return result;
    }

    private int score(Stock branch) {
        int unavailable = 0;
        for (ItemStack s : branch.missing) if (!gatherable(s)) unavailable++;
        return unavailable * 10000 + branch.missing.size() * 10
            + (!bench && branch.needsBench ? 5000 : 0) + branch.steps.size();
    }

    JsonObject plan(String key, int count, boolean execute) throws ActionProblem {
        if (count < 1 || count > MAX_RUNS) throw new ActionProblem(400, "合成次数须为 1 至 64 的整数");
        List<Pattern> roots = catalog.entries.get(key);
        if (roots == null) throw new ActionProblem(404, "没有可执行的注册配方");
        live = catalog.liveRows();
        if (roots.stream().noneMatch(p -> p.available(live)))
            throw new ActionProblem(409, "注册配方已变化，请刷新");
        ItemStack out = craft(new ArrayList<>(roots), 0, count);
        if (budget <= 0 && (out == null || !stock.missing.isEmpty()))
            throw new ActionProblem(409, "计划过大，请减少合成次数");
        if (out == null) throw new ActionProblem(409, "原生配方不匹配");
        JsonObject j = new JsonObject();
        j.addProperty("runs", count);
        j.addProperty("perRun", out.stackSize);
        j.add("output", item(out, count * out.stackSize));
        Map<String, Integer> amounts = new LinkedHashMap<>();
        Map<String, ItemStack> samples = new LinkedHashMap<>();
        for (ItemStack s : stock.missing) {
            amounts.merge(key(s), 1, Integer::sum);
            samples.put(key(s), s);
        }
        JsonArray missing = new JsonArray();
        for (String k : amounts.keySet()) missing.add(item(samples.get(k), amounts.get(k)));
        j.add("missing", missing);
        JsonArray steps = new JsonArray();
        for (int i = 0; i < stock.steps.size();) {
            Step step = stock.steps.get(i++);
            int times = 1;
            while (i < stock.steps.size() && step.same(stock.steps.get(i))) {
                times++;
                i++;
            }
            steps.add(step.json(times));
        }
        j.add("steps", steps);
        j.addProperty("needsBench", stock.needsBench);
        String reason = !bench && stock.needsBench ? "请先在自己的地块放置工作台"
            : stock.missing.isEmpty() ? null : "背包材料不足";
        if (stock.missing.stream().anyMatch(s -> "minecraft:stone".equals(id(s)))) {
            reason += "；将圆石和燃料放入熔炉，烧成石头后取回背包";
        }
        if (amounts.containsKey("minecraft:string@0")) reason += "；在蜘蛛狩猎中获胜有机会得到线";
        if (amounts.containsKey("tconstruct:materials@2")) {
            reason += "；用砂浆和木制砖模做焦黑砖坯，再用熔炉烧制";
        }
        if (amounts.containsKey("iguanatweakstconstruct:claybucketwater@0")) {
            reason += "；把未烧制的陶桶放进熔炉烧好，再到采集页选空陶桶取水";
        }
        j.addProperty("ready", reason == null);
        if (reason != null) j.addProperty("reason", reason);
        j.addProperty("executed", execute);
        if (execute) commitPlan(j);
        return j;
    }

    private void commitPlan(JsonObject j) throws ActionProblem {
        if (!j.get("ready").getAsBoolean()) throw new ActionProblem(409,j.get("reason").getAsString());
        {
            Set<Object> required = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (Step step : stock.steps) if (step.pattern.recipe != null) required.add(step.pattern.recipe);
            for (Object recipe : net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()) {
                if (required.remove(recipe) && required.isEmpty()) break;
            }
            if (!required.isEmpty()) throw new ActionProblem(409,"注册配方已变化，请刷新");
            // A later matching row must never override what this grid produces at the actual table.
            List<Step> checked = new ArrayList<>();
            for (Step step:stock.steps) {
                if (step.pattern.recipe==null || checked.stream().anyMatch(step::same)) continue;
                if (checked.size()>=64) throw new ActionProblem(409,"不同工序过多，请拆分订单");
                ItemStack winner = net.minecraft.item.crafting.CraftingManager.getInstance()
                    .findMatchingRecipe(step.pattern.grid(step.inputs),world);
                if (!ItemStack.areItemStacksEqual(winner,step.output))
                    throw new ActionProblem(409,"工作台实际产物与预览不同，未扣料");
                checked.add(step);
            }
        }
        System.arraycopy(stock.slots, 0, txn.slots, 0, stock.slots.length);
        txn.commit();
        for (Step step : stock.steps) QuestEvents.crafted(step.output);
    }

    private static String string(JsonObject j, String field, int limit) throws ActionProblem {
        JsonElement e = j.get(field);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()
            || e.getAsString().length() > limit) throw new ActionProblem(400, "Invalid " + field);
        return e.getAsString();
    }

    private static int number(JsonObject j, String field, int min, int max) throws ActionProblem {
        JsonElement e = j.get(field);
        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()
            && e.getAsString().matches("[0-9]{1,6}")) {
            int v = e.getAsInt();
            if (v >= min && v <= max) return v;
        }
        throw new ActionProblem(400, "count".equals(field) ? "合成次数须为 1 至 64 的整数" : "Invalid " + field);
    }

    static JsonObject run(MinecraftServer server, JsonObject request, UUID uuid, String name) throws ActionProblem {
        long start = System.nanoTime();
        String type = string(request, "type", 24);
        WorldServer world = server.worldServers[0];
        boolean bench = PlotClaims.hasBench(world, uuid);
        Catalog book = RecipeBook.crafting();
        book.initialize();
        JsonObject result;
        if ("craft.menu".equals(type)) {
            result = Kitchen.menu(book,server,uuid,name);
        } else if ("craft.search".equals(type)) {
            String q = request.has("query") ? string(request, "query", 64).trim().toLowerCase(Locale.ROOT) : "";
            result = book.search(q, request.has("offset") ? number(request, "offset", 0, 999999) : 0);
            if (!book.reportedSearch) {
                book.reportedSearch = true;
                GtnhWebTerminal.LOG.info("First craft.search on server thread: {} ms ({} items)",
                    (System.nanoTime() - start) / 1_000_000L, result.getAsJsonArray("items").size());
            }
        } else if ("craft.plan".equals(type) || "craft.execute".equals(type)) {
            String key = string(request, "key", 160);
            int count = number(request, "count", 1, MAX_RUNS);
            BackpackTxn txn = BackpackTxn.open(server, uuid, name);
            CraftCenter center = new CraftCenter(book, world, bench, txn);
            boolean execute = "craft.execute".equals(type);
            {
                result = center.plan(key, count, false);
                String stamp = Kitchen.stamp(uuid, txn.slots, key, count, result);
                if (execute) {
                    if (!Kitchen.consume(string(request, "planStamp", 64), stamp))
                        throw new ActionProblem(409, "背包或配方已变化，请重新核对");
                    center.commitPlan(result);
                    result.addProperty("executed",true);
                } else if (result.get("ready").getAsBoolean()) result.addProperty("planStamp",Kitchen.offer(stamp));
            }
        } else throw new ActionProblem(400, "Unknown crafting action");
        result.addProperty("bench", bench);
        return result;
    }
}
