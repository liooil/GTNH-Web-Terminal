package dev.liooil.gtnhwebterminal;

import java.util.Random;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import gregtech.api.items.MetaGeneratedTool;
import gregtech.api.interfaces.IToolStats;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.ai.attributes.ServersideAttributeMap;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemSoup;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.init.Items;
import net.minecraft.nbt.NBTTagCompound;

/** Called only with detached stacks. Never fire world/entity hooks in a web encounter. */
final class HuntGear {
    private static final Random WEAR = new Random();

    static int armor(ItemStack[] worn) {
        int points = 0;
        for (ItemStack piece : worn) {
            if (piece != null && piece.getItem() instanceof ItemArmor) {
                points += ((ItemArmor) piece.getItem()).damageReduceAmount;
            }
        }
        return Math.max(0, points);
    }

    static int armorIndex(InventoryPlayer inventory, ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof ItemArmor) || stack.stackSize != 1) return -1;
        int type = ((ItemArmor) stack.getItem()).armorType;
        int index = 3 - type; // ContainerPlayer slots are helmet first, InventoryPlayer is boots first.
        if (index < 0 || index >= 4 || index >= inventory.armorInventory.length) return -1;
        return inventory.isItemValidForSlot(inventory.mainInventory.length + index, stack.copy())
            && stack.getItem().isValidArmor(stack.copy(), type, inventory.player) ? index : -1;
    }

    static void equip(InventoryPlayer inventory, ItemStack[] bag, ItemStack[] worn, int slot, int index)
        throws ActionProblem {
        ItemStack piece = bag[slot], previous = worn[index];
        if (armorIndex(inventory, piece) != index) throw new ActionProblem(409, "盔甲不适合这个装备槽");
        if (previous != null && (previous.stackSize != 1 || !inventory.isItemValidForSlot(slot, previous.copy())))
            throw new ActionProblem(409, "背包无法放入原装备");
        bag[slot] = previous;
        worn[index] = piece;
    }

    // Use the 1.7.10 attribute implementation for all three operation types and its clamping.
    static boolean spear(ItemStack stack) {
        return stack!=null && "battlegear2:spear.wood".equals(net.minecraft.item.Item.itemRegistry.getNameForObject(stack.getItem()));
    }

    static int shield(ItemStack stack) {
        if (stack==null || !stack.isItemStackDamageable() || stack.stackSize!=1
            || stack.getItemDamage()<0 || stack.getItemDamage()>=stack.getMaxDamage()) return 0;
        String id=net.minecraft.item.Item.itemRegistry.getNameForObject(stack.getItem());
        return "battlegear2:shield.wood".equals(id)?1:"battlegear2:shield.hide".equals(id)?2:0;
    }

    static float block(ItemStack[] slots,int index,String stamp,float raw) throws ActionProblem {
        if (index<0 || index>=slots.length || shield(slots[index])==0 || !SlotStamp.of(slots[index]).equals(stamp))
            throw new ActionProblem(409,"盾牌已变化，请重新选择");
        ItemStack s=slots[index];
        int defense=shield(s);
        if(raw>0 && (s.attemptDamageItem(1,WEAR) || s.getItemDamage()>=s.getMaxDamage())) slots[index]=null;
        return Math.max(0,raw-defense);
    }

    static boolean repairable(ItemStack s) {
        return s!=null && s.stackSize==1 && !s.hasTagCompound() && s.isItemDamaged()
            && !s.getHasSubtypes() && s.getItem().isRepairable() && !s.getItem().hasContainerItem(s)
            && (s.getItem() instanceof ItemSword || s.getItem() instanceof ItemTool
                || s.getItem() instanceof ItemArmor || bow(s) || shield(s)>0);
    }

    // 1.7.10 has a native two-stack repair branch before the registered recipe loop.
    static void repair(ItemStack[] slots,int first,int second,net.minecraft.world.WorldServer world) throws ActionProblem {
        Battle.check(first!=second && first>=0 && first<slots.length && second>=0 && second<slots.length,"请选择两格装备");
        ItemStack a=slots[first], b=slots[second];
        Battle.check(repairable(a) && repairable(b) && a.getItem()==b.getItem(),"需两件同类、无标签且可合修的受损装备");
        ItemStack[] inputs={a,b};
        net.minecraft.inventory.InventoryCrafting grid=new CraftCenter.Pattern(null,a,inputs,2).grid(inputs);
        ItemStack result=net.minecraft.item.crafting.CraftingManager.getInstance().findMatchingRecipe(grid,world);
        Battle.check(result!=null && result.getItem()==a.getItem() && result.stackSize==1 && !result.hasTagCompound()
            && result.getItemDamage()>=0 && result.getItemDamage()<Math.min(a.getItemDamage(),b.getItemDamage()),
            "当前工作格无法修理这两件装备");
        slots[first]=result.copy();
        slots[second]=null;
    }

    static boolean bow(ItemStack stack) {
        return stack != null && stack.getItem() == Items.bow && !stack.hasTagCompound();
    }

    static int reach(ItemStack stack) {
        if (bow(stack)) return 4;
        return spear(stack) ? 2 : 1;
    }

    static boolean weapon(ItemStack stack) {
        return stack != null && stack.stackSize == 1 && (bow(stack) || stack.getItem() instanceof ItemSword
            || stack.getItem() instanceof ItemTool || tinker(stack) || stack.getItem() instanceof MetaGeneratedTool);
    }

    static float damage(ItemStack stack) {
        if (bow(stack)) return 6;
        if (shield(stack)>0) return 0;
        if (stack == null) return 1;
        IAttributeInstance attack = new ServersideAttributeMap().registerAttribute(SharedMonsterAttributes.attackDamage);
        attack.setBaseValue(1);
        for (AttributeModifier m : stack.getAttributeModifiers().get(
            SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName())) attack.applyModifier(m);
        double value = attack.getAttributeValue();
        if (stack.getItem() instanceof MetaGeneratedTool) {
            // GT5U implements optional Forestry/Railcraft/EnderIO interfaces absent from compileOnly.
            Class<?> type = MetaGeneratedTool.class;
            try {
                Object tool = stack.getItem();
                if (!(boolean) type.getMethod("isItemStackUsable", ItemStack.class).invoke(tool, stack)) return 0;
                value += (float) type.getMethod("getToolCombatDamage", ItemStack.class).invoke(tool, stack);
            } catch (ReflectiveOperationException e) {
                return 0;
            }
        } else if (tinker(stack)) {
            NBTTagCompound stats = stack.getTagCompound().getCompoundTag("InfiTool");
            // ToolCore replaces the normal strike. InfiTool.Attack already includes the tool base.
            if (stats.getBoolean("Broken") || stats.getInteger("Damage") >= stats.getInteger("TotalDurability")) return 0;
            value = Math.max(1, stats.getInteger("Attack"));
        }
        return Float.isFinite((float) value) && value > 0 ? (float) value : 0;
    }

    private static boolean tinker(ItemStack stack) {
        return stack.hasTagCompound() && stack.getTagCompound().hasKey("InfiTool", 10)
            && stack.getItem().getClass().getName().startsWith("tconstruct.");
    }

    static ItemStack swing(ItemStack stack) throws ActionProblem {
        if (stack == null) return null;
        if (stack.getItem() instanceof MetaGeneratedTool) {
            Class<?> type = MetaGeneratedTool.class;
            try {
                Object gt = stack.getItem();
                IToolStats stats = (IToolStats) type.getMethod("getToolStats", ItemStack.class).invoke(gt, stack);
                if (stats == null || !(boolean) type.getMethod("doDamage", ItemStack.class, long.class)
                    .invoke(gt, stack, (long) stats.getToolDamagePerEntityAttack()))
                    throw new ActionProblem(409, "工具已损坏或电量不足");
            } catch (ReflectiveOperationException e) {
                throw new ActionProblem(409, "无法扣除 GT 工具耐久");
            }
            return stack.stackSize > 0 ? stack : null;
        }
        if (tinker(stack)) {
            stack.attemptDamageItem(1, WEAR); // Forge setDamage invokes ToolCore. Broken tools remain repairable.
            return stack;
        }
        int wear = bow(stack) || stack.getItem() instanceof ItemSword ? 1 : stack.getItem() instanceof ItemTool ? 2 : 0;
        return wear > 0 && stack.attemptDamageItem(wear, WEAR) ? null : stack;
    }

    static void wearArmor(ItemStack[] worn, float raw) {
        for (int i = 0; i < worn.length; i++) {
            ItemStack s = worn[i];
            if (s == null || !(s.getItem() instanceof ItemArmor)) continue;
            int points = ((ItemArmor) s.getItem()).damageReduceAmount;
            if (points > 0 && s.attemptDamageItem(Math.max(1, (int) (raw * points / 25)), WEAR)) worn[i] = null;
        }
    }

    // MetaGeneratedItem02 declares these two plain foods with a stick remainder.
    static boolean skewer(ItemStack stack) {
        return (stack.getItemDamage()==32200 || stack.getItemDamage()==32201)
            && "gregtech:gt.metaitem.02".equals(net.minecraft.item.Item.itemRegistry.getNameForObject(stack.getItem()))
            && stack.getItemUseAction()==EnumAction.eat;
    }

    static boolean edible(ItemStack stack) {
        return stack != null && (stack.getItem() instanceof ItemFood || skewer(stack)) && (stack.getItemUseAction() == EnumAction.eat
            || stack.getItemUseAction() == EnumAction.drink);
    }

    static boolean canEat(HuntVitals vitals, ItemStack stack) {
        if (skewer(stack)) return !vitals.invulnerable && vitals.health>0 && vitals.food.needFood();
        String name = stack.getItem().getClass().getName();
        return vitals.canEat((ItemFood)stack.getItem()) && (!name.startsWith("mods.natura.items.Berry")
            || vitals.food.getSaturationLevel() < 18);
    }

    static void eat(BackpackTxn bag, int slot, HuntVitals vitals, PlayerInventoryAccess.Handle handle) throws ActionProblem {
        ItemStack stack = bag.slots[slot];
        if (!edible(stack)) throw new ActionProblem(409, "请选择背包中的食物");
        net.minecraft.item.Item food = stack.getItem();
        if (!canEat(vitals,stack)) throw new ActionProblem(409, "当前不能进食或饱食度已满");
        ItemStack unit = stack.splitStack(1);
        if (stack.stackSize == 0) bag.slots[slot] = null;
        Meals.prepare(handle, vitals, unit);
        ItemStack container = skewer(unit) ? new ItemStack(Items.stick)
            : food instanceof ItemSoup || food.getClass().getName().equals("mods.natura.items.BerryMedley") ? new ItemStack(Items.bowl)
            : food.hasContainerItem(unit) ? food.getContainerItem(unit) : null;
        if (container != null) bag.add(container);
    }
}
