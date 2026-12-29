package dev.liooil.gtnhwebterminal;

import java.util.Set;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import squeek.applecore.api.AppleCoreAPI;
import squeek.applecore.api.food.FoodValues;
import squeek.spiceoflife.ModConfig;
import squeek.spiceoflife.foodtracker.FoodEaten;
import squeek.spiceoflife.foodtracker.FoodHistory;
import squeek.spiceoflife.foodtracker.FoodModifier;
import squeek.spiceoflife.foodtracker.FoodSet;
import squeek.spiceoflife.foodtracker.foodgroups.FoodGroup;
import squeek.spiceoflife.foodtracker.foodgroups.FoodGroupRegistry;
import squeek.spiceoflife.helpers.FoodHelper;
import squeek.spiceoflife.network.PacketFoodHistory;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Use AppleCore nutrition once. No player proxies or consumption events. */
final class Meals {
    private static final String TAG="SpiceOfLifeHistory";

    private static boolean plain(ItemFood food) {
        String type=food.getClass().getSimpleName();
        if (!(food.getClass()==ItemFood.class || food.getClass()==net.minecraft.item.ItemSeedFood.class || food.getClass()==net.minecraft.item.ItemSoup.class
            || type.equals("ItemPamSeedFood") || type.equals("ItemPamPotionFood")
            || type.equals("BerryItem") || type.equals("BerryMedley"))) return false;
        for (String key:new String[]{"potionId","field_77851_ca"}) {
            try {
                java.lang.reflect.Field f=ItemFood.class.getDeclaredField(key);
                f.setAccessible(true);
                return f.getInt(food)<=0;
            } catch (ReflectiveOperationException ignored) {}
        }
        return false;
    }

    // The mod's top-level NBT reader dereferences a player. Delegate both payloads to its own codecs.
    static FoodHistory read(NBTTagCompound root) {
        FoodHistory history=new FoodHistory();
        NBTTagCompound persisted=root.getCompoundTag("ForgeData").getCompoundTag("PlayerPersisted").getCompoundTag(TAG);
        NBTTagCompound local=root.getCompoundTag(TAG);
        NBTTagCompound recent=ModConfig.FOOD_HISTORY_PERSISTS_THROUGH_DEATH?persisted:local;
        NBTTagCompound all=ModConfig.FOOD_MILESTONES_PERSISTS_THROUGH_DEATH?persisted:local;
        if (recent.hasKey("History")) history.getRecentHistory().readFromNBTData(recent.getCompoundTag("History"));
        if (all.hasKey("FullHistory")) ((FoodSet)history.getFullHistory()).readFromNBTData(all.getCompoundTag("FullHistory"));
        history.totalFoodsEatenAllTime=persisted.getInteger("Total");
        history.ticksActive=persisted.getLong("Ticks");
        return history;
    }

    static void write(NBTTagCompound root, FoodHistory history) {
        NBTTagCompound forge=root.getCompoundTag("ForgeData"), player=forge.getCompoundTag("PlayerPersisted");
        NBTTagCompound persisted=player.getCompoundTag(TAG), local=root.getCompoundTag(TAG);
        NBTTagCompound recent=new NBTTagCompound(), all=new NBTTagCompound();
        history.getRecentHistory().writeToNBTData(recent);
        ((FoodSet)history.getFullHistory()).writeToNBTData(all);
        (ModConfig.FOOD_HISTORY_PERSISTS_THROUGH_DEATH?persisted:local).setTag("History",recent);
        (ModConfig.FOOD_MILESTONES_PERSISTS_THROUGH_DEATH?persisted:local).setTag("FullHistory",all);
        persisted.setInteger("Total",history.totalFoodsEatenAllTime);
        player.setTag(TAG,persisted);
        forge.setTag("PlayerPersisted",player);
        root.setTag("ForgeData",forge);
        root.setTag(TAG,local);
    }

    private static FoodValues adjusted(FoodHistory history, ItemStack unit) throws ActionProblem {
        FoodValues base=AppleCoreAPI.accessor.getFoodValues(unit);
        if (!ModConfig.FOOD_MODIFIER_ENABLED || history.totalFoodsEatenAllTime<ModConfig.FOOD_EATEN_THRESHOLD
            || !FoodHelper.canFoodDiminish(unit)) return base;
        if (!Nutrition.supports(ModConfig.FOOD_MODIFIER_FORMULA))
            throw new ActionProblem(409,"当前食物递减公式尚未适配");
        Set<FoodGroup> groups=FoodGroupRegistry.getFoodGroupsForFood(unit);
        int diversity=history.getDistinctFoodGroups().size();
        float scale=0;
        if (groups.isEmpty()) scale=Nutrition.factor(history.getFoodCountForFoodGroup(unit,null),diversity,base.hunger);
        for (FoodGroup group:groups)
            scale+=Nutrition.factor(history.getFoodCountForFoodGroup(unit,group),diversity,base.hunger);
        return FoodModifier.getModifiedFoodValues(base,scale/Math.max(1,groups.size()));
    }

    private static FoodValues values(PlayerInventoryAccess.Handle h,FoodHistory history,ItemStack unit) throws ActionProblem {
        if (!HuntGear.skewer(unit) && !plain((ItemFood)unit.getItem())) throw new ActionProblem(409,"特殊效果或容器尚未适配，已保留食物");
        FoodValues value=h.onlinePlayer==null?adjusted(history,unit):
            AppleCoreAPI.accessor.getFoodValuesForPlayer(unit,h.onlinePlayer);
        if (history==null || value==null || value.hunger<=0 || !Float.isFinite(value.saturationModifier)
            || value.saturationModifier<0) throw new ActionProblem(409,"当前食物没有可用营养，请换一种");
        return value;
    }

    static void describe(PlayerInventoryAccess.Handle h, ItemStack[] slots, com.google.gson.JsonObject out) {
        com.google.gson.JsonObject foods=new com.google.gson.JsonObject();
        try {
            FoodHistory history=h.onlinePlayer==null?read(h.foodData()):FoodHistory.get(h.onlinePlayer);
            for(int i=0;i<slots.length;i++) if(HuntGear.edible(slots[i])) {
                ItemStack unit=slots[i].copy();
                unit.stackSize=1;
                com.google.gson.JsonObject row=new com.google.gson.JsonObject();
                row.addProperty("stamp",SlotStamp.of(slots[i]));
                try {
                    FoodValues v=values(h,history,unit);
                    row.addProperty("food",v.hunger);
                    row.addProperty("sat",2f*v.hunger*v.saturationModifier);
                } catch (ActionProblem unsupported) { row.addProperty("reason",unsupported.getMessage()); }
                foods.add(Integer.toString(i),row);
            }
        } catch (RuntimeException | LinkageError unavailable) {
            // Preview only. A failed lookup must not prevent using the crafting or furnace panel.
        }
        out.add("nutrition",foods);
    }

    static void prepare(PlayerInventoryAccess.Handle h, HuntVitals v, ItemStack unit) throws ActionProblem {
        try {
            FoodHistory history=h.onlinePlayer==null?read(h.foodData()):FoodHistory.get(h.onlinePlayer);
            FoodValues values=values(h,history,unit);
            FoodEaten meal=new FoodEaten(unit.copy());
            meal.foodValues=values;
            v.nourish(values.hunger,values.saturationModifier);
            if (h.onlinePlayer==null) {
                history.addFood(meal);
                v.mealSave=root->write(root,history);
            } else {
                v.mealSync=()->{
                    history.addFood(meal);
                    h.onlinePlayer.playerNetServerHandler.sendPacket(new PacketFoodHistory(history).getPacket());
                };
            }
        } catch (RuntimeException | LinkageError e) {
            GtnhWebTerminal.LOG.warn("Unsupported food history",e);
            throw new ActionProblem(409,"无法确认食物效果，未扣除");
        }
    }
}