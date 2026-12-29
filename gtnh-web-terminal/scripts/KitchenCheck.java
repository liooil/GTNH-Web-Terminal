package dev.liooil.gtnhwebterminal;

import java.util.*;
import com.google.gson.JsonObject;
import net.minecraft.item.*;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraft.nbt.NBTTagCompound;
import squeek.spiceoflife.foodtracker.FoodEaten;
import squeek.applecore.api.food.FoodValues;

final class KitchenCheck {
    static final ItemFood carrot=new ItemFood(3,.6f,false);
    static final Item potato=new ItemFood(1,.3f,false);
    static final Item skewers=new Item(){
        public EnumAction getItemUseAction(ItemStack s){return EnumAction.eat;}
    };
    static final Item stick=new Item();
    static final Item mat=new Item() {
            public boolean hasContainerItem(ItemStack s){return true;}
            public ItemStack getContainerItem(ItemStack s){s.setItemDamage(s.getItemDamage()+1);return s;}
        };
    static void init() throws Exception {
        var registry=Item.itemRegistry;
        var register=registry.getClass().getDeclaredMethod("add",int.class,String.class,Object.class,BitSet.class);
        register.setAccessible(true);
        register.invoke(registry,504,"minecraft:carrot",carrot,new BitSet());
        register.invoke(registry,505,"minecraft:potato",potato,new BitSet());
        register.invoke(registry,506,"gregtech:gt.metaitem.02",skewers,new BitSet());
        register.invoke(registry,507,"minecraft:stick",stick,new BitSet());
        register.invoke(registry,508,"fixture:tool",mat,new BitSet());
        register.invoke(registry,509,"minecraft:feather",new Item(),new BitSet());
    }
    static void run(PlayerInventoryAccess.Handle handle) throws Exception {
        var tx=new BackpackTxn(null,handle);
        var input=new JsonObject();
        input.addProperty("slot",35);
        tx.slots[35]=new ItemStack(carrot,2);
        input.addProperty("expectedFrom",SlotStamp.of(tx.slots[35]));
        var goods=new RanchGoods(tx,input);
        goods.spend("minecraft:carrot@0",1);
        assert tx.slots[35].stackSize==1;
        try{goods.spend("minecraft:carrot@0",1);throw new AssertionError();}catch(Ranch.Failure stale){}
        input.addProperty("expectedFrom",SlotStamp.of(tx.slots[35]));
        goods.spend("feed",1);
        assert tx.slots[35]==null;
        goods.receive("minecraft:carrot",3,0);
        assert Arrays.stream(tx.slots).anyMatch(s->s!=null&&s.getItem()==carrot&&s.stackSize==3);
        assert handle.inventory.mainInventory[35]==null;
        var key="gregtech:gt.metaitem.02@32200";
        assert Kitchen.includes(key)&&!Kitchen.includes("gregtech:gt.metaitem.02@32000");
        var before=Kitchen.stamp(handle.uuid,tx.slots,key,1,input);
        var nonce=Kitchen.offer(before);
        assert Kitchen.consume(nonce,before) && !Kitchen.consume(nonce,before);
        assert !Kitchen.consume(Kitchen.offer(before),"stale");
        tx.slots[35]=new ItemStack(stick);
        assert !before.equals(Kitchen.stamp(handle.uuid,tx.slots,key,1,input));
        var v=HuntVitals.load(PlayerInventoryAccess.initialData(handle.uuid,new net.minecraft.util.ChunkCoordinates(0,64,0),0));
        assert !HuntGear.canEat(v,new ItemStack(carrot));
        v.food.setFoodLevel(17);
        v.nourish(3,.6f);
        assert v.food.getFoodLevel()==20&&Math.abs(v.food.getSaturationLevel()-8.6f)<0.001;
        var evt=new QuestEvents();
        assert evt.committed("ranch.garden.keep")&&!evt.committed("ranch.garden.survey")&&!evt.committed("craft.menu");
        System.out.println("PASS real detached slots: stamped seed, feed, produce, stale plan, capped nutrition");
        var inputs=new ItemStack[]{new ItemStack(potato),new ItemStack(stick)};
        var out=new ItemStack(skewers,1,32200);
        var recipe=new ShapelessRecipes(out,Arrays.asList(inputs));
        var catalog=new CraftCenter.Catalog();
        var live=net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList();
        live.add(recipe);
        catalog.register(recipe,out,inputs,0);
        var lacking=new CraftCenter(catalog,null,false,tx).plan(key,1,false);
        assert !lacking.get("ready").getAsBoolean();
        tx.slots[34]=new ItemStack(potato);
        var preview=new CraftCenter(catalog,null,false,tx).plan(key,1,false);
        assert preview.get("ready").getAsBoolean() && tx.slots[34].stackSize==1;
        live.set(live.indexOf(recipe),new ShapelessRecipes(out,Arrays.asList(inputs)));
        try {new CraftCenter(catalog,null,false,tx).plan(key,1,false);throw new AssertionError("replaced recipe");}
        catch(ServerActions.ActionProblem rejected){assert rejected.status==409;}
        assert tx.slots[34].stackSize==1;
        live.remove(live.size()-1);
        var removed=new CraftCenter.Catalog();
        removed.register(null,out,inputs,0);
        try{new CraftCenter(removed,null,true,tx).plan(key,1,false);throw new AssertionError();}
        catch(ServerActions.ActionProblem rejected){}
        var pattern=new CraftCenter.Pattern(recipe,out,inputs,0);
        var returns=new ArrayList<ItemStack>();
        assert pattern.apply(inputs,null,returns).getItemDamage()==32200;
        assert pattern.apply(new ItemStack[]{new ItemStack(carrot),inputs[1]},null,returns)==null;
        var withTool=new ItemStack[]{new ItemStack(mat)};
        var toolRecipe=new ShapelessRecipes(out,Arrays.asList(withTool));
        new CraftCenter.Pattern(toolRecipe,out,withTool,0).apply(withTool,null,returns);
        assert returns.size()==1 && returns.get(0).getItemDamage()==1 && withTool[0].getItemDamage()==0;
        System.out.println("PASS registered-shape fixture: raw potato skewer, wrong input, detached tool remainder");
        squeek.spiceoflife.ModConfig.FOOD_HISTORY_PERSISTS_THROUGH_DEATH=false;
        squeek.spiceoflife.ModConfig.FOOD_MILESTONES_PERSISTS_THROUGH_DEATH=true;
        squeek.spiceoflife.ModConfig.FOOD_EATEN_THRESHOLD=10;
        var api=squeek.applecore.api.IAppleCoreAccessor.class;
        squeek.applecore.api.AppleCoreAPI.accessor=(squeek.applecore.api.IAppleCoreAccessor)
            java.lang.reflect.Proxy.newProxyInstance(api.getClassLoader(),new Class[]{api},(obj,method,args)->{
                if(method.getName().equals("getFoodValues"))return new FoodValues(3,.6f);
                throw new AssertionError(method);
            });
        var mealTx=new BackpackTxn(null,handle);
        mealTx.slots[35]=new ItemStack(carrot,2);
        try{HuntGear.eat(mealTx,35,v,handle);throw new AssertionError();}catch(ServerActions.ActionProblem full){}
        assert mealTx.slots[35].stackSize==2;
        v.food.setFoodLevel(16);
        HuntGear.eat(mealTx,35,v,handle);
        assert mealTx.slots[35].stackSize==1 && v.food.getFoodLevel()==19 && v.health==20;
        var battle=new Battle();
        battle.scout(1,AdventureEnemy.named("skeleton"),13);
        battle.engage(false);
        battle.charged=true;
        assert !SpiderHunt.turn(battle,"eat",mealTx,new ItemStack[4],v,new net.minecraft.world.WorldServer());
        assert battle.cooldown==32 && battle.turn==1 && v.health==18 && v.food.getFoodLevel()==19;
        System.out.println("PASS one real meal during a charged shot costs a turn, no extra heal");
        var saved=new NBTTagCompound();
        v.save(saved);v.save(saved);
        assert Meals.read(saved).totalFoodsEatenAllTime==1;
        assert HuntVitals.load(saved).food.getFoodLevel()==19;
        assert !handle.foodData().hasKey("SpiceOfLifeHistory");
        System.out.println("PASS ItemFood, full rejection, spend one, no extra healing, detached history");
        var roast=new ItemStack(skewers,1,32201);
        assert HuntGear.edible(roast) && !HuntGear.edible(new ItemStack(skewers,1,32202));
        var roastTx=new BackpackTxn(null,handle);
        roastTx.slots[35]=roast;
        v.food.setFoodLevel(10);
        HuntGear.eat(roastTx,35,v,handle);
        assert Arrays.stream(roastTx.slots).anyMatch(s->s!=null&&s.getItem()==stick);
        var root=new NBTTagCompound();
        var history=Meals.read(root);
        var meal=new FoodEaten(new ItemStack(carrot));
        meal.foodValues=new FoodValues(3,.6f);
        history.addFood(meal);
        Meals.write(root,history);
        var restored=Meals.read(root);
        assert restored.totalFoodsEatenAllTime==1 && restored.getFullHistory().size()==1 && restored.getRecentHistory().size()==1;
        System.out.println("PASS Spice of Life NBT roundtrip");
    }
}