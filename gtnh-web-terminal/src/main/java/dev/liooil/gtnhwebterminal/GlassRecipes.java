package dev.liooil.gtnhwebterminal;

import java.lang.reflect.Method;
import java.util.List;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

/** Runtime-only GTNH integrations. Registry templates are for queries, never for dispensing cast blocks. */
final class GlassRecipes {
    private final Class<?> smeltery = Class.forName("tconstruct.library.crafting.Smeltery");
    private final Method melt = smeltery.getMethod("getSmelteryResult", ItemStack.class);
    final FluidStack molten;
    final int meltingPoint, blockAmount;

    GlassRecipes() throws ReflectiveOperationException, ActionProblem {
        ItemStack sample = null;
        for (ItemStack ore : OreDictionary.getOres("dustGlass", false)) {
            if (dust(ore)) {
                sample = one(ore);
                break;
            }
        }
        if (sample == null) throw new ActionProblem(409, "矿辞中没有 GT 玻璃粉");
        molten = (FluidStack) melt.invoke(null, sample);
        if (molten == null || molten.amount <= 0 || !"glass.molten".equals(molten.getFluid().getName()))
            throw new ActionProblem(409, "当前匠魂未注册玻璃粉熔化配方");
        meltingPoint = (Integer) smeltery.getMethod("getLiquifyTemperature", ItemStack.class).invoke(null, sample);
        Object casting = Class.forName("tconstruct.library.TConstructRegistry").getMethod("getBasinCasting").invoke(null);
        Object recipe = casting.getClass().getMethod("getCastingRecipe", FluidStack.class, ItemStack.class)
            .invoke(casting, molten.copy(), null);
        if (recipe == null || !clear((ItemStack) recipe.getClass().getMethod("getResult").invoke(recipe)))
            throw new ActionProblem(409, "当前浇铸盆没有无模具透明玻璃配方");
        FluidStack metal = (FluidStack) recipe.getClass().getField("castingMetal").get(recipe);
        if (metal == null || !molten.isFluidEqual(metal) || metal.amount <= 0)
            throw new ActionProblem(409, "玻璃浇铸配方无效");
        blockAmount = metal.amount;
    }

    static ItemStack one(ItemStack stack) {
        ItemStack unit = stack.copy();
        unit.stackSize = 1;
        return unit;
    }

    static boolean dust(ItemStack s) {
        return s != null && Items.feather.getDamage(s) == 2890
            && "gregtech:gt.metaitem.01".equals(Item.itemRegistry.getNameForObject(s.getItem()));
    }

    static boolean clear(ItemStack s) {
        return s != null && Items.feather.getDamage(s) == 0
            && "TConstruct:GlassBlock".equals(Item.itemRegistry.getNameForObject(s.getItem()));
    }

    static boolean vanilla(ItemStack s) {
        return s != null && s.getItem() == Item.getItemFromBlock(Blocks.glass) && Items.feather.getDamage(s) == 0;
    }

    boolean melts(ItemStack input) throws ReflectiveOperationException {
        FluidStack result = (FluidStack) melt.invoke(null, one(input));
        return result != null && molten.isFluidEqual(result) && molten.amount == result.amount;
    }

    boolean fuel(Fluid fluid) throws ReflectiveOperationException {
        return (Boolean) smeltery.getMethod("isSmelteryFuel", Fluid.class).invoke(null, fluid)
            && (Integer) smeltery.getMethod("getFuelPower", Fluid.class).invoke(null, fluid) >= meltingPoint
            && (Integer) smeltery.getMethod("getFuelDuration", Fluid.class).invoke(null, fluid) > 0;
    }

    // Mirror InventoryChiselSelection and SlotChiselSelection: test the input variation,
    // choose only an actual registry result, and apply onChisel wear once per block.
    static ItemStack chisel(World world, ItemStack tool, ItemStack input, boolean apply)
        throws ReflectiveOperationException {
        Class<?> type = tool.getItem().getClass();
        if (!"team.chisel.item.chisel.ItemChisel".equals(type.getName()) || tool.stackSize != 1) return null;
        Object item = tool.getItem();
        Class<?> variation = Class.forName("com.cricketcraft.chisel.api.carving.ICarvingVariation");
        Object source = Class.forName("team.chisel.utils.General").getMethod("getVariation", ItemStack.class)
            .invoke(null, input);
        if (source == null || !(Boolean) type.getMethod("canChisel", World.class, ItemStack.class, variation)
            .invoke(item, world, tool, source)) return null;
        Object registry = type.getField("carving").get(null);
        List<?> options = (List<?>) registry.getClass().getMethod("getItemsForChiseling", ItemStack.class)
            .invoke(registry, input);
        for (Object option : options) {
            if (!(option instanceof ItemStack) || !vanilla((ItemStack) option)) continue;
            if (apply && (Boolean) type.getMethod("onChisel", World.class, ItemStack.class, variation)
                .invoke(item, world, tool, source) && tool.attemptDamageItem(1, world.rand)) tool.stackSize--;
            return one((ItemStack) option);
        }
        return null;
    }
}
