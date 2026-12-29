package dev.liooil.gtnhwebterminal;

import java.util.Random;

import com.google.gson.JsonObject;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** All debits and credits are detached until the ecology journal is prepared. */
final class RanchGoods implements Ranch.Goods {
    final BackpackTxn bag;
    private final JsonObject request;
    private final StringBuilder products = new StringBuilder();
    boolean changed;

    RanchGoods(BackpackTxn bag, JsonObject request) {
        this.bag = bag;
        this.request = request;
    }

    String products() { return products.toString(); }

    private int slot() throws Ranch.Failure {
        try {
            int i = ServerActions.requireInt(request, "slot");
            Ranch.require(i >= 0 && i < bag.slots.length
                && SlotStamp.of(bag.slots[i]).equals(ServerActions.requireString(request,"expectedFrom")), "物品已变化，请重选");
            return i;
        } catch (ActionProblem bad) {
            throw new Ranch.Failure("请选择背包中的真实物品");
        }
    }

    private void add(ItemStack stack) throws Ranch.Failure {
        try {
            bag.add(stack);
            String label;
            try { label = GtnhI18n.item(stack); }
            catch (RuntimeException | LinkageError unavailable) {
                label = Item.itemRegistry.getNameForObject(stack.getItem());
            }
            products.append(" +").append(label).append(" ×").append(stack.stackSize);
        } catch (ActionProblem full) {
            throw new Ranch.Failure("背包空间不足或物品不可用，本次操作未结算");
        }
    }

    @Override public void receive(String item, int count, int meta) throws Ranch.Failure {
        if (count <= 0) return;
        if (item.equals("mutton")) {
            // HarvestCraft 1.3.15 registers PamSheepDrops only when this setting is enabled.
            try {
                Class<?> registry = Class.forName("com.pam.harvestcraft.ItemRegistry", false, RanchGoods.class.getClassLoader());
                if (!registry.getField("sheepdropMutton").getBoolean(null)) return;
                Item raw = (Item) registry.getField("muttonrawItem").get(null);
                if (raw == null || Item.itemRegistry.getObject("harvestcraft:muttonrawItem") != raw) return;
                add(new ItemStack(raw, count, 0));
                changed = true;
            } catch (ReflectiveOperationException | LinkageError unsupported) {
                // No proven mod-specific drop.
            }
            return;
        }
        String key = item.contains(":") ? item : "minecraft:" + item;
        Item actual = (Item) Item.itemRegistry.getObject(key);
        Ranch.require(actual != null && key.equals(Item.itemRegistry.getNameForObject(actual)), "缺少注册产物");
        if (key.startsWith("Thaumcraft:") || key.startsWith("BiomesOPlenty:")) {
            // Each worked unit represents one ordinary zero-fortune harvest. No world or drop event.
            net.minecraft.block.Block block=net.minecraft.block.Block.getBlockFromItem(actual);
            Random sample=new Random(0);
            Ranch.require(block!=null && block!=Blocks.air && block.getItemDropped(meta,sample,0)==actual
                && block.damageDropped(meta)==meta && block.quantityDropped(meta,0,sample)==1,
                "当前整合包的野采掉落与预期不符，未扣工具");
        }
        add(new ItemStack(actual, count, meta));
        changed = true;
    }

    @Override public void spend(String kind, int count) throws Ranch.Failure {
        int i = slot();
        ItemStack stack = bag.slots[i];
        Ranch.require(stack != null && (stack.stackSize >= count || kind.equals("axe") || kind.equals("hoe") || kind.equals("shovel")), "同一槽位的材料不足");
        Item item = stack.getItem();
        ItemStack returned = null;
        switch (kind) {
            case "axe": case "shovel": case "hoe":
                Ranch.require(stack.stackSize==1 && stack.isItemStackDamageable() && stack.getItemDamage()>=0
                    && (kind.equals("hoe") ? item instanceof net.minecraft.item.ItemHoe :
                        item instanceof ItemTool && item.getToolClasses(stack).contains(kind))
                    && Item.itemRegistry.getNameForObject(item).startsWith("minecraft:"),"请携带匹配的原版工具");
                Ranch.require(stack.getMaxDamage()-stack.getItemDamage()>=count,"工具余量不足，试试逐份采集");
                if (stack.attemptDamageItem(count,new Random()) || stack.getItemDamage()>=stack.getMaxDamage())
                    bag.slots[i]=null;
                changed=true;
                return;
            case "logs":
                Ranch.require(item == Item.getItemFromBlock(Blocks.log) || item == Item.getItemFromBlock(Blocks.log2),
                    "需要同一格的四根原木");
                break;
            case "feed":
                Ranch.require(item == Items.reeds || item == Items.wheat || item == Items.carrot
                    || item == Items.wheat_seeds, "可用甘蔗、小麦、胡萝卜或小麦种子");
                break;
            case "bucket":
                Ranch.require(item == Items.bucket && !stack.hasTagCompound(), "挤奶需普通空铁桶");
                returned = new ItemStack(Items.milk_bucket);
                break;
            case "water":
                ItemStack one = stack.copy();
                one.stackSize = 1;
                FluidStack fluid = FluidContainerRegistry.getFluidForFilledItem(one);
                Ranch.require(fluid != null && fluid.getFluid() == FluidRegistry.WATER && fluid.amount == 1000,
                    "需已注册的一桶水（1000 mB）");
                returned = FluidContainerRegistry.drainFluidContainer(one);
                Ranch.require(returned != null && returned.stackSize == 1 && FluidContainerRegistry.isEmptyContainer(returned),
                    "暂不支持该容器回收");
                break;
            case "shears":
                Ranch.require(item == Items.shears && stack.getItemDamage() <= stack.getMaxDamage(), "请选用完好的原版剪刀");
                if (stack.attemptDamageItem(1, new Random())) bag.slots[i] = null;
                changed = true;
                return;
            default:
                Ranch.require(!stack.hasTagCompound() && kind.equals(Item.itemRegistry.getNameForObject(item)
                    + "@" + stack.getItemDamage()), "需要匹配的无标签种源或泥土");
        }
        stack.stackSize -= count;
        if (stack.stackSize == 0) bag.slots[i] = null;
        if (returned != null) add(returned);
        changed = true;
    }

    @Override public boolean reach() throws Ranch.Failure {
        return HuntGear.spear(bag.slots[slot()]);
    }

    @Override public float strike() throws Ranch.Failure {
        int i = slot();
        ItemStack held = bag.slots[i];
        if (held == null) return 1;
        String cls = held.getItem().getClass().getName();
        Ranch.require(held.getItem() instanceof ItemSword || held.getItem() instanceof ItemTool
            || cls.startsWith("tconstruct.") && held.hasTagCompound() && held.getTagCompound().hasKey("InfiTool",10)
            || held.getItem() instanceof gregtech.api.items.MetaGeneratedTool, "请选择空格、剑或可用工具");
        float damage = HuntGear.damage(held);
        Ranch.require(damage > 0, "工具已损坏");
        try {
            bag.slots[i] = HuntGear.swing(held);
            Ranch.require(bag.slots[i] != null && HuntGear.damage(bag.slots[i]) > 0,
                "本击会耗尽工具，请先修理或改用空手");
            changed = true;
            return damage;
        } catch (ActionProblem broken) { throw new Ranch.Failure(broken.getMessage()); }
    }
}
