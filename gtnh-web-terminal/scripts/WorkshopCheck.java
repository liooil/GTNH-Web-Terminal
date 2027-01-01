package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonObject;
import java.io.*;
import java.util.*;
import net.minecraft.item.*;
import net.minecraft.item.crafting.*;
import net.minecraft.nbt.*;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Material flow fixture. Layouts are samples, never registrations in the server. */
final class WorkshopCheck {
    static int next=580;
    static final Map<Character,Item> materials=new HashMap<>();
    static final List<IRecipe> rows=CraftingManager.getInstance().getRecipeList();
    static final CraftCenter.Catalog book=new CraftCenter.Catalog();
    static PlayerInventoryAccess.Handle h;

    static Item add(String name,Item item)throws Exception{
        var register=Item.itemRegistry.getClass().getDeclaredMethod("add",int.class,String.class,Object.class,BitSet.class);
        register.setAccessible(true);
        register.invoke(Item.itemRegistry,next++,name.contains(":")?name:"minecraft:"+name,item,new BitSet());
        return item;
    }
    static ItemStack line(String id,int count,String... grid)throws Exception{
        Item item=add(id,new Item());
        var result=new ItemStack(item,count);
        row(result,grid);
        return result;
    }
    static IRecipe row(ItemStack out,String... grid){
        ItemStack[] cells=new ItemStack[grid[0].length()*grid.length];
        int i=0;
        for(char c:String.join("",grid).toCharArray())cells[i++]=c==' '?null:new ItemStack(Objects.requireNonNull(materials.get(c)));
        var recipe=new ShapedRecipes(grid[0].length(),grid.length,cells,out);
        rows.add(recipe);
        book.register(recipe,out,cells,grid[0].length());
        return recipe;
    }
    static JsonObject make(String key,boolean bench,int count,boolean execute)throws Exception{
        return new CraftCenter(book,null,bench,new BackpackTxn(null,h)).plan(key,count,execute);
    }
    static void reject(String key,boolean bench)throws Exception{
        try{make(key,bench,1,true);throw new AssertionError(key);}
        catch(ActionProblem e){assert e.status==409 || e.status==404;}
    }
    static int amount(Item item){
        return Arrays.stream(h.inventory.mainInventory).filter(s->s!=null&&s.getItem()==item).mapToInt(s->s.stackSize).sum();
    }
    static void batches()throws Exception{
        var slots=h.inventory.mainInventory;
        Item log=materials.get('L'),plank=materials.get('p');
        String key="minecraft:planks@0";
        // GT can halve hand-crafted plank yields. Use the live recipe in both cases.
        for(int perRun:new int[]{2,4}){
            var recipe=row(new ItemStack(plank,perRun),"L");
            for(int runs:new int[]{2,5,64}){
                Arrays.fill(slots,null);
                slots[0]=new ItemStack(log,64);
                var plan=make(key,false,runs,false);
                assert plan.get("runs").getAsInt()==runs && plan.get("perRun").getAsInt()==perRun;
                assert plan.getAsJsonObject("output").get("count").getAsInt()==runs*perRun;
                var steps=plan.getAsJsonArray("steps");
                assert steps.size()==1 && steps.get(0).getAsJsonObject().get("times").getAsInt()==runs;
                assert amount(log)==64 && amount(plank)==0;
                var done=make(key,false,runs,true);
                assert done.get("output").equals(plan.get("output"));
                assert amount(log)==64-runs && amount(plank)==runs*perRun;
            }
            if(perRun==2)rows.remove(recipe);
        }
        Arrays.fill(slots,null);
        slots[0]=new ItemStack(log,2);
        var shortPlan=make(key,false,5,false);
        assert !shortPlan.get("ready").getAsBoolean();
        assert shortPlan.getAsJsonArray("missing").get(0).getAsJsonObject().get("count").getAsInt()==3;
        try{make(key,false,5,true);throw new AssertionError("partial batch");}
        catch(ActionProblem e){assert e.status==409 && amount(log)==2 && amount(plank)==0;}

        // Six intermediates plus the root per run exceed 384 steps. Many incomplete
        // alternatives for the smaller grid exhaust the shared 2048-attempt budget.
        materials.put('P',line("fixture:part",1,"W").getItem());
        line("fixture:deep",1,"PPP","PPP");
        var wide=line("fixture:wide",1,"PPP");
        for(int i=1;i<12;i++)row(wide,"PPP");
        for(String target:List.of("fixture:deep@0","fixture:wide@0")){
            try{make(target,true,64,true);throw new AssertionError("accepted oversized plan");}
            catch(ActionProblem e){assert e.status==409 && e.getMessage().contains("计划过大"):e;}
            assert amount(log)==2 && amount(plank)==0 && amount(materials.get('P'))==0;
        }
        System.out.println("PASS planks runs 2/5/64 yield 4/10/128 or 8/20/256, missing 3, step and search limits");
    }
    static void run()throws Exception{
        var ctor=Arrays.stream(PlayerInventoryAccess.Handle.class.getDeclaredConstructors()).filter(c->c.getParameterCount()==8).findFirst().get();
        ctor.setAccessible(true);
        var inv=new net.minecraft.entity.player.InventoryPlayer(null);
        var root=new NBTTagCompound();
        root.setTag("Inventory",new NBTTagList());
        var file=new File("workshop.dat");
        try(var stream=new FileOutputStream(file)){CompressedStreamTools.writeCompressed(root,stream);}
        h=(PlayerInventoryAccess.Handle)ctor.newInstance(UUID.randomUUID(),"fixture",false,true,inv,null,root,file);
        materials.put('s',KitchenCheck.stick);
        int i=0;
        for(String pair:List.of("Llog","Fflint","Ccobblestone","Wwool","Tstring","Hleather")){
            Item item=add(pair.substring(1),new Item());
            materials.put(pair.charAt(0),item);
            inv.mainInventory[i++]=new ItemStack(item,32);
        }
        materials.put('p',line("planks",4,"L").getItem());
        row(new ItemStack(KitchenCheck.stick,4),"p","p");
        line("crafting_table",1,"FF","LL");
        line("wooden_pickaxe",1,"ppp"," s "," s ");
        line("wooden_shovel",1,"p","s","s");
        line("wooden_axe",1,"pp","ps"," s");
        line("wooden_hoe",1,"pp"," s"," s");
        line("wooden_sword",1,"p","p","s");
        line("chest",1,"LpL","pFp","LpL");
        line("furnace",1,"CCC","FFF","CCC");
        line("oak_stairs",4,"p  ","pp ","ppp");
        line("stone_stairs",4,"C  ","CC ","CCC");
        line("etfuturum:white_bed",1,"WWW","ppp");
        line("bowl",4,"p p"," p ");
        materials.put('D',line("battlegear2:shield.wood",1,"FLF","LCL","FLF").getItem());
        line("battlegear2:shield.hide",1,"FHF","HDH","FHF");
        line("battlegear2:spear.wood",1," Ts","THT","sT ");
        var gt=add("gregtech:gt.metatool.01",new Item());
        for(int meta:new int[]{14,34}){
            var output=new ItemStack(gt,1,meta);
            NBTTagCompound stats=new NBTTagCompound(),tag=new NBTTagCompound();
            stats.setString("PrimaryMaterial",meta==14?"Wood":"Flint");tag.setTag("GT.ToolStats",stats);
            output.setTagCompound(tag);
            row(output,meta==14?new String[]{"pp ","pps","pp "}:new String[]{"F","s"});
        }
        make("minecraft:crafting_table@0",false,1,true);
        int logs=amount(materials.get('L'));
        reject("minecraft:wooden_pickaxe@0",false);
        assert logs==amount(materials.get('L'));
        for(String id:List.of("wooden_pickaxe","wooden_shovel","wooden_axe","wooden_hoe","wooden_sword",
            "chest","furnace","oak_stairs","stone_stairs","bowl","etfuturum:white_bed","battlegear2:shield.wood",
            "battlegear2:shield.hide","battlegear2:spear.wood","gregtech:gt.metatool.01@14","gregtech:gt.metatool.01@34")){
            String key=(id.contains(":")?"":"minecraft:")+id+(id.contains("@")?"":"@0");
            var made=make(key,true,id.contains("stairs")?2:1,true);
            assert made.get("executed").getAsBoolean();
            if(id.contains("stairs"))assert made.getAsJsonObject("output").get("count").getAsInt()==8;
            assert made.getAsJsonObject("output").get("key").getAsString().equals(key);
        }
        assert amount(gt)==2 && amount(materials.get('D'))==0;
        var paper=line("paper",2,"TTT");
        String key="minecraft:paper@0";
        assert make(key,true,1,false).get("ready").getAsBoolean();
        rows.remove(rows.size()-1);
        int thread=amount(materials.get('T'));
        reject(key,true);
        assert thread==amount(materials.get('T')) && amount(paper.getItem())==0;
        var unsafe=new ShapelessRecipes(paper,Collections.emptyList()){};
        assert !CraftCenter.Catalog.gridRecipe(unsafe);
        var choices=new RecipeBook.Choices(List.of(new ItemStack(materials.get('L'),1,32767)));
        assert choices.accepts(new ItemStack(materials.get('L'),1,2)) && !choices.accepts(new ItemStack(materials.get('C')));
        var bag=new BackpackTxn(null,h);
        Arrays.fill(bag.slots,new ItemStack(materials.get('C'),64));
        try{new CraftCenter(book,null,true,bag).plan("minecraft:stone_stairs@0",4,true);throw new AssertionError();}
        catch(ActionProblem e){assert e.status==409;}
        System.out.println("PASS starter matrix incl four wood tools, sword, stairs x8, bed, chest, furnace, bowls, shields, spear, GT NBT; 2x2 refusal, deletion, full bag, ore");
        // A deleted first row must not conceal another live recipe for the same product.
        // The two rows even use different workstations. Never silently run the deleted cheap one.
        var replacement=add("fixture:alternate",new Item());
        IRecipe retired=row(new ItemStack(replacement),"T");
        IRecipe surviving=row(new ItemStack(replacement),"TTT");
        rows.remove(retired);
        String alternate="fixture:alternate@0";
        var noTable=make(alternate,false,1,false);
        assert !noTable.get("ready").getAsBoolean() && noTable.get("needsBench").getAsBoolean():noTable;
        reject(alternate,false);
        assert amount(materials.get('T'))==thread;
        make(alternate,true,1,true);
        assert amount(materials.get('T'))==thread-3 && amount(replacement)==1;
        thread-=3;
        IRecipe twin=row(new ItemStack(replacement),"TTT");
        var original=make(alternate,true,1,false);
        rows.remove(surviving);
        var switched=make(alternate,true,1,false);
        assert original.get("ready").getAsBoolean() && switched.get("ready").getAsBoolean();
        assert !Kitchen.stamp(h.uuid,inv.mainInventory,alternate,1,original)
            .equals(Kitchen.stamp(h.uuid,inv.mainInventory,alternate,1,switched));
        rows.remove(twin);
        reject(alternate,true);
        assert book.search("fixture:alternate",0).getAsJsonArray("items").size()==0;
        System.out.println("PASS removed preferred row, surviving 3x3 alternative, removed-only search");
        rows.clear();
        // A matching grid with a higher priority result must win even if both objects are live.
        row(new ItemStack(materials.get('F')),"T");
        line("fixture:shadow",1,"T");
        reject("fixture:shadow@0",false);
        assert thread==amount(materials.get('T'));
        batches();
        rows.clear();
        // Forge tool-class contracts without loading the world or instantiating an avatar.
        var hatchet=new ItemTool(1,Item.ToolMaterial.WOOD,Collections.emptySet()){
            @Override public Set<String> getToolClasses(ItemStack s){return Collections.singleton("axe");}
        };
        add("test_axe",hatchet);
        var hoe=add("test_hoe",new ItemHoe(Item.ToolMaterial.WOOD));
        var shield=materials.get('D');
        shield.setMaxDamage(40);
        var tx=new BackpackTxn(null,h);
        var in=new JsonObject();
        in.addProperty("slot",35);
        tx.slots[35]=new ItemStack(hatchet);
        in.addProperty("expectedFrom",SlotStamp.of(tx.slots[35]));
        var goods=new RanchGoods(tx,in);
        try {goods.spend("shovel",4);throw new AssertionError();} catch(Ranch.Failure expected){}
        goods.spend("axe",4);
        assert tx.slots[35].getItemDamage()==4;
        try {goods.spend("axe",1);throw new AssertionError();} catch(Ranch.Failure expected){}
        tx.slots[35]=new ItemStack(hoe);
        in.addProperty("expectedFrom",SlotStamp.of(tx.slots[35]));
        goods.spend("hoe",1);
        assert tx.slots[35].getItemDamage()==1;
        tx.slots[35]=new ItemStack(shield);
        var stamp=SlotStamp.of(tx.slots[35]);
        assert HuntGear.block(tx.slots,35,stamp,3)==2 && tx.slots[35].getItemDamage()==1;
        try{HuntGear.block(tx.slots,35,stamp,3);throw new AssertionError();}catch(ActionProblem stale){}
        System.out.println("PASS wrong tool, four-cut wear, stale tool, hoe, shield block and stale shield");
    }
}
