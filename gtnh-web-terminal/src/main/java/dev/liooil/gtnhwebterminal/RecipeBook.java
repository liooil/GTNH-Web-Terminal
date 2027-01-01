package dev.liooil.gtnhwebterminal;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipe.GTRecipe_WithAlt;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

/** Read-only recipe view. The FML thread hands off one registered recipe before server startup. */
final class RecipeBook {
    private static final int PAGE_SIZE = 8;
    private static final int ANY = OreDictionary.WILDCARD_VALUE;
    private static final Field FORGE_WIDTH = forgeWidth();
    private static RecipeBook index;
    final CraftCenter.Catalog crafting = new CraftCenter.Catalog();

    static CraftCenter.Catalog crafting() {
        preload();
        return index.crafting;
    }

    private final Map<Long, List<Row>> sources = new HashMap<>();
    private final Map<Long, List<Row>> maceratorUses = new HashMap<>();
    private final Map<Long, List<Row>> otherUses = new HashMap<>();
    private final Map<Long, List<Choices>> oreUses = new HashMap<>();
    private int size;

    static void reset() {
        index = null;
    }

    // Called once on the logical server thread after translations load, before HTTP accepts actions.
    // Only prepare shared metadata. Availability, inventories and plan stamps remain request-local.
    static void warmUp() {
        long start = System.nanoTime();
        CraftCenter.Catalog catalog = crafting();
        long indexed = System.nanoTime();
        catalog.initialize();
        long initialized = System.nanoTime();
        catalog.prepareOrder();
        long ordered = System.nanoTime();
        catalog.prepareLabels();
        long ready = System.nanoTime();
        GtnhWebTerminal.LOG.info("Craft catalog warm-up: {} recipes, {} keys in {} ms (index {}, stations {}, sort {}, labels {} ms)",
            index.size, catalog.entries.size(), (ready - start) / 1_000_000L, (indexed - start) / 1_000_000L,
            (initialized - indexed) / 1_000_000L, (ordered - initialized) / 1_000_000L, (ready - ordered) / 1_000_000L);
    }

    static void preload() {
        if (index != null) return;
        long start = System.nanoTime();
        RecipeBook book = new RecipeBook();
        book.indexMachines();
        book.indexCrafting();
        index = book;
        GtnhWebTerminal.LOG.info("Indexed {} recipes in {} ms", book.size, (System.nanoTime() - start) / 1000000L);
    }

    static JsonObject lookup(ItemStack stack, boolean uses, int offset) {
        preload();
        return index.query(stack, uses, offset);
    }

    JsonObject query(ItemStack stack, boolean uses, int offset) {
        ItemStack query = stack.copy();
        // A worn non-variant tool has the same source as its pristine counterpart.
        // Never erase subtype metadata (GT tools), or wear when resolving actual uses.
        if (!uses && !query.getHasSubtypes() && query.isItemStackDamageable() && query.isItemDamaged()) {
            query.setItemDamage(0);
        }
        long exact = gtKey(query);
        long wildcard = key(query, ANY);
        List<List<Row>> batches = new ArrayList<>();
        if (uses) {
            batches.add(maceratorUses.get(exact));
            batches.add(maceratorUses.get(wildcard));
            // GT also accepts unified equivalents. Do not widen crafting, smelting or output matches.
            ItemStack unified = GTOreDictUnificator.get_nocopy(false, query);
            if (valid(unified)) {
                batches.add(maceratorUses.get(gtKey(unified)));
                batches.add(maceratorUses.get(key(unified, ANY)));
            }
            batches.add(otherUses.get(exact));
            batches.add(otherUses.get(wildcard));
            for (Choices group : oreUses.getOrDefault(exact, Collections.emptyList())) batches.add(group.rows);
            for (Choices group : oreUses.getOrDefault(wildcard, Collections.emptyList())) batches.add(group.rows);
        } else {
            batches.add(sources.get(exact));
        }

        JsonArray page = new JsonArray();
        int skip = Math.max(0, offset);
        boolean more = false;
        Set<Row> seen = new HashSet<>();
        outer: for (List<Row> batch : batches) {
            if (batch == null) continue;
            for (Row row : batch) {
                // One recipe can match several cells or both guaranteed and bonus output stacks.
                if (!seen.add(row) || !row.matches(query, uses)) continue;
                if (skip > 0) {
                    skip--;
                    continue;
                }
                if (page.size() == PAGE_SIZE) {
                    more = true;
                    break outer;
                }
                page.add(row.json(uses ? query : null));
            }
        }
        JsonObject result = new JsonObject();
        result.add("recipes", page);
        result.addProperty("more", more);
        result.addProperty("nextOffset", Math.max(0, offset) + page.size());
        return result;
    }

    private void indexMachines() {
        // Prefer the main category over the many autogenerated recycling recipes for the same dust.
        List<GTRecipe> recycling = new ArrayList<>();
        for (GTRecipe gt : RecipeMaps.maceratorRecipes.getAllRecipes()) {
            if (gt.getRecipeCategory() == RecipeMaps.maceratorRecipes.getDefaultRecipeCategory()) addMachine(gt);
            else recycling.add(gt);
        }
        for (GTRecipe gt : recycling) addMachine(gt);

        for (Map.Entry<ItemStack, ItemStack> pair : FurnaceRecipes.smelting().getSmeltingList().entrySet()) {
            if (!valid(pair.getKey()) || !valid(pair.getValue())) continue;
            add(new Row(new Object[] { pair.getKey() }, new ItemStack[] { pair.getValue() }, -1, null));
        }
    }

    // Forge exposes getInput(), but the grid dimensions are private in 1.7.10.
    private static Field forgeWidth() {
        try {
            Field field = ShapedOreRecipe.class.getDeclaredField("width");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            GtnhWebTerminal.LOG.warn("Cannot read Forge shaped recipe width", e);
            return null;
        }
    }

    void indexCrafting() {
        List<IRecipe> registered = CraftingManager.getInstance().getRecipeList();
        Map<List<?>, Choices> groups = new IdentityHashMap<>();
        for (IRecipe recipe : registered) {
            try {
                addCraft(recipe, groups);
            } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
                // A broken mod recipe must not take down the rest of the index.
            }
        }
    }

    private void addMachine(GTRecipe gt) {
        // This map has one item input and up to four outputs. Never omit a required fluid.
        if (!gt.mEnabled || gt.mHidden || gt.mFakeRecipe || gt.mInputs.length != 1 || !valid(gt.mInputs[0])
            || gt.mFluidInputs.length != 0 || gt.mFluidOutputs.length != 0) return;
        ItemStack input = gt.mInputs[0];
        Object slot = input;
        if (gt instanceof GTRecipe_WithAlt) {
            GTRecipe_WithAlt alt = (GTRecipe_WithAlt) gt;
            // The representative alone is insufficient: e.g. logWood includes both wildcard vanilla logs.
            if (alt.mOreDictIds != null && alt.mOreDictIds.length > 0 && alt.mOreDictIds[0] >= 0) {
                Choices ores = new Choices();
                String name = OreDictionary.getOreName(alt.mOreDictIds[0]);
                for (ItemStack stack : OreDictionary.getOres(name, false)) ores.include(stack);
                if (alt.mOreDictAlt != null && alt.mOreDictAlt.length > 0 && alt.mOreDictAlt[0] != null) {
                    for (ItemStack stack : alt.mOreDictAlt[0]) ores.include(stack);
                }
                if (ores.keys.isEmpty()) return;
                slot = ores;
            }
        }
        add(new Row(new Object[] { slot }, gt.mOutputs, -1, gt));
    }

    private void addCraft(IRecipe recipe, Map<List<?>, Choices> groups) throws IllegalAccessException {
        Object[] inputs;
        int width = 0;
        if (recipe instanceof ShapedRecipes) {
            ShapedRecipes shaped = (ShapedRecipes) recipe;
            width = shaped.recipeWidth;
            inputs = shaped.recipeItems;
            if (width <= 0 || inputs.length != width * shaped.recipeHeight) return;
        } else if (recipe instanceof ShapelessRecipes) {
            inputs = ((ShapelessRecipes) recipe).recipeItems.toArray();
        } else if (recipe instanceof ShapedOreRecipe && FORGE_WIDTH != null) {
            width = FORGE_WIDTH.getInt(recipe);
            if (width <= 0) return;
            inputs = ((ShapedOreRecipe) recipe).getInput().clone();
        } else if (recipe instanceof ShapelessOreRecipe) {
            inputs = ((ShapelessOreRecipe) recipe).getInput().toArray();
        } else return;

        if (inputs.length == 0 || inputs.length > 9 || width > 3
            || (width > 0 && (inputs.length % width != 0 || inputs.length / width > 3))) return;
        ItemStack output = recipe.getRecipeOutput();
        if (!valid(output)) return;
        boolean filled = false;
        for (int i = 0; i < inputs.length; i++) {
            Object cell = inputs[i];
            if (cell == null && width > 0) continue;
            if (cell instanceof List<?>) {
                Choices choices = groups.computeIfAbsent((List<?>) cell, Choices::new);
                if (choices.keys.isEmpty()) return;
                inputs[i] = choices;
            } else if (!(cell instanceof ItemStack) || !valid((ItemStack) cell)) return;
            filled = true;
        }
        if (filled) {
            add(new Row(inputs, new ItemStack[] { output }, width, null));
            if (output.stackSize > 0 && output.stackSize <= 64) crafting.register(recipe, output, inputs, width);
        }
    }

    private static boolean valid(ItemStack stack) {
        return stack != null && stack.getItem() != null && Item.getIdFromItem(stack.getItem()) > 0;
    }

    private static long key(ItemStack stack, int meta) {
        return ((long) Item.getIdFromItem(stack.getItem()) << 32) | (meta & 0xffffffffL);
    }

    // Same raw damage accessor as GTUtility.areStacksEqual. Avoid mod damage hooks on shared stacks.
    private static long gtKey(ItemStack stack) {
        return key(stack, Items.feather.getDamage(stack));
    }

    private static <T> void append(Map<Long, List<T>> map, long key, T entry) {
        List<T> rows = map.computeIfAbsent(key, k -> new ArrayList<>(1));
        if (rows.isEmpty() || rows.get(rows.size() - 1) != entry) rows.add(entry);
    }

    private void add(Row row) {
        boolean hasOutput = false;
        for (int i = 0; i < row.outputs.length; i++) {
            if (!row.hasOutput(i)) continue;
            append(sources, gtKey(row.outputs[i]), row);
            hasOutput = true;
        }
        if (!hasOutput) return;
        for (Object cell : row.inputs) {
            if (cell == null) continue;
            if (cell instanceof Choices) {
                Choices group = (Choices) cell;
                if (row.gt != null) {
                    for (long key : group.keys) append(maceratorUses, key, row);
                } else {
                    // Factor shared ore lists: avoid expanding every tool into every recipe using that tool.
                    if (group.rows.isEmpty()) for (long key : group.keys) append(oreUses, key, group);
                    if (group.rows.isEmpty() || group.rows.get(group.rows.size() - 1) != row) group.rows.add(row);
                }
            } else {
                append(row.gt != null ? maceratorUses : otherUses, gtKey((ItemStack) cell), row);
            }
        }
        size++;
    }

    static final class Choices {
        final Set<Long> keys = new HashSet<>();
        final Set<Item> items = new java.util.LinkedHashSet<>();
        final List<Row> rows = new ArrayList<>();
        ItemStack example;

        Choices() {}

        Choices(List<?> ores) {
            for (Object ore : ores) if (ore instanceof ItemStack) include((ItemStack) ore);
        }

        void include(ItemStack stack) {
            if (!valid(stack)) return;
            if (example == null) example = stack;
            items.add(stack.getItem());
            keys.add(gtKey(stack));
        }

        boolean accepts(ItemStack query) {
            return keys.contains(gtKey(query)) || keys.contains(key(query, ANY));
        }
    }

    private static final class Row {
        final Object[] inputs; // ItemStack, shared Choices or an empty shaped cell
        final ItemStack[] outputs;
        final int width; // positive: grid, zero: shapeless, -1: not crafting
        final GTRecipe gt;

        Row(Object[] inputs, ItemStack[] outputs, int width, GTRecipe gt) {
            this.inputs = inputs;
            this.outputs = outputs;
            this.width = width;
            this.gt = gt;
        }

        boolean hasOutput(int i) {
            return valid(outputs[i]) && outputs[i].stackSize > 0 && (gt == null || gt.getOutputChance(i) > 0);
        }

        boolean matches(ItemStack query, boolean uses) {
            if (uses) {
                if (gt == null) return true; // exact or wildcard bucket, including ore list membership
                if (inputs[0] instanceof Choices) return ((Choices) inputs[0]).accepts(query);
                ItemStack required = gt.mInputs[0];
                if (gt.isNBTSensitive) {
                    return (gtKey(required) == gtKey(query) || gtKey(required) == key(query, ANY))
                        && ItemStack.areItemStackTagsEqual(required, query);
                }
                return GTOreDictUnificator.isInputStackEqual(query, required);
            }
            for (int i = 0; i < outputs.length; i++) {
                ItemStack out = outputs[i];
                if (hasOutput(i) && gtKey(out) == gtKey(query)
                    && (!out.hasTagCompound() || ItemStack.areItemStackTagsEqual(out, query))) return true;
            }
            return false;
        }

        JsonObject json(ItemStack used) {
            JsonObject recipe = new JsonObject();
            recipe.addProperty("kind", gt != null ? "macerator" : width >= 0 ? "crafting" : "smelting");
            if (gt != null) {
                recipe.addProperty("eut", gt.mEUt);
                recipe.addProperty("ticks", gt.mDuration);
            } else if (width >= 0) {
                recipe.addProperty("shaped", width > 0);
                if (width > 0) {
                    recipe.addProperty("width", width);
                    recipe.addProperty("height", inputs.length / width);
                }
            }
            JsonArray in = new JsonArray();
            for (Object cell : inputs) {
                if (cell == null) {
                    in.add(JsonNull.INSTANCE);
                    continue;
                }
                Choices group = cell instanceof Choices ? (Choices) cell : null;
                ItemStack stack = group == null ? (ItemStack) cell : group.example;
                if (used != null && (gt != null || (group != null ? group.accepts(used)
                    : gtKey(stack) == gtKey(used) || gtKey(stack) == key(used, ANY)))) stack = used;
                // Vanilla consumes one per cell, not the example ore stack size or the queried slot count.
                JsonObject ingredient = item(stack, gt == null ? 1 : gt.mInputs[0].stackSize);
                if (group != null && group.keys.size() > 1) ingredient.addProperty("alternatives", group.keys.size());
                in.add(ingredient);
            }
            JsonArray out = new JsonArray();
            for (int i = 0; i < outputs.length; i++) {
                if (!hasOutput(i)) continue;
                JsonObject output = item(outputs[i], outputs[i].stackSize);
                if (gt != null) output.addProperty("chance", gt.getOutputChance(i));
                out.add(output);
            }
            recipe.add("inputs", in);
            recipe.add("outputs", out);
            return recipe;
        }
    }

    static JsonObject item(ItemStack stack, int count) {
        JsonObject json = new JsonObject();
        String name = Item.itemRegistry.getNameForObject(stack.getItem());
        int meta = Items.feather.getDamage(stack);
        json.addProperty("item", name);
        json.addProperty("meta", meta);
        json.addProperty("count", count);
        json.addProperty("label", name);
        try {
            ItemStack copy = stack.copy();
            copy.stackSize = count;
            // Keep wildcard metadata in JSON; use a concrete sample only for display hooks.
            if (meta == ANY) copy.setItemDamage(0);
            String label = GtnhI18n.item(copy);
            if (label != null && !label.isEmpty()) json.addProperty("label", label);
            String icon = GtnhArtwork.iconUrlForStack(copy);
            if (icon != null) json.addProperty("icon", icon);
            ItemFacts.add(json, copy);
        } catch (RuntimeException | LinkageError ignored) {
            // Retain the registry name if a third-party display hook is unavailable server-side.
        }
        return json;
    }
}
