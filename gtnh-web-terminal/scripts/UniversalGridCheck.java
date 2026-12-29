package dev.liooil.gtnhwebterminal;

import java.io.*;
import java.util.*;
import com.dreammaster.recipes.ShapedUniversalRecipe;
import com.dreammaster.recipes.ShapelessUniversalRecipe;
import net.minecraft.item.*;
import net.minecraft.nbt.*;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraftforge.oredict.OreDictionary;
import static dev.liooil.gtnhwebterminal.WorkshopCheck.*;

/** Reproduce the registry/guide split with the pack's actual recipe classes, no FML startup. */
public final class UniversalGridCheck {
    static final RecipeBook index=new RecipeBook();
    static com.google.gson.JsonObject plan(String key,boolean bench,boolean commit)throws Exception {
        return new CraftCenter(index.crafting,null,bench,new BackpackTxn(null,h)).plan(key,1,commit);
    }
    static void denied(String key,boolean bench)throws Exception{
        try {plan(key,bench,true);throw new AssertionError("unexpected execution "+key);}
        catch(ServerActions.ActionProblem e){assert e.status==404||e.status==409;}
    }
    static void insert(InventoryPlayer inv,ItemStack input){
        for(int i=0;i<36;i++)if(inv.mainInventory[i]==null){inv.mainInventory[i]=input;return;}
        throw new AssertionError("fixture capacity");
    }
    public static void check()throws Exception{
        KitchenCheck.init();
        var ctor=Arrays.stream(PlayerInventoryAccess.Handle.class.getDeclaredConstructors()).filter(c->c.getParameterCount()==8).findFirst().get();
        ctor.setAccessible(true);
        var inv=new InventoryPlayer(null);
        var root=new NBTTagCompound();
        root.setTag("Inventory",new NBTTagList());
        var file=new File("grid.dat");
        try(var stream=new FileOutputStream(file)){CompressedStreamTools.writeCompressed(root,stream);}
        h=(PlayerInventoryAccess.Handle)ctor.newInstance(UUID.randomUUID(),"fixture",false,true,inv,null,root,file);
        Item flint=add("flint",new Item()),log=add("log",new Item().setHasSubtypes(true)),
            bench=add("crafting_table",new Item()),chest=add("chest",new Item()),planks=add("planks",new Item());
        Item dust=add("fixture:clay_dust",new Item());
        Item blank=add("IguanaTweaksTConstruct:clayBucketUnfired",new Item());
        Item fired=add("IguanaTweaksTConstruct:clayBucketFired",new Item());
        Item raw=add("IguanaTweaksTConstruct:clayBucketWater",new Item().setContainerItem(fired));
        Item cooked=add("harvestcraft:freshwaterItem",new Item());
        OreDictionary.getOres("dustClay").add(new ItemStack(dust));
        OreDictionary.getOres("logWood").add(new ItemStack(log,1,32767));
        OreDictionary.getOres("plankWood").add(new ItemStack(planks,1,32767));
        var f=new ItemStack(flint);
        var table=new ShapedUniversalRecipe(new ItemStack(bench),f,f,"logWood","logWood");
        var box=new ShapedUniversalRecipe(new ItemStack(chest),"logWood","plankWood","logWood",
            "plankWood",f,"plankWood","logWood","plankWood","logWood");
        var bucket=new ShapedUniversalRecipe(new ItemStack(blank),null,null,null,
            "dustClay",null,"dustClay","dustClay","dustClay","dustClay");
        var mix=new ShapelessUniversalRecipe(new ItemStack(cooked,2),new ItemStack(raw));
        var unknown=new ShapedUniversalRecipe(new ItemStack(raw),f,f,"logWood","logWood"){};
        rows.addAll(List.of(table,box,bucket,mix,unknown));
        assert table.getInput().length==9 && table.getInput()[2]==null;
        index.indexCrafting();
        assert index.query(new ItemStack(bench),false,0).toString().contains("minecraft:flint");
        assert !CraftCenter.Catalog.gridRecipe(unknown);
        String key="minecraft:crafting_table@0";
        inv.mainInventory[0]=new ItemStack(flint,3);
        inv.mainInventory[2]=new ItemStack(log,3);
        assert index.crafting.search("crafting_table",0).getAsJsonArray("items").size()==1:"guide only, excluded from planner";
        var result=plan(key,false,true);
        assert result.get("executed").getAsBoolean()&&!result.get("needsBench").getAsBoolean();
        assert amount(log)==1&&amount(flint)==1&&amount(bench)==1;
        denied(key,false);
        inv.mainInventory[2]=new ItemStack(log,4,2);
        inv.mainInventory[3]=new ItemStack(planks,4);
        denied("minecraft:chest@0",false);
        assert amount(log)==4&&amount(planks)==4&&amount(flint)==1;
        plan("minecraft:chest@0",true,true);
        assert amount(chest)==1&&amount(log)==0&&amount(planks)==0&&amount(flint)==0;
        insert(inv,new ItemStack(dust,5));
        denied("iguanatweakstconstruct:claybucketunfired@0",false);
        assert amount(dust)==5;
        plan("iguanatweakstconstruct:claybucketunfired@0",true,true);
        assert amount(dust)==0&&amount(blank)==1;
        // This isolates the declared water conversion, not the smelt or real bucket fill.
        insert(inv,new ItemStack(raw));
        plan("harvestcraft:freshwateritem@0",false,true);
        assert amount(raw)==0&&amount(cooked)==2&&amount(fired)==1;
        rows.remove(mix);
        insert(inv,new ItemStack(raw));
        denied("harvestcraft:freshwateritem@0",true);
        assert amount(raw)==1&&amount(cooked)==2&&amount(fired)==1;
        insert(inv,new ItemStack(log,2));
        insert(inv,new ItemStack(flint,2));
        rows.remove(table);
        denied(key,false);
        assert amount(log)==2&&amount(flint)==2&&amount(bench)==1;
        System.out.println("PASS installed CoreMod grids: guide, 2x2, wildcard, 3x3, clay dust, shapeless, return, missing, wrong station, unknown subclass, deleted row");
    }
}
