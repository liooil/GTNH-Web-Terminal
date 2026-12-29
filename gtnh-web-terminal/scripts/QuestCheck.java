package dev.liooil.gtnhwebterminal;

import java.net.*;
import net.minecraftforge.fluids.*;
import net.minecraft.item.ItemStack;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import net.minecraft.nbt.*;
import com.google.gson.stream.JsonWriter;
import betterquesting.storage.PlayerProgressJson;

/** Standalone in a fresh temp directory. Map installed BQ's SRG calls to the local patched MC names in memory. */
public class QuestCheck {
    public static void main(String[] args) throws Exception {
        Map<String,String> names = new HashMap<>();
        for (String row : Files.readAllLines(Paths.get(args[0]))) {
            String[] fields = row.split(" ");
            if (!row.startsWith("MD:") && !row.startsWith("FD:")) continue;
            String from = fields[1], to = fields[row.startsWith("FD:") ? 2 : 3];
            names.put(from.substring(from.lastIndexOf('/')+1),to.substring(to.lastIndexOf('/')+1));
        }
        List<URL> urls = new ArrayList<>();
        for(String part : System.getProperty("java.class.path").split(File.pathSeparator)) urls.add(new File(part).toURI().toURL());
        Remapper mapping = new Remapper() {
            public String mapMethodName(String owner, String name, String desc) {
                // A dedicated server lacks the creative-tab enumeration method. Mapping it to
                // patchedMc's getSubItems would conceal the production linkage failure.
                if (name.equals("func_150895_a")) return name;
                return names.getOrDefault(name,name);
            }
            public String mapFieldName(String owner, String name, String desc) { return names.getOrDefault(name,name); }
        };
        URLClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new),ClassLoader.getPlatformClassLoader()){
            protected Class<?> findClass(String n) throws ClassNotFoundException {
                if (!n.startsWith("com.dreammaster.recipes.") && !n.startsWith("squeek.") && !n.startsWith("betterquesting.") && !n.startsWith("bq_standard.")) return super.findClass(n);
                try (InputStream stream = getResourceAsStream(n.replace('.','/')+".class")) {
                    if(stream==null) throw new ClassNotFoundException(n);
                    ClassWriter w = new ClassWriter(0);
                    new ClassReader(stream).accept(new RemappingClassAdapter(w,mapping),ClassReader.EXPAND_FRAMES);
                    byte[] code=w.toByteArray();
                    return defineClass(n,code,0,code.length);
                } catch(IOException e){ throw new ClassNotFoundException(n,e); }
            }
        };
        {
            Thread.currentThread().setContextClassLoader(loader);
            try {
                if (args.length == 2 && args[1].equals("--universal"))
                    loader.loadClass("dev.liooil.gtnhwebterminal.UniversalGridCheck").getMethod("check").invoke(null);
                else if (args.length == 3 && args[1].equals("--preflight"))
                    loader.loadClass("dev.liooil.gtnhwebterminal.DeploymentCheck").getMethod("check",String.class).invoke(null,args[2]);
                else if (args.length == 2) loader.loadClass("dev.liooil.gtnhwebterminal.FirstChapterCheck")
                    .getMethod("check",String.class).invoke(null,args[1]);
                else loader.loadClass(QuestCheck.class.getName()).getMethod("check").invoke(null);
            }
            finally {
                Class<?> io=loader.loadClass("betterquesting.api2.utils.BQThreadedIO");
                for(String channel:List.of("DISK_IO","INSTANCE")) io.getMethod("shutdown").invoke(io.getField(channel).get(null));
            }
        }
    }

    static final class HoneyTank extends net.minecraft.item.Item implements IFluidContainerItem {
        final Fluid honey=new Fluid("honey");
        public FluidStack getFluid(ItemStack s) { return s.getItemDamage()==0? new FluidStack(honey,1000) : null; }
        public int getCapacity(ItemStack s) { return 1000; }
        public int fill(ItemStack s, FluidStack f, boolean drain) { return 0; }
        public FluidStack drain(ItemStack s,int max,boolean execute) {
            if(max<1000 || getFluid(s)==null) return null;
            if(execute) s.setItemDamage(1);
            return new FluidStack(honey,1000);
        }
    }
    @SuppressWarnings("unchecked")
    public static void check() throws Exception {
        KitchenCheck.init();
        UUID fresh = UUID.randomUUID();
        var initial = PlayerInventoryAccess.initialData(fresh, new net.minecraft.util.ChunkCoordinates(4,70,-11),0);
        assert initial.getLong("UUIDLeast")==fresh.getLeastSignificantBits();
        assert initial.getTagList("Pos",6).tagCount()==3 && initial.getTagList("Rotation",5).tagCount()==2;
        assert initial.getTagList("Inventory",10).tagCount()==0 && initial.getShort("Air")==300;
        assert HuntVitals.load(initial).health==20 && HuntVitals.load(initial).food.getFoodLevel()==20;
        assert initial.getCompoundTag("abilities").getBoolean("mayBuild");
        assert initial.getCompoundTag("ForgeData").hasKey("PlayerPersisted",10);
        System.out.println("PASS data-only initial player NBT, health, food, abilities and extensions");
        int[] have = {0,0}, need = {2,4};
        assert QuestRules.allocate(3,have,need,i->true,false)==3;
        assert Arrays.equals(have,new int[]{2,1});
        assert !QuestRules.met(have,need,false) && QuestRules.met(have,need,true);
        assert QuestRules.due(1001,20,false)==2000 && QuestRules.due(1001,20,true)==2001;
        NBTTagCompound xp = new NBTTagCompound();
        QuestRules.experience(xp,15,17);
        assert xp.getInteger("XpLevel")==16 && xp.getInteger("XpTotal")==17;
        QuestEvents evt = new QuestEvents();
        for (String type : "mine.explore mine.remove plot.claim craft.execute build.place build.remove platform.build hunt.attack hunt.equip hunt.unequip hunt.eat hunt.start hunt.flee machine.setWorking inventory.move foundry.load foundry.take foundry.fuel foundry.pour foundry.convert foundry.lava".split(" ")) assert evt.committed(type):type;
        for(String type:"mine.heartbeat mine.tick mine.list mine.read craft.search craft.plan build.quote platform.quote hunt.status foundry.status".split(" ")) assert !evt.committed(type);
        evt.harvested=true;
        assert evt.committed("mine.heartbeat") && evt.committed("mine.tick");
        UUID player = UUID.randomUUID();
        var tasks = List.of(new bq_standard.tasks.TaskCrafting(), new bq_standard.tasks.TaskHunt(),
            new bq_standard.tasks.TaskCheckbox(),new bq_standard.tasks.TaskRetrieval(),
            new bq_standard.tasks.TaskOptionalRetrieval(),new bq_standard.tasks.TaskMeeting(),
            new bq_standard.tasks.TaskLocation(),new bq_standard.tasks.TaskFluid());
        UUID other = UUID.randomUUID();
        for (var task:tasks) {
            assert !task.isComplete(player);
            QuestProgress.merge(task, other, null, true);
            QuestProgress.merge(task, player, task instanceof bq_standard.tasks.TaskHunt ? 3 : null, true);
            assert task.isComplete(player) && task.isComplete(other);
            if(task instanceof bq_standard.tasks.TaskHunt h) assert h.getUsersProgress(player)==3;
        }
        Path file = Paths.get("progress.json");
        assert !Files.exists(file);
        NBTTagList list = new NBTTagList();
        for (long value : new long[]{0,-7319134567890987654L}) {
            NBTTagCompound q = new NBTTagCompound(), data = new NBTTagCompound();
            q.setLong("questIDHigh",value);
            q.setLong("questIDLow",value);
            data.setString("uuid",player.toString());
            data.setBoolean("claimed",value!=0);
            data.setLong("timestamp",10001);
            NBTTagList completed=new NBTTagList();
            completed.appendTag(data);
            q.setTag("completed",completed);
            list.appendTag(q);
        }
        try(JsonWriter writer = new JsonWriter(Files.newBufferedWriter(file))) { PlayerProgressJson.write(writer,list,player); }
        try(Reader reader = Files.newBufferedReader(file)) {
            NBTTagList read = PlayerProgressJson.readRecord(reader,player).progress();
            assert read.tagCount()==2;
            for(int i=0;i<2;i++) {
                NBTTagCompound c=read.getCompoundTagAt(i).getTagList("completed",10).getCompoundTagAt(0);
                assert c.getLong("timestamp")==10001 && c.getString("uuid").equals(player.toString());
            }
        }
        var q = new betterquesting.questing.QuestInstance();
        UUID zero = new UUID(0L,0L);
        QuestEngine.DB.put(zero,q);
        var io = QuestEngine.IO;
        var dir = io.getClass().getDeclaredField("dirProgress");
        dir.setAccessible(true);
        dir.set(io,new File("QuestProgress"));
        assert io.ensurePlayerProgressLoaded(player);
        assert !Files.exists(Paths.get("QuestProgress"));
        assert QuestEngine.state(q,player).equals("active");
        var checkbox = new bq_standard.tasks.TaskCheckbox();
        assert !QuestEngine.targets(q,player);
        var optional = new bq_standard.tasks.TaskOptionalRetrieval();
        q.getTasks().add(1,optional);
        assert !QuestEngine.targets(q,player);
        q.getTasks().add(0,checkbox);
        assert !QuestEngine.targets(q,player);
        QuestProgress.merge(checkbox,player,null,true);
        assert QuestEngine.targets(q,player);
        assert !optional.isComplete(player);
        NBTTagCompound info=new NBTTagCompound();
        info.setLong("timestamp",123L);
        info.setBoolean("claimed",false);
        q.setCompletionInfo(player,info);
        assert q.isComplete(player) && !q.isComplete(other);
        net.minecraft.item.Item item=new net.minecraft.item.Item();
        var registry=net.minecraft.item.Item.itemRegistry;
        var register=registry.getClass().getDeclaredMethod("add",int.class,String.class,Object.class,BitSet.class);
        register.setAccessible(true);
        register.invoke(registry,501,"minecraft:test_apple",item,new BitSet());
        assert registry.getIDForObject(item)==501;
        var ctor=Arrays.stream(PlayerInventoryAccess.Handle.class.getDeclaredConstructors()).filter(c->c.getParameterCount()==8).findFirst().get();
        ctor.setAccessible(true);
        var inventory=new net.minecraft.entity.player.InventoryPlayer(null);
        File dataFile=new File("player.dat");
        var root=new NBTTagCompound();
        root.setTag("Inventory",new NBTTagList());
        try(var stream=new FileOutputStream(dataFile)){CompressedStreamTools.writeCompressed(root,stream);}
        var handle=(PlayerInventoryAccess.Handle)ctor.newInstance(player,"fixture",false,true,inventory,null,root,dataFile);
        KitchenCheck.run(handle);
        WorkshopCheck.run();
        io.savePlayerProgress(player).get();
        assert Files.exists(Paths.get("QuestProgress",player+".json"));
        Config.allowProgression = true;
        GtnhI18n.install(java.util.Collections.emptyMap());
        QuestHttpCheck.check(player, item);
        var runCtor=Arrays.stream(QuestEngine.class.getDeclaredConstructors()).filter(c->c.getParameterCount()==3).findFirst().get();
        runCtor.setAccessible(true);
        var run=(QuestEngine)runCtor.newInstance(null,player,"fixture");
        var h=QuestEngine.class.getDeclaredField("handle");
        h.setAccessible(true); h.set(run,handle);
        var members=QuestEngine.class.getDeclaredField("members");
        members.setAccessible(true); ((List<UUID>)members.get(run)).add(player);
        var claim=QuestEngine.class.getDeclaredMethod("claim", UUID.class,betterquesting.api.questing.IQuest.class,com.google.gson.JsonObject.class);
        claim.setAccessible(true);
        var fixed=new bq_standard.rewards.RewardItem();
        fixed.items.add(new betterquesting.api.utils.BigItemStack(item,1));
        var choice=new bq_standard.rewards.RewardChoice();
        choice.choices.add(new betterquesting.api.utils.BigItemStack(item,3));
        choice.choices.add(new betterquesting.api.utils.BigItemStack(item,5));
        var levels=new bq_standard.rewards.RewardXP();
        levels.levels=true; levels.amount=15;
        var linked=new bq_standard.rewards.RewardQuestCompletion();
        linked.questNum=new UUID(-34L,-56L);
        var next=new betterquesting.questing.QuestInstance();
        next.getTasks().add(0,new bq_standard.tasks.TaskCheckbox());
        QuestEngine.DB.put(linked.questNum,next);
        q.getRewards().add(0,fixed);q.getRewards().add(4,choice);
        q.getRewards().add(5,levels);q.getRewards().add(6,linked);
        var in=new com.google.gson.JsonObject();
        assert QuestEngine.claimable(q,player);
        for(int i=0;i<2;i++){
            if(i==1) {
                in.addProperty("choice4",1);
                Arrays.fill(inventory.mainInventory,new net.minecraft.item.ItemStack(item,64));
            }
            try { claim.invoke(run,zero,q,in); throw new AssertionError("Unchosen or full payout"); }
            catch(java.lang.reflect.InvocationTargetException ex) {
                if(!(ex.getCause() instanceof ServerActions.ActionProblem p && p.status==409)) throw ex;
            }
            assert QuestEngine.claimable(q,player) && !next.isComplete(player) && !PlayerInventoryAccess.questPending(handle);
        }
        Arrays.fill(inventory.mainInventory,null);
        claim.invoke(run,zero,q,in);
        assert inventory.mainInventory[0].stackSize==6;
        assert q.hasClaimed(player) && next.isComplete(player) && !PlayerInventoryAccess.questPending(handle);
        try(var stream = new FileInputStream(dataFile)){
            var tag=CompressedStreamTools.readCompressed(stream);
            assert tag.getInteger("XpLevel")==15;
            assert tag.getTagList("Inventory",10).getCompoundTagAt(0).getByte("Count")==6;
        }
        try { claim.invoke(run,zero,q,in); throw new AssertionError("replay"); }
        catch(java.lang.reflect.InvocationTargetException ex) {
            if(!(ex.getCause() instanceof ServerActions.ActionProblem p && p.status==409)) throw ex;
        }
        System.out.println("PASS all 4 rewards, missing choice, capacity, duplicate claim and NBT readback");
        var retrieval=new bq_standard.tasks.TaskRetrieval();
        retrieval.requiredItems.add(new betterquesting.api.utils.BigItemStack(item,6));
        var quest=new betterquesting.questing.QuestInstance();
        quest.getTasks().add(0,retrieval);
        var consume=new bq_standard.tasks.TaskRetrieval();
        consume.requiredItems.add(new betterquesting.api.utils.BigItemStack(item,2));
        consume.consume=true;
        quest.getTasks().add(1,consume);
        quest.setProperty(betterquesting.api.properties.NativeProps.AUTO_CLAIM,true);
        var award=new bq_standard.rewards.RewardXP();
        award.levels=true; award.amount=1;
        quest.getRewards().add(0,award);
        UUID second = new UUID(0,2);
        QuestEngine.DB.put(second,quest);
        var craft=new bq_standard.tasks.TaskCrafting();
        craft.allowCraft=true;
        craft.requiredItems.add(new betterquesting.api.utils.BigItemStack(item,2,41).setOreDict("fixtureApple"));
        var hunt=new bq_standard.tasks.TaskHunt();
        hunt.required=2; hunt.idName="Spider";hunt.ignoreNBT=true;hunt.damageType="";
        var evidence=new betterquesting.questing.QuestInstance();
        evidence.getTasks().add(0,craft); evidence.getTasks().add(1,hunt);
        var ignored = new bq_standard.tasks.TaskOptionalRetrieval();
        ignored.requiredItems.add(new betterquesting.api.utils.BigItemStack(item,1));
        var arrival = new bq_standard.tasks.TaskLocation();
        var meeting = new bq_standard.tasks.TaskMeeting();
        evidence.getTasks().add(2,ignored);
        evidence.getTasks().add(3,arrival);
        evidence.getTasks().add(4,meeting);
        QuestEngine.DB.put(new UUID(0,3),evidence);
        var process=QuestEngine.class.getDeclaredMethod("process",QuestEvents.class);
        process.setAccessible(true);
        var submission=QuestEngine.class.getDeclaredMethod("inventory",UUID.class,betterquesting.api.questing.tasks.ITask.class,boolean.class);
        submission.setAccessible(true);
        var events = QuestEvents.begin();
        AdventureEnemy enemy = AdventureEnemy.forClass(net.minecraft.entity.monster.EntitySpider.class);
        QuestEvents.victory(player,enemy);
        QuestEvents.crafted(new net.minecraft.item.ItemStack(item,1));
        QuestEvents.end();
        assert events.victoryOf(other)==null;
        var projectile=QuestEvents.begin();
        QuestEvents.victory(player,enemy,true);
        QuestEvents.end();
        assert projectile.killSource().equals("arrow") && projectile.killType(other)==null;
        hunt.damageType="player";
        process.invoke(run,projectile);
        assert hunt.getUsersProgress(player)==0 && events.killSource().equals("player");
        process.invoke(run,events);
        process.invoke(run,events);
        assert !ignored.isComplete(player) && !meeting.isComplete(player) && !arrival.isComplete(player);
        assert retrieval.isComplete(player) && !consume.isComplete(player) && !quest.isComplete(player);
        assert hunt.getUsersProgress(player)==1 && craft.getUsersProgress(player)[0]==1;
        assert inventory.mainInventory[0].stackSize==6;
        submission.invoke(run,second,consume,true);
        assert inventory.mainInventory[0].stackSize==4;
        process.invoke(run,new QuestEvents());
        assert quest.hasClaimed(player) && quest.isComplete(player);
        assert hunt.getUsersProgress(player)==1 && craft.getUsersProgress(player)[0]==1;
        try(var stream = new FileInputStream(dataFile)){
            assert CompressedStreamTools.readCompressed(stream).getInteger("XpLevel")==16;
        }
        var loaded = new betterquesting.questing.QuestInstance();
        loaded.getTasks().add(0,new bq_standard.tasks.TaskCheckbox());
        QuestEngine.DB.put(zero,loaded);
        try(Reader reader = Files.newBufferedReader(Paths.get("QuestProgress",player+".json"))) {
            QuestEngine.DB.readLoadedProgressFromNBT(PlayerProgressJson.readRecord(reader,player).progress(),true);
        }
        assert loaded.isComplete(player) && loaded.getCompletionInfo(player).getBoolean("claimed");
        assert !loaded.isComplete(other);
        System.out.println("PASS detection, consume, auto-claim, crafting, hunt and BQ reload into fresh instance");
        // Ordinary reads remain scoped to one UUID. Check masked content and token invalidation.
        next.setProperty(betterquesting.api.properties.NativeProps.VISIBILITY,betterquesting.api.enums.EnumQuestVisibility.HIDDEN);
        next.setProperty(betterquesting.api.properties.NativeProps.NAME,"do-not-leak");
        var hidden=QuestView.detail(linked.questNum,player);
        assert !hidden.toString().contains("do-not-leak") && !hidden.has("tasks") && !hidden.has("stamp");
        assert !QuestView.stamp(quest,player).equals(QuestView.stamp(quest,other));
        String token=QuestView.stamp(quest,player);
        QuestView.invalidate(player);
        assert !token.equals(QuestView.stamp(quest,player));
        quest.setProperty(betterquesting.api.properties.NativeProps.REPEAT_TIME,0);
        quest.setProperty(betterquesting.api.properties.NativeProps.AUTO_CLAIM,false);
        var previous=quest.getCompletionInfo(player);
        previous.setLong("timestamp",1);
        previous.setBoolean("rewardForfeited", true);
        process.invoke(run,new QuestEvents());
        assert QuestEngine.state(quest,player).equals("forfeited");
        previous.removeTag("rewardForfeited");
        process.invoke(run,new QuestEvents());
        assert QuestEngine.state(quest,player).equals("active") && !consume.isComplete(player);
        assert !QuestEngine.claimable(quest,player);
        System.out.println("PASS hidden, actor isolation, stale stamp, forfeiture and repeat reset");
        var params=new com.google.gson.JsonObject();
        params.addProperty("id",second.toString());
        try {QuestEngine.request(null,null,"fixture",params,"quest.detail"); throw new AssertionError("anonymous read");}
        catch(ServerActions.ActionProblem e){ assert e.status==403; }
        var line=betterquesting.questing.QuestLineDatabase.INSTANCE.createNew(zero);
        line.setProperty(betterquesting.api.properties.NativeProps.NAME,"Example");
        var layout=line.createNew(second);
        layout.setPosition(-36,54);layout.setSize(36,48);
        betterquesting.questing.QuestLineDatabase.INSTANCE.put(zero,line);
        params.addProperty("line",zero.toString());
        var projected=QuestEngine.request(null,player,"fixture",params,"quest.map");
        var pos=projected.getAsJsonArray("nodes").get(0).getAsJsonObject();
        assert pos.get("x").getAsInt()==-36 && pos.get("h").getAsInt()==48;
        assert QuestEngine.request(null,player,"fixture",params,"quest.detail").getAsJsonArray("tasks").size()==2;
        assert QuestEngine.request(null,player,"fixture",params,"quest.lines").getAsJsonArray("lines").size()>=2;
        System.out.println("PASS native layout, lines, details and anonymous read denial");
        var party=(List<UUID>)members.get(run);
        party.add(other);
        QuestProgress.merge(hunt,other,0,false);
        var nextKill=QuestEvents.begin();
        QuestEvents.victory(player,enemy);
        QuestEvents.end();
        process.invoke(run,nextKill);
        assert hunt.getUsersProgress(other)==1 && hunt.getUsersProgress(player)==2;
        party.remove(other);
        // BQ server and HTTP writes execute on one queue. Race two arrivals against the same quest.
        var race=new betterquesting.questing.QuestInstance();
        UUID raceId = new UUID(0,999);
        QuestEngine.DB.put(raceId,race);
        NBTTagCompound unclaimed=new NBTTagCompound();
        unclaimed.setBoolean("claimed",false);
        unclaimed.setLong("timestamp",1);
        race.setCompletionInfo(player,unclaimed);
        race.getRewards().add(0,fixed);
        var serial=java.util.concurrent.Executors.newSingleThreadExecutor();
        var clients=java.util.concurrent.Executors.newFixedThreadPool(2);
        int priorCount=inventory.mainInventory[0].stackSize;
        try {
            java.util.concurrent.Callable<Integer> send=()->serial.submit(()->{
                var raceRun = (QuestEngine)runCtor.newInstance(null,player,"fixture");
                h.set(raceRun,handle);
                ((List<UUID>)members.get(raceRun)).add(player);
                try { claim.invoke(raceRun,raceId,race,in); return 1; }
                catch(java.lang.reflect.InvocationTargetException e) {
                    if(e.getCause() instanceof ServerActions.ActionProblem p && p.status==409)return 0;
                    throw e;
                }
            }).get();
            var replies=clients.invokeAll(List.of(send,send));
            assert replies.get(0).get()+replies.get(1).get()==1;
            assert inventory.mainInventory[0].stackSize==priorCount+1;
        } finally {serial.shutdownNow(); clients.shutdownNow();}
        System.out.println("PASS party deltas and two concurrent requests on a serial executor");
        // No client-supplied progress. Five actual wild deaths, each with a detached backpack
        // and a single-use server evidence object. This is an independent BQ definition.
        var pork=new net.minecraft.item.Item();
        register.invoke(registry,503,"minecraft:porkchop",pork,new BitSet());
        var pigTask=new bq_standard.tasks.TaskHunt();
        pigTask.required=5; pigTask.idName="Pig";pigTask.ignoreNBT=true;pigTask.damageType="";
        var pigQuest=new betterquesting.questing.QuestInstance();
        pigQuest.getTasks().add(0,pigTask);
        QuestEngine.DB.put(UUID.randomUUID(),pigQuest);
        Ranch pasture=new Ranch();
        var rng=new Random(42);
        var empty=new com.google.gson.JsonObject();
        empty.addProperty("slot",35);empty.addProperty("expectedFrom","empty");
        var goods=new RanchGoods(new BackpackTxn(null,handle),empty);
        var wrong=new com.google.gson.JsonObject();
        wrong.addProperty("slot",35);
        wrong.addProperty("expectedFrom","stale");
        try {new RanchGoods(new BackpackTxn(null,handle),wrong).strike(); throw new AssertionError();}
        catch(Ranch.Failure stale){assert stale.getMessage().contains("变化");}
        var fullBag=new BackpackTxn(null,handle);
        for (int index=0; index<36; index++) fullBag.slots[index]=new ItemStack(item,64,0);
        try {new RanchGoods(fullBag,empty).receive("porkchop",2,0); throw new AssertionError();}
        catch(Ranch.Failure full){assert full.getMessage().contains("背包");}
        pasture.act("scout",Ranch.Species.PIG,0,goods,rng);
        for(int t=0;t<32000;t++)pasture.tick(rng);
        assert pasture.count(false,Ranch.Species.PIG,true)>=5;
        var invalid=QuestEvents.begin();
        QuestEvents.hunted(player,pasture.find(1));
        QuestEvents.end();
        assert !invalid.committed("ranch.strike") && invalid.killType(player)==null;
        for(int n=1;n<=5;n++){
            var tx=new BackpackTxn(null,handle);
            goods=new RanchGoods(tx,empty);
            for(int t=0;t<40;t++)pasture.tick(rng);
            pasture.act("track",null,n,goods,rng);
            for(int step=0;pasture.target!=0 && step<120;step++){
                while(pasture.ticks<pasture.readyAt)pasture.tick(rng);
                pasture.act(pasture.fright>=2?"wait":pasture.distance>0?"sneak":"strike",null,n,goods,rng);
            }
            assert pasture.victory!=null && pasture.victory.id==n && goods.changed;
            tx.commit();
            var proof=QuestEvents.begin();
            QuestEvents.hunted(player,pasture.victory);
            QuestEvents.end();
            assert proof.killType(other)==null && proof.committed("ranch.strike");
            process.invoke(run,proof);
            process.invoke(run,proof);
            assert pigTask.getUsersProgress(player)==n;
        }
        assert pigQuest.isComplete(player) && !pigQuest.isComplete(other);
        assert Arrays.stream(inventory.mainInventory).anyMatch(s->s!=null && s.getItem()==pork && s.stackSize>=5);
        System.out.println("PASS five active pig hunts, real backpack credit and BQ objective, single-use proofs");
        for(int i=0;i<3798;i++){
            var locked=new betterquesting.questing.QuestInstance();
            locked.getTasks().add(0,new bq_standard.tasks.TaskCheckbox());
            locked.setRequirements(List.of(new UUID(7,i-1L)));
            QuestEngine.DB.put(new UUID(7,i),locked);
        }
        long start=System.nanoTime();
        for(int i=0;i<10;i++) process.invoke(run,new QuestEvents());
        System.out.println("Synthetic 3798 extra quests, mean ms/action="+(System.nanoTime()-start)/10000000d);
        HoneyTank tank=new HoneyTank();
        register.invoke(registry,502,"minecraft:fixture_honey",tank,new BitSet());
        ItemStack[] onlyTank=new ItemStack[36];
        onlyTank[0]=new ItemStack(tank,1,0);
        var fill = new BackpackTxn(null,handle);
        System.arraycopy(onlyTank,0,fill.slots,0,36);
        fill.quest(0,0,"fixture",false);
        PlayerInventoryAccess.finishQuest(null,handle);
        var fluid=new bq_standard.tasks.TaskFluid();
        fluid.consume=true;
        fluid.requiredFluids.add(new FluidStack(tank.honey,1000));
        // Every request owns a fresh time budget, including after the synthetic benchmark.
        run=(QuestEngine)runCtor.newInstance(null,player,"fixture");
        h.set(run,handle);
        ((List<UUID>)members.get(run)).add(player);
        submission.invoke(run,second,fluid,true);
        assert fluid.isComplete(player) && inventory.mainInventory[0].getItemDamage()==1;
        new BackpackTxn(null,handle).quest(0,0,"interrupted",false);
        try {new BackpackTxn(null,handle).quest(0,0,"duplicate",false);throw new AssertionError();}
        catch(ServerActions.ActionProblem e){assert e.status==409;}
        System.out.println("PASS 1000 mB drain, container return and interrupted transaction barrier");
        QuestTextCheck.check(player);
        System.out.println("PASS rules, XP, committed event matrix, BQ v3 disk round trip: "+Files.readString(file));
    }
}
