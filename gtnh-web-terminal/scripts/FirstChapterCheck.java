package dev.liooil.gtnhwebterminal;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import com.google.gson.*;
import net.minecraft.item.*;
import net.minecraft.item.crafting.*;
import net.minecraft.nbt.*;
import betterquesting.api.utils.NBTConverter;
import betterquesting.questing.QuestInstance;
import betterquesting.questing.tasks.TaskRegistry;
import betterquesting.questing.rewards.RewardRegistry;
import bq_standard.tasks.factory.*;
import bq_standard.rewards.factory.*;
import bq_standard.tasks.*;
import bq_standard.rewards.*;
import static dev.liooil.gtnhwebterminal.WorkshopCheck.*;

/** Isolated exam harness. Never use BQ requirements as recipes or inventory credits. */
public class FirstChapterCheck {
    static final UUID user=UUID.randomUUID();
    static final String name="chapter-fixture";
    static final net.minecraft.server.MinecraftServer server=new net.minecraft.server.MinecraftServer();
    static final Map<UUID,JsonObject> definitions=new LinkedHashMap<>();
    static final Map<String,Item> items=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    static UUID key(JsonObject entry) {
        return new UUID(entry.get("questIDHigh:4").getAsLong(),entry.get("questIDLow:4").getAsLong());
    }
    static Item item(String raw)throws Exception {
        String id=raw.contains(":")?raw:"minecraft:"+raw;
        if(!items.containsKey(id)){
            var registered=(Item)Item.itemRegistry.getObject(id);
            if(registered==null){
                Item placeholder=new Item().setHasSubtypes(true);
                if(id.equals("gregtech:gt.metatool.01"))placeholder=new ToolModel().setHasSubtypes(true).setMaxStackSize(1);
                if(Set.of("minecraft:wooden_pickaxe","minecraft:wooden_axe","minecraft:wooden_shovel").contains(id)){
                    String type=id.substring(id.lastIndexOf('_')+1);
                    placeholder=new ItemTool(1,Item.ToolMaterial.WOOD,Collections.emptySet()){
                        public Set<String> getToolClasses(ItemStack s){return Set.of(type);}
                        public int getHarvestLevel(ItemStack s,String kind){return type.equals(kind)?0:-1;}
                    };
                }
                if(id.startsWith("minecraft:wooden_"))placeholder.setHasSubtypes(false).setMaxStackSize(1).setMaxDamage(64);
                registered=add(id,placeholder);
            }
            items.put(id,registered);
        }
        return items.get(id);
    }
    static void register(JsonElement node)throws Exception {
        if(!node.isJsonObject())return;
        var obj=node.getAsJsonObject();
        if(obj.has("id:8")&&obj.has("Count:3"))item(obj.get("id:8").getAsString());
        for(var e:obj.entrySet())register(e.getValue());
    }
    static void load() throws Exception {
        for(var pair:definitions.entrySet()){
            var q=new QuestInstance();
            var nbt=NBTConverter.readTypedCompound(pair.getValue());
            q.readFromNBT(nbt);
            QuestEngine.DB.put(pair.getKey(),q);
            assert q.getTasks().getEntries().size()==nbt.getTagList("tasks",10).tagCount();
            assert q.getRewards().getEntries().size()==nbt.getTagList("rewards",10).tagCount();
            assert q.getRequirements().size()==nbt.getTagList("preRequisites",10).tagCount();
        }
    }
    public static void check(String file)throws Exception {
        setupBlocks();
        KitchenCheck.init();
        Config.allowProgression=true;
        GtnhI18n.install(java.util.Collections.emptyMap());
        var db=new JsonParser().parse(Files.readString(Path.of(file))).getAsJsonObject();
        var chapter=db.getAsJsonObject("questLines:9").getAsJsonObject("0:10");
        for(var e:chapter.getAsJsonObject("quests:9").entrySet())definitions.put(key(e.getValue().getAsJsonObject()),null);
        for(var e:db.getAsJsonObject("questDatabase:9").entrySet()){
            var obj=e.getValue().getAsJsonObject();
            if(definitions.containsKey(key(obj)))definitions.put(key(obj),obj);
        }
        assert definitions.size()==46&&!definitions.containsValue(null);
        for(var q:definitions.values())register(q);
        var t=TaskRegistry.INSTANCE;
        t.register(FactoryTaskRetrieval.INSTANCE);
        t.register(FactoryTaskOptionalRetrieval.INSTANCE);
        t.register(FactoryTaskCheckbox.INSTANCE);
        t.register(FactoryTaskCrafting.INSTANCE);
        t.register(FactoryTaskHunt.INSTANCE);
        var r=RewardRegistry.INSTANCE;
        r.register(FactoryRewardChoice.INSTANCE);
        r.register(FactoryRewardItem.INSTANCE);
        r.register(FactoryRewardXP.INSTANCE);
        load();
        var dir=QuestEngine.IO.getClass().getDeclaredField("dirProgress");
        dir.setAccessible(true);
        dir.set(QuestEngine.IO,new File("QuestProgress"));
        assert QuestEngine.IO.ensurePlayerProgressLoaded(user);
        var data=PlayerInventoryAccess.initialData(user,new net.minecraft.util.ChunkCoordinates(0,70,0),0);
        Path save=Files.createDirectories(Path.of("playerdata")).resolve(user+".dat");
        try(var out=Files.newOutputStream(save)){CompressedStreamTools.writeCompressed(data,out);}
        assert QuestEngine.DB.size()==46;
        System.out.println("Loaded "+definitions.size()+" definitions");
        runChapter();
    }
    static BackpackTxn bag() throws Exception {return BackpackTxn.open(server,user,name);}
    static void advance(QuestEvents facts)throws Exception {QuestEngine.advance(server,user,name,facts);}
    static ItemStack stack(String raw,int n)throws Exception{
        String[] p=raw.split("@");
        return new ItemStack(item(p[0]),n,p.length==1?0:Integer.parseInt(p[1]));
    }
    static boolean same(ItemStack v,ItemStack target){
        return v!=null&&v.getItem()==target.getItem()&&v.getItemDamage()==target.getItemDamage();
    }
    static int count(String raw)throws Exception{
        var target=stack(raw,1);int total=0;
        for(var v:bag().slots)if(same(v,target))total+=v.stackSize;
        return total;
    }
    static void spend(BackpackTxn b,String raw,int n)throws Exception{
        var target=stack(raw,1);
        for(int i=0;i<b.slots.length&&n>0;i++){
            var v=b.slots[i];if(!same(v,target))continue;
            int take=Math.min(n,v.stackSize);n-=take;v.stackSize-=take;
            if(v.stackSize==0)b.slots[i]=null;
        }
        assert n==0:raw+" short "+n;
    }
    static void setupBlocks()throws Exception {
        var registry=net.minecraft.block.Block.blockRegistry;
        var register=registry.getClass().getDeclaredMethod("add",int.class,String.class,Object.class,BitSet.class);
        register.setAccessible(true);
        for(String key:List.of("dirt","log","cobblestone","gravel","clay","Thaumcraft:blockMagicalLog","Thaumcraft:blockCustomPlant","BiomesOPlenty:mud","BiomesOPlenty:bamboo")){
            var block=new net.minecraft.block.Block(net.minecraft.block.material.Material.rock){
                @Override public int getHarvestLevel(int meta){return 0;}
                @Override public int quantityDropped(Random r){return key.equals("clay")?4:1;}
                @Override public Item getItemDropped(int meta,Random r,int fortune){return key.equals("clay")?items.get("minecraft:clay_ball"):items.get(key);}
                @Override public int damageDropped(int meta){return meta;}
            };
            int id=next;item(key);
            register.invoke(registry,id,key.contains(":")?key:"minecraft:"+key,block,new BitSet());
        }
        item("clay_ball");
        assert net.minecraft.init.Blocks.log!=null;
    }
    static long work;
    static int latest;
    static void gather(String raw,int n)throws Exception{
        var req=new JsonObject();req.addProperty("type","mine.start");req.addProperty("seq",0);
        req.addProperty("resource",raw.equals("clay_ball")?"clay":raw);
        if(raw.equals("cobblestone")){
            var slots=bag().slots;
            for(int i=0;i<slots.length;i++)if(same(slots[i],stack("wooden_pickaxe",1))){
                req.addProperty("toolSlot",i);req.addProperty("toolStamp",SlotStamp.of(slots[i]));break;
            }
        }
        if(raw.equals("log")||raw.equals("clay_ball")){
            var store=new MiningStore(Path.of("."),user);
            String face=raw.equals("log")?"log:0":"clay";
            MiningRegion region=latest==0?null:store.read(latest);
            while(region==null||region.left.getOrDefault(face,0)<n){
                assert latest<100;
                region=store.explore(latest,555L+latest);latest=region.number;
            }
            req.addProperty("region",region.number);req.addProperty("revision",region.revision);req.addProperty("wood",0);
        }
        int before=count(raw);
        JsonObject status=HandMining.run(server,req,user,name);
        req.addProperty("id",status.get("id").getAsString());req.addProperty("type","mine.heartbeat");
        for(int seq=1;status.get("collected").getAsInt()<n;seq++){
            assert seq<1000&&status.get("active").getAsBoolean():status;
            req.addProperty("seq",seq);
            for(int i=0;i<6;i++){HandMining.tick(server);work++;}
            var facts=QuestEvents.begin();
            try{status=HandMining.run(server,req,user,name);}finally{QuestEvents.end();}
            if(facts.harvested)deliver(facts,"mine.heartbeat");
        }
        req.addProperty("type","mine.stop");HandMining.run(server,req,user,name);
        assert count(raw)==before+n;
    }
    static JsonObject operation(UUID id,String type,int index)throws Exception{
        var in=new JsonObject();in.addProperty("id",id.toString());
        var detail=QuestEngine.request(server,user,name,in,"quest.detail");
        in.add("stamp",detail.get("stamp"));
        if(index>=0)in.addProperty("index",index);
        var q=QuestEngine.quest(id);
        if(type.equals("claim"))for(var reward:q.getRewards().getEntries())
            if(reward.getValue() instanceof RewardChoice)in.addProperty("choice"+reward.getID(),0);
        var before=inventory();
        if(type.equals("claim")&&in.entrySet().stream().anyMatch(e->e.getKey().startsWith("choice"))){
            var missing=new JsonObject();
            missing.add("id",in.get("id"));missing.add("stamp",in.get("stamp"));
            try{QuestEngine.request(server,user,name,missing,"quest.claim");throw new AssertionError("missing choice");}
            catch(ServerActions.ActionProblem rejected){assert rejected.status==409;}
            assert !q.hasClaimed(user)&&before.equals(inventory());
            // A validated request invalidates the view generation even when a choice was missing.
            var refreshed=QuestEngine.request(server,user,name,in,"quest.detail");
            assert !refreshed.get("stamp").equals(in.get("stamp"));
            in.add("stamp",refreshed.get("stamp"));
        }
        var out=QuestEngine.request(server,user,name,in,"quest."+type);
        assert out.get("committed").getAsBoolean()&&!out.has("questWarning"):out;
        try{QuestEngine.request(server,user,name,in,"quest."+type);throw new AssertionError("replay "+id);}
        catch(ServerActions.ActionProblem stale){assert stale.status==409:stale;}
        if(type.equals("claim"))audit(id,before);
        return out;
    }
    static UUID id(long n){return new UUID(0,n);}
    static void manual(long n,String type,int index)throws Exception{operation(id(n),type,index);}
    static void done(long n)throws Exception {
        var q=QuestEngine.quest(id(n));
        assert q.isComplete(user):n+" "+QuestEngine.state(q,user)+" "+q.getTasks().getEntries();
    }
    static boolean bench,furnace;
    static int boxes;
    static RecipeBook actual=new RecipeBook();
    static final List<ItemStack> storage=new ArrayList<>();
    static void stash(String... keep)throws Exception{
        assert boxes>0;
        var b=bag();
        for(int i=0;i<b.slots.length;i++){
            ItemStack x=b.slots[i];if(x==null)continue;
            boolean retain=false;
            for(String k:keep)if(item(k)==x.getItem())retain=true;
            if(!retain){storage.add(x.copy());b.slots[i]=null;}
        }
        assert storage.size()<=boxes*27:storage.size();
        b.commit();advance(new QuestEvents());
    }
    static void place(String raw)throws Exception {
        var b=bag();spend(b,raw,1);b.commit();
        switch(raw){case "crafting_table" ->bench=true;case "furnace"->furnace=true;case "chest"->boxes++;default->throw new AssertionError();}
    }
    static void shaped(String output,int n,String... grid)throws Exception{row(stack(output,n),grid);}
    static void mix(String output,int n,String... ingredients)throws Exception{
        var inputs=new ArrayList<ItemStack>();
        for(String raw:ingredients)inputs.add(stack(raw,1));
        var out=stack(output,n);var recipe=new ShapelessRecipes(out,inputs);
        rows.add(recipe);
    }
    static void registerRecipes()throws Exception{
        for(String pair:List.of("Llog","Fflint","Ccobblestone","Wwool","Tstring","Hleather","pplanks","sstick","Dbattlegear2:shield.wood"))
            materials.put(pair.charAt(0),item(pair.substring(1)));
        mix("flint",1,"gravel","gravel","gravel");
        mix("planks",2,"log");
        shaped("stick",4,"p","p");
        shaped("crafting_table",1,"FF","LL");
        shaped("wooden_pickaxe",1,"ppp"," s "," s ");
        shaped("wooden_shovel",1,"p","s","s");
        shaped("wooden_axe",1,"pp","ps"," s");
        shaped("wooden_hoe",1,"pp"," s"," s");
        shaped("wooden_sword",1,"p","p","s");
        shaped("chest",1,"LpL","pFp","LpL");
        shaped("furnace",1,"CCC","FFF","CCC");
        shaped("oak_stairs",4,"p  ","pp ","ppp");
        shaped("stone_stairs",4,"C  ","CC ","CCC");
        shaped("etfuturum:white_bed",1,"WWW","ppp");
        shaped("battlegear2:shield.wood",1,"FLF","LCL","FLF");
        shaped("battlegear2:shield.hide",1,"FHF","HDH","FHF");
        shaped("battlegear2:spear.wood",1," Ts","THT","sT ");
    }
    static void makeItem(String raw,int n)throws Exception{
        String key=(raw.contains(":")?raw:"minecraft:"+raw).toLowerCase(Locale.ROOT)+(raw.contains("@")?"":"@0");
        var center=new CraftCenter(actual.crafting,server.worldServers[0],bench,bag());
        QuestEvents facts=QuestEvents.begin();
        try {
            var plan=center.plan(key,n,true);
            assert plan.get("runs").getAsInt()==n && plan.getAsJsonObject("output").get("count").getAsInt()==n*plan.get("perRun").getAsInt();
            assert plan.get("ready").getAsBoolean():plan;
        } catch(Exception ex){throw new AssertionError(key+" x"+n,ex);}
        finally { QuestEvents.end(); }
        assert !facts.crafts.isEmpty();
        deliver(facts,"craft.execute");
    }
    static void check(long n)throws Exception{manual(n,"check",0);done(n);}
    static void checkClaimLogs()throws Exception{
        int missing=64-count("log");if(missing>0)gather("log",missing);
        manual(484,"submit",1);done(484);assert count("log")==54;
    }
    static final Ranch pasture=new Ranch();
    static final Random random=new Random(42);
    static void hunt(Ranch.Species kind,int number)throws Exception {
        item("porkchop");item("beef");item("leather");item("wool");
        JsonObject empty=new JsonObject();empty.addProperty("slot",35);empty.addProperty("expectedFrom","empty");
        if(pasture.herds[kind.ordinal()]==null)
            pasture.act("scout",kind,0,new RanchGoods(bag(),empty),random);
        for(int t=0;t<32000;t++)pasture.tick(random);
        for(int i=0;i<number;i++){
            for(int t=0;t<100;t++)pasture.tick(random);
            var a=pasture.animals.stream().filter(x->x.species==kind&&x.adult()&&!x.penned)
                .min(Comparator.comparingInt(x->x.color)).orElseThrow();
            var b=bag();assert b.slots[35]==null;
            var goods=new RanchGoods(b,empty);
            pasture.act("track",null,a.id,goods,random);
            for(int step=0;pasture.target!=0&&step<120;step++){
                while(pasture.ticks<pasture.readyAt)pasture.tick(random);
                pasture.act(pasture.fright>=2?"wait":pasture.distance>0?"sneak":"strike",null,a.id,goods,random);
            }
            assert pasture.victory==a&&goods.changed;
            b.commit();
            var ev=QuestEvents.begin();
            try{QuestEvents.hunted(user,pasture.victory);}finally{QuestEvents.end();}
            deliver(ev,"ranch.strike");advance(ev);
        }
    }
    static long now;
    static final Garden farm=new Garden();
    static void pass(int seconds){
        for(int i=0;i<seconds;i++)farm.second();
        now+=seconds*20L;
    }
    static void garden(String op,Garden.Crop crop,int index)throws Exception {
        var b=bag();var in=new JsonObject();
        String raw=op.equals("bed")?"dirt":op.equals("sow")?crop.plant():null;
        if(raw!=null){
            ItemStack seed=stack(raw,1);
            for(int i=0;i<b.slots.length;i++)if(same(b.slots[i],seed)){
                in.addProperty("slot",i);in.addProperty("expectedFrom",SlotStamp.of(b.slots[i]));break;
            }
        }
        var goods=new RanchGoods(b,in);
        farm.act(op,crop,index,now,goods);
        if(goods.changed){b.commit();advance(new QuestEvents());}
    }
    static void survey(Garden.Crop crop)throws Exception{
        item(crop.seed);item(crop.fruit);pass(181);
        garden("survey",crop,0);pass(60);garden("gather",crop,0);
    }
    static void grow(Garden.Crop c,int i,int cycles)throws Exception{
        survey(c);
        if(farm.beds[i]==null)garden("bed",c,i);garden("sow",c,i);
        for(int n=0;n<cycles;n++){
            while(farm.beds[i].moisture<c.seconds){pass(60);garden("water",c,i);}
            pass(c.seconds);garden("keep",c,i);
        }
        if(c.bush()||c.tree())garden("lift",c,i);
    }
    static final Expedition trip=new Expedition();
    static void trail(String op,int route)throws Exception{
        var tx=bag();
        now=Math.max(now,trip.ready);
        var in=new JsonObject();
        var tool=item(route==2?"wooden_shovel":"wooden_axe");
        for(int i=0;i<tx.slots.length;i++)if(tx.slots[i]!=null&&tx.slots[i].getItem()==tool){
            if(op.equals("bundle")&&tx.slots[i].getMaxDamage()-tx.slots[i].getItemDamage()<4){
                for(int n=0;n<4;n++)trail("cut",route);
                return;
            }
            in.addProperty("slot",i);in.addProperty("expectedFrom",SlotStamp.of(tx.slots[i]));break;
        }
        trip.act(op,route,now,new RanchGoods(tx,in));
        tx.commit(); advance(new QuestEvents());
    }
    static void trails()throws Exception{
        for(int route=0;route<4;route++){
            for(int i=0;i<(route<2?1:4);i++){
                now+=6020;trail("depart",route);
                if(trip.scouting)trail("enter",route);
                if(route<2){trail("seedling",route);trail("bundle",route);trail("cut",route);}
                else for(int n=0;n<4;n++)trail("bundle",route);
                trail("return",route);
            }
        }
    }
    static final String GT="gregtech:gt.metatool.01", HC="harvestcraft:", BUCKET="IguanaTweaksTConstruct:clayBucket";
    // Independent tool data from MaterialsInit, GTTool, ToolSoftMallet and MetaGeneratedTool.
    static final class ToolModel extends Item {
        public boolean hasContainerItem(ItemStack s){return true;}
        public ItemStack getContainerItem(ItemStack s){
            ItemStack out=s.copy();var n=out.getTagCompound().getCompoundTag("GT.ToolStats");
            long wear=n.getLong("Damage")+(s.getItemDamage()==14?800:100);
            if(wear>=n.getLong("MaxDamage"))return null;
            n.setLong("Damage",wear);
            return out;
        }
    }
    static ItemStack toolModel(boolean mallet)throws Exception{
        var out=stack(GT+(mallet?"@14":"@34"),1);
        var tag=new NBTTagCompound();var stats=new NBTTagCompound();
        stats.setString("PrimaryMaterial",mallet?"Wood":"Flint");
        stats.setString("SecondaryMaterial","Wood");
        stats.setLong("MaxDamage",100L*(mallet?16*8:128));
        stats.setByte("Mode",(byte)0);
        tag.setTag("GT.ToolStats",stats);
        if(!mallet){
            var enchant=new NBTTagCompound();var list=new NBTTagList();
            enchant.setShort("id",(short)20);enchant.setShort("lvl",(short)1);
            list.appendTag(enchant);tag.setTag("ench",list);
        }
        out.setTagCompound(tag);return out;
    }
    static void menu()throws Exception{
        row(toolModel(true),"pp ","pps","pp ");
        row(toolModel(false),"F","s");
        var bowl=stack("bowl",1);
        var knife=new ItemStack[]{stack(GT+"@34",1),stack("planks",1)};
        var recipe=new ShapedRecipes(1,2,knife,bowl);
        rows.add(recipe);
        materials.put('c',item("clay_ball"));
        shaped(BUCKET+"Unfired",1,"c c"," c ");
        item(BUCKET+"Water").setContainerItem(item(BUCKET+"Fired"));
        mix(HC+"freshwaterItem",2,BUCKET+"Water");
        mix(HC+"teaItem",1,HC+"boiledwaterItem",HC+"tealeafItem");
        mix(HC+"pamappleSapling",1,"apple","sapling");
        mix("gregtech:gt.metaitem.02@32200",1,"potato","stick");
        mix("gregtech:gt.metaitem.02@32201",1,"baked_potato","stick");
        mix("Natura:berryMedley",2,"Natura:berry@0","Natura:berry@1","Natura:berry@2","Natura:berry@3","bowl","bowl");
        mix(HC+"blueberrysmoothieItem",1,GT+"@14","Natura:berry@1","snowball");
    }
    static void bake(String raw)throws Exception{
        assert furnace;
        String output=switch(raw){
            case "potato"->"baked_potato";
            case BUCKET+"Unfired"->BUCKET+"Fired";
            case HC+"freshwaterItem"->HC+"boiledwaterItem";
            case HC+"grapeItem"->HC+"raisinsItem";
            case "gregtech:gt.metaitem.02@32200"->"gregtech:gt.metaitem.02@32201";
            default->throw new AssertionError(raw);
        };
        var b=bag();spend(b,raw,1);spend(b,"planks",1);work+=200;
        var product=stack(output,1);
        b.add(product);b.commit();
        var facts=QuestEvents.begin();
        try{QuestEvents.smelted(product);}finally{QuestEvents.end();}
        assert facts.crafts.isEmpty();
        deliver(facts,"inventory.move");
    }
    static void deliver(QuestEvents facts,String action)throws Exception{
        var receipt=new JsonObject();
        facts.publish(server,user,name,action,receipt);
        assert !receipt.has("questWarning"):receipt;
        assert !facts.take():action;
    }
    static void kitchen()throws Exception{
        var req=((TaskRetrieval)QuestEngine.quest(id(1475)).getTasks().getValue(0)).requiredItems.get(0);
        var wrong=toolModel(false);wrong.getTagCompound().removeTag("ench");
        assert !QuestEngine.match(req,wrong,false,true);
        wrong=toolModel(false);wrong.getTagCompound().getCompoundTag("GT.ToolStats").setString("PrimaryMaterial","Iron");
        assert !QuestEngine.match(req,wrong,false,true);
        makeItem(GT+"@14",1);done(444);
        makeItem(GT+"@34",1);done(1475);
        var lockedKnife=(TaskCrafting)QuestEngine.quest(id(470)).getTasks().getValue(2);
        assert !QuestEngine.quest(id(470)).isUnlocked(user)&&lockedKnife.getUsersProgress(user)[0]==1;
        makeItem("etfuturum:white_bed",1);done(13);done(14);
        stash("log","stick","planks","dirt","flint",GT);
        makeItem("planks",8);
        grow(Garden.Crop.POTATO,1,2);
        bake("potato");makeItem("gregtech:gt.metaitem.02@32200",1);
        assert !QuestEngine.quest(id(442)).isComplete(user);
        bake("gregtech:gt.metaitem.02@32200");done(442);
        makeItem("gregtech:gt.metaitem.02@32201",1);
        assert count("gregtech:gt.metaitem.02@32201")==2;
        grow(Garden.Crop.OAK,2,1);
        makeItem(HC+"pamappleSapling",1);done(440);
        grow(Garden.Crop.TEA,2,1);grow(Garden.Crop.GRAPE,3,1);
        gather("clay_ball",4);
        makeItem(BUCKET+"Unfired",1);bake(BUCKET+"Unfired");
        var b=bag();spend(b,BUCKET+"Fired",1);b.add(stack(BUCKET+"Water",1));b.commit();work+=24;
        makeItem(HC+"freshwaterItem",1);assert count(BUCKET+"Fired")==1;
        bake(HC+"freshwaterItem");makeItem(HC+"teaItem",1);bake(HC+"grapeItem");done(471);
        stash("log","stick","planks","dirt","flint",GT);
        var colors=List.of(Garden.Crop.RASPBERRY,Garden.Crop.BLUE,Garden.Crop.BLACK,Garden.Crop.MALO);
        for(var c:colors){
            if(count("dirt")<2)gather("dirt",2);
            grow(c,4,c.meta<2?5:1);
            if(c.meta<2)for(int i=0;i<4;i++)survey(c);
        }
        done(469);
        makeItem("bowl",2);makeItem("Natura:berryMedley",1);done(470);
        survey(Garden.Crop.SNOW);
        makeItem(HC+"blueberrysmoothieItem",4);done(1856);
        assert count("snowball")==0&&count("Natura:berry@1")==0;
        for(var x:bag().slots)if(x!=null&&x.getItem()==item(GT)){
            long d=x.getTagCompound().getCompoundTag("GT.ToolStats").getLong("Damage");
            assert d==(x.getItemDamage()==14?3200:200):d;
        }
        System.out.println("Kitchen OK");
    }
    static Map<String,Integer> inventory()throws Exception{
        var counts=new TreeMap<String,Integer>();
        for(var x:bag().slots)if(x!=null){
            String k=Item.itemRegistry.getNameForObject(x.getItem())+"@"+x.getItemDamage();
            counts.merge(k,x.stackSize,Integer::sum);
        }
        return counts;
    }
    static void finish()throws Exception{
        // Explicit player input, including the two quests with non-zero high words.
        for(long n:new long[]{1495,1500,1501,1834,2145,2406,2874,396,397,1844})check(n);
        operation(new UUID(6030998045467231653L,-5633785243568862283L),"check",0);
        operation(new UUID(-6502977507987861941L,-7688742850291984857L),"check",0);
        for(UUID key:definitions.keySet()){
            var q=QuestEngine.quest(key);
            assert q.isComplete(user)&&QuestEngine.targets(q,user):key;
            assert q.isUnlocked(user);
            if(q.hasClaimed(user))continue;
            if(inventory().size()>18)stash();
            operation(key,"claim",-1);
        }
        assert payout==46:payout;
        assert boxes==5 && storage.size()<=boxes*27;
        assert expectedLevels==25;
        var before=inventory();
        QuestEngine.IO.savePlayerProgress(user).get();
        Path file=Path.of("QuestProgress",user+".json");
        try(var stream=Files.newInputStream(Path.of("playerdata",user+".dat"))){
            var tag=CompressedStreamTools.readCompressed(stream);
            assert tag.getInteger("XpLevel")==expectedLevels;
        }
        load();
        assert QuestEngine.DB.values().stream().noneMatch(q->q.isComplete(user));
        try(var reader=Files.newBufferedReader(file)){
            QuestEngine.DB.readLoadedProgressFromNBT(
                betterquesting.storage.PlayerProgressJson.readRecord(reader,user).progress(),true);
        }
        for(UUID key:definitions.keySet()){
            var q=QuestEngine.quest(key);
            assert q.isComplete(user)&&q.hasClaimed(user)&&QuestEngine.targets(q,user)&&!QuestEngine.claimable(q,user):key;
            System.out.println("READBACK "+key.getMostSignificantBits()+"/"+key.getLeastSignificantBits()+" tasks="+q.getTasks().size()+" claimed");
        }
        assert before.equals(inventory());
        System.out.println("PASS conditional BQ definitions="+payout+" levels="+expectedLevels+" staged stacks="+storage.size()+" fixture work="+work);
    }
    static int payout,expectedLevels;
    static void audit(UUID id,Map<String,Integer> before)throws Exception{
        for(var e:definitions.get(id).getAsJsonObject("rewards:9").entrySet()){
            var r=e.getValue().getAsJsonObject();String kind=r.get("rewardID:8").getAsString();
            if(kind.endsWith(":xp")){assert r.get("isLevels:1").getAsInt()==1;expectedLevels+=r.get("amount:3").getAsInt();continue;}
            for(var entry:r.entrySet())if(entry.getKey().endsWith(":9")){
                for(var row:entry.getValue().getAsJsonObject().entrySet()){
                    if(kind.endsWith(":choice")&&!row.getKey().equals("0:10"))continue;
                    var x=row.getValue().getAsJsonObject();
                    before.merge(x.get("id:8").getAsString()+"@"+x.get("Damage:2").getAsInt(),x.get("Count:3").getAsInt(),Integer::sum);
                }
            }
        }
        assert before.equals(inventory()):id+" expected "+before+" actual "+inventory();
        payout++;
    }
    static void runChapter()throws Exception{
        assert Arrays.stream(bag().slots).allMatch(Objects::isNull);
        assert QuestEngine.DB.values().stream().noneMatch(q->q.isComplete(user));
        var types=new TreeMap<String,Integer>();
        for(var q:QuestEngine.DB.values()){
            for(var t:q.getTasks().getEntries())types.merge(t.getValue().getClass().getSimpleName(),1,Integer::sum);
            for(var v:q.getRewards().getEntries())types.merge(v.getValue().getClass().getSimpleName(),1,Integer::sum);
        }
        assert types.equals(Map.of("RewardChoice",9,"RewardItem",62,"RewardXP",2,"TaskCheckbox",16,
            "TaskCrafting",15,"TaskHunt",1,"TaskOptionalRetrieval",6,"TaskRetrieval",24)):types;
        System.out.println(types);
        gather("dirt",8);done(0);
        manual(0,"claim",-1);
        assert count("apple")==1;
        gather("gravel",9);gather("log",5);
        assert !QuestEngine.quest(id(2)).isComplete(user);
        manual(2,"submit",1);done(2);assert count("log")==3;
        registerRecipes();menu();actual.indexCrafting();
        assert !QuestEngine.quest(id(5)).isUnlocked(user);
        makeItem("flint",3);done(1);assert count("gravel")==0;
        assert !new CraftCenter(actual.crafting,server.worldServers[0],false,bag())
            .plan("minecraft:flint@0",1,false).get("ready").getAsBoolean();
        assert count("flint")==3;
        assert !QuestEngine.quest(id(1204)).isComplete(user);
        makeItem("crafting_table",1);done(1204);place("crafting_table");
        check(4);
        gather("log",64);gather("gravel",60);
        makeItem("planks",22);makeItem("stick",3);
        for(String kind:List.of("pickaxe","shovel","axe","hoe"))makeItem("wooden_"+kind,1);
        done(5);makeItem("chest",1);done(3);place("chest");
        int sticks=count("stick");assert sticks>0&&sticks<8:sticks;
        manual(6,"submit",0);assert count("stick")==0&&!QuestEngine.quest(id(6)).isComplete(user);
        makeItem("stick",3);manual(6,"submit",0);done(6);assert count("stick")==sticks+4;
        checkClaimLogs();
        gather("cobblestone",64);done(8);assert count("wooden_pickaxe")==0;
        makeItem("furnace",1);done(9);place("furnace");
        makeItem("oak_stairs",2);makeItem("stone_stairs",2);done(1849);
        hunt(Ranch.Species.PIG,1);
        var pig=(TaskHunt)QuestEngine.quest(id(10)).getTasks().getValue(0);
        assert pig.getUsersProgress(user)==0;
        makeItem("wooden_sword",1);done(11);
        assert pig.getUsersProgress(user)==0;
        makeItem("battlegear2:shield.wood",1);done(446);
        makeItem("planks",8);
        makeItem("chest",4);
        for(int i=0;i<4;i++)place("chest");
        assert boxes==5;
        System.out.println("Starter OK");
        hunt(Ranch.Species.PIG,4);
        assert pig.getUsersProgress(user)==4&&!QuestEngine.quest(id(10)).isComplete(user);
        hunt(Ranch.Species.PIG,1);done(10);
        hunt(Ranch.Species.SHEEP,6);for(int i=0;i<20&&count("wool")<6;i++)hunt(Ranch.Species.SHEEP,1);done(12);
        hunt(Ranch.Species.COW,5);for(int i=0;i<20&&count("leather")<5;i++)hunt(Ranch.Species.COW,1);
        makeItem("battlegear2:shield.hide",1);done(448);
        check(1841);check(1842);check(1843);manual(1843,"claim",-1);
        assert count("string")==8;
        makeItem("battlegear2:spear.wood",1);done(450);
        makeItem("wooden_axe",1);trails();done(865);done(946);
        System.out.println("Animal and expedition OK");
        farm.light=12;gather("dirt",12);
        grow(Garden.Crop.CARROT,0,5);done(7);
        System.out.println("Carrots OK");
        kitchen();
        finish();
    }
}
