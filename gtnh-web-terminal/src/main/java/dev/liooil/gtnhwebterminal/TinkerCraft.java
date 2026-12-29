package dev.liooil.gtnhwebterminal;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;

/** TConstruct is optional on the compile classpath. Never construct tool NBT or emulate material stats. */
final class TinkerCraft {
    private final Class<?> tools = Class.forName("tconstruct.tools.TinkerTools");
    private final Class<?> stencils = Class.forName("tconstruct.library.crafting.StencilBuilder");
    private final Class<?> parts = Class.forName("tconstruct.library.crafting.PatternBuilder");
    private final Class<?> builder = Class.forName("tconstruct.library.crafting.ToolBuilder");
    private final Method part = parts.getMethod("getToolPart", ItemStack.class, ItemStack.class, ItemStack.class);
    private final Method build = builder.getMethod("buildTool", ItemStack.class, ItemStack.class, ItemStack.class,
        String.class);
    private final Block bench = (Block) tools.getField("toolStationWood").get(null);

    private TinkerCraft() throws ReflectiveOperationException {}

    static void register(CraftCenter.Catalog catalog) {
        try {
            new TinkerCraft().index(catalog);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GtnhWebTerminal.LOG.warn("Tinkers tool recipes unavailable", e);
        }
    }

    private Item item(String field) throws ReflectiveOperationException {
        return (Item) tools.getField(field).get(null);
    }

    private ItemStack[] part(ItemStack material, ItemStack pattern) throws ReflectiveOperationException {
        return (ItemStack[]) part.invoke(parts.getField("instance").get(null), material.copy(), pattern.copy(), null);
    }

    private ItemStack assemble(ItemStack[] in) throws ReflectiveOperationException {
        return (ItemStack) build.invoke(builder.getField("instance").get(null), in[1].copy(), in[2].copy(),
            in.length > 3 ? in[3].copy() : null, "");
    }

    private void index(CraftCenter.Catalog catalog) throws ReflectiveOperationException {
        ItemStack blank = new ItemStack(item("blankPattern"));
        if (!Boolean.TRUE.equals(stencils.getMethod("isBlank", ItemStack.class).invoke(null, blank))) return;
        Item rod = item("toolRod"), binding = item("binding"), pick = item("pickaxeHead");
        Item axe = item("hatchetHead"), shovel = item("shovelHead");
        Map<Item, ItemStack> samples = new HashMap<>();
        for (Object o : (Collection<?>) stencils.getMethod("getStencils").invoke(null)) {
            if (!(o instanceof ItemStack)) continue;
            ItemStack template = ((ItemStack) o).copy();
            if (template.getItem() != item("woodPattern")) continue;
            int id = (Integer) stencils.getMethod("getId", ItemStack.class).invoke(null, template);
            for (ItemStack material : new ItemStack[] { new ItemStack(Blocks.planks), new ItemStack(Items.flint) }) {
                ItemStack[] made = part(material, template);
                if (made == null || made.length == 0 || made[0] == null) continue;
                Item output = made[0].getItem();
                if (material.getItem() == Items.flint ? output != pick && output != axe && output != shovel
                    : output != rod && output != binding) continue;
                samples.put(output, made[0].copy());
                catalog.add(new CraftCenter.Pattern(null, template, new Object[] { new ItemStack(bench, 1, 10), blank }, 0) {
                    @Override String station() { return "模具加工台"; }
                    @Override void estimateReturns(ItemStack[] in, List<ItemStack> returns) { returns.add(in[0]); }
                    @Override ItemStack apply(ItemStack[] in, WorldServer world, List<ItemStack> returns)
                        throws ReflectiveOperationException {
                        if (!Boolean.TRUE.equals(stencils.getMethod("isBlank", ItemStack.class).invoke(null, in[1]))) {
                            return null;
                        }
                        returns.add(in[0]);
                        return ((ItemStack) stencils.getMethod("getStencil", int.class).invoke(null, id)).copy();
                    }
                });
                catalog.add(new CraftCenter.Pattern(null, made[0].copy(),
                    new Object[] { new ItemStack(bench, 1, 1), template, material }, 0) {
                    @Override String station() { return "部件加工台"; }
                    @Override void estimateReturns(ItemStack[] in, List<ItemStack> returns) {
                        returns.add(in[0]);
                        returns.add(in[1]);
                    }
                    @Override ItemStack apply(ItemStack[] in, WorldServer world, List<ItemStack> returns)
                        throws ReflectiveOperationException {
                        ItemStack[] actual = part(in[2], in[1]);
                        if (actual == null || actual.length == 0) return null;
                        returns.add(in[0]);
                        returns.add(in[1]);
                        if (actual.length > 1 && actual[1] != null) returns.add(actual[1]);
                        return actual[0];
                    }
                });
            }
        }
        for (Item head : new Item[] { pick, axe, shovel }) {
            if (!samples.containsKey(head) || !samples.containsKey(rod)
                || head == pick && !samples.containsKey(binding)) continue;
            ItemStack station = new ItemStack(bench, 1, 0);
            ItemStack[] inputs = head == pick
                ? new ItemStack[] { station, samples.get(head), samples.get(rod), samples.get(binding) }
                : new ItemStack[] { station, samples.get(head), samples.get(rod) };
            ItemStack output = assemble(inputs);
            if (output == null || !output.hasTagCompound()) continue;
            catalog.add(new CraftCenter.Pattern(null, output.copy(), inputs, 0) {
                @Override String station() { return "工具装配台"; }
                @Override void estimateReturns(ItemStack[] in, List<ItemStack> returns) { returns.add(in[0]); }
                @Override ItemStack apply(ItemStack[] in, WorldServer world, List<ItemStack> returns)
                    throws ReflectiveOperationException {
                    returns.add(in[0]);
                    return assemble(in);
                }
            });
        }
    }
}
