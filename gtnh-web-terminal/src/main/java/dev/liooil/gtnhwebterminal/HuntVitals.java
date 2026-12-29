package dev.liooil.gtnhwebterminal;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemFood;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.FoodStats;
import net.minecraft.world.EnumDifficulty;

/** Detached player data. Online FoodStats ticks belong exclusively to Minecraft. */
final class HuntVitals {
    float health, maxHealth = 20;
    boolean invulnerable;
    final FoodStats food = new FoodStats();

    static HuntVitals load(NBTTagCompound tag) {
        HuntVitals v = new HuntVitals();
        NBTTagList attributes = tag.getTagList("Attributes", 10);
        for (int i = 0; i < attributes.tagCount(); i++) {
            NBTTagCompound a = attributes.getCompoundTagAt(i);
            if ("generic.maxHealth".equals(a.getString("Name")) && a.getDouble("Base") > 0) {
                v.maxHealth = (float) a.getDouble("Base");
            }
        }
        v.health = tag.getFloat(tag.hasKey("HealF", 99) ? "HealF" : "Health");
        v.invulnerable = tag.getCompoundTag("abilities").getBoolean("invulnerable");
        v.food.readNBT(tag);
        return v;
    }

    static HuntVitals live(EntityPlayerMP player) {
        HuntVitals v = new HuntVitals();
        v.health = player.getHealth();
        v.maxHealth = player.getMaxHealth();
        v.invulnerable = player.capabilities.disableDamage;
        NBTTagCompound tag = new NBTTagCompound();
        player.getFoodStats().writeNBT(tag);
        v.food.readNBT(tag);
        return v;
    }

    void publish(EntityPlayerMP player) {
        if (player.getHealth() != health) player.setHealth(health);
        player.getFoodStats().readNBT(foodTag());
    }

    java.util.function.Consumer<NBTTagCompound> mealSave;
    Runnable mealSync;

    void save(NBTTagCompound root) {
        if (mealSave != null) mealSave.accept(root);
        root.setFloat("HealF", health);
        root.setShort("Health", (short) Math.ceil(health));
        food.writeNBT(root);
    }

    NBTTagCompound foodTag() {
        NBTTagCompound tag = new NBTTagCompound();
        food.writeNBT(tag);
        return tag;
    }

    boolean canHeal(boolean rule) {
        return rule && health > 0 && health < maxHealth && food.getFoodLevel() >= 18;
    }

    // Checkpoint only at a food/health transition or when processing a player mutation.
    int delay(boolean rule) {
        NBTTagCompound tag = foodTag();
        if (tag.getFloat("foodExhaustionLevel") > 4) return 1;
        int timer = tag.getInteger("foodTickTimer");
        if (canHeal(rule)) return Math.max(1, 80 - timer);
        return timer != 0 ? 1 : 0;
    }

    // FoodStats.onUpdate, 1.7.10. No starvation damage or other world simulation while offline.
    void advance(int ticks, boolean rule, EnumDifficulty difficulty) {
        if (ticks <= 0 || health <= 0 || invulnerable) return;
        NBTTagCompound tag = foodTag();
        int level = food.getFoodLevel(), timer = tag.getInteger("foodTickTimer");
        float saturation = food.getSaturationLevel(), exhaustion = tag.getFloat("foodExhaustionLevel");
        for (int i = 0; i < ticks; i++) {
            if (exhaustion > 4) {
                exhaustion -= 4;
                if (saturation > 0) saturation = Math.max(0, saturation - 1);
                else if (difficulty != EnumDifficulty.PEACEFUL) level = Math.max(0, level - 1);
            }
            if (rule && level >= 18 && health < maxHealth) {
                if (++timer >= 80) {
                    health = Math.min(maxHealth, health + 1);
                    exhaustion = Math.min(40, exhaustion + 3);
                    timer = 0;
                }
            } else {
                timer = 0;
                if (exhaustion <= 4) break;
            }
        }
        tag.setInteger("foodLevel", level);
        tag.setFloat("foodSaturationLevel", saturation);
        tag.setFloat("foodExhaustionLevel", exhaustion);
        tag.setInteger("foodTickTimer", timer);
        food.readNBT(tag);
    }

    boolean canEat(ItemFood item) {
        if (invulnerable || health <= 0) return false;
        if (food.needFood()) return true;
        // ItemFood.onItemRightClick passes this private flag to EntityPlayer.canEat.
        for (String name : new String[] { "alwaysEdible", "field_77852_bZ" }) {
            try {
                java.lang.reflect.Field flag = ItemFood.class.getDeclaredField(name);
                flag.setAccessible(true);
                return flag.getBoolean(item);
            } catch (ReflectiveOperationException ignored) {}
        }
        return false;
    }

    void nourish(int hunger, float modifier) {
        NBTTagCompound tag = foodTag();
        int level = Math.min(20, food.getFoodLevel() + hunger);
        tag.setInteger("foodLevel",level);
        tag.setFloat("foodSaturationLevel",Math.min(level,food.getSaturationLevel()+2f*hunger*modifier));
        food.readNBT(tag);
    }
}
