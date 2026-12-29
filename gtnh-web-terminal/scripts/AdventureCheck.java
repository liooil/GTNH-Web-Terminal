package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonObject;
import java.util.*;
import java.nio.file.*;
import net.minecraft.entity.monster.*;
import net.minecraft.item.*;
import net.minecraft.nbt.*;
import net.minecraft.world.biome.BiomeGenBase;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** No game client or world. Isolated registry, data-only handles and temp-file journal. */
public final class AdventureCheck {
    static final QuestLiveCheck.Routing server = new QuestLiveCheck.Routing();
    static final QuestLiveCheck.Data player = new QuestLiveCheck.Data();
    static final UUID id = player.id;
    static final ItemStack[] slots = player.inventory.mainInventory;

    static JsonObject call(JsonObject in) throws Exception {
        return SpiderHunt.run(server,in,id,"fixture");
    }
    static JsonObject status() throws Exception {
        var in = new JsonObject();
        in.addProperty("type","hunt.status");
        return call(in);
    }
    static JsonObject move(String key) throws Exception {
        var in=new JsonObject();
        in.addProperty("type","hunt."+key);
        in.addProperty("token",status().get("token").getAsString());
        return in;
    }
    static void refuse(JsonObject in) throws Exception {
        try { call(in); throw new AssertionError("Invalid move accepted: "+in); }
        catch(ActionProblem expected) { assert expected.status==409 : expected; }
    }
    static void waitTicks(int count) { for(int i=0;i<count;i++) SpiderHunt.tick(server); }
    static void arm(int slot,int guard)throws Exception{
        var kit=move("arm");
        kit.addProperty("weapon",slot);
        kit.addProperty("shield",guard);
        if(slot>=0) kit.addProperty("weaponStamp",SlotStamp.of(slots[slot]));
        if(guard>=0) kit.addProperty("shieldStamp",SlotStamp.of(slots[guard]));
        call(kit);
    }
    static void scout(String name,int route)throws Exception{
        BiomeGenBase.next=AdventureEnemy.named(name).entityClass;
        var in=move("start");in.addProperty("route",route);
        call(in);
        assert status().get("enemy").getAsString().equals(name);
        assert SpiderHunt.blocksMining(id);
        refuse(in);
    }
    static Battle duel(String kind,int route)throws Exception{
        Battle b=new Battle();
        b.scout(route,AdventureEnemy.named(kind),42);
        b.engage(false);
        return b;
    }
    static void tactics()throws Exception{
        Battle web=duel("spider",0);
        assert web.intent().equals("扑缠");
        web.resolve("close",0,1,20);
        assert web.pinned && web.distance==1;
        web.tick(false);assert web.cooldown==10;
        for(int i=0;i<10;i++)web.tick(true);
        try{web.resolve("back",0,1,20);throw new AssertionError();}
        catch(ActionProblem expected){assert web.pinned;}
        assert web.resolve("guard",0,1,20) && !web.pinned;
        Battle archer=duel("skeleton",1);
        assert !archer.resolve("arm",0,1,40) && archer.charged;
        for(int i=0;i<10;i++)archer.tick(true);
        assert archer.resolve("eat",0,1,40) && archer.recovery==20 && archer.cooldown==32;
        Battle blink=duel("enderman",2);
        blink.resolve("guard",0,1,20);assert blink.distance==1;
        Battle rush=duel("pigzombie",2);
        rush.resolve("guard",0,1,20);assert rush.distance==2 && rush.defense()==2;
        Battle fire=duel("ghast",2);
        fire.resolve("close",0,1,60);
        for(int i=0;i<10;i++)fire.tick(true);
        assert fire.resolve("guard",0,1,60) && fire.recovery==40;
        assert SpiderHunt.reduced(5,10)==3;
        for(String name:List.of("spider","zombie","enderman","ghast","pigzombie","skeleton")){
            var b=duel(name, name.equals("spider")?0:2);
            for(int i=0;i<128;i++){
                b.seed=i;
                int[] a=b.quantities();
                assert a.length==b.drops().length && Arrays.equals(b.quantities(),a);
                for(int n:a)assert n>=0 && n<=2;
            }
        }
    }
    public static void main(String[] args)throws Exception{
        tactics();
        var bow=WorkshopCheck.add("bow",new ItemBow());
        var arrow=WorkshopCheck.add("arrow",new Item());
        WorkshopCheck.add("string",new Item());
        WorkshopCheck.add("spider_eye",new Item());
        var spear=WorkshopCheck.add("battlegear2:spear.wood",new ItemSword(Item.ToolMaterial.WOOD));
        var sword=WorkshopCheck.add("fixture:sword",new ItemSword(Item.ToolMaterial.WOOD));
        var shield=WorkshopCheck.add("battlegear2:shield.wood",new Item().setMaxDamage(40));
        var leather=WorkshopCheck.add("fixture:armor",new ItemArmor(ItemArmor.ArmorMaterial.CLOTH,0,1));
        ItemStack[] testArmor={null,null,new ItemStack(leather),null};
        assert HuntGear.armor(testArmor)==3;
        HuntGear.wearArmor(testArmor,4);
        assert testArmor[2].getItemDamage()==1;
        slots[9]=new ItemStack(spear);
        slots[10]=new ItemStack(sword);
        slots[11]=new ItemStack(shield);
        slots[12]=new ItemStack(bow);
        server.manager.playerEntityList.add(player);
        slots[14]=new ItemStack(sword,1,40);
        slots[15]=new ItemStack(sword,1,42);
        var repair=move("repair");
        repair.addProperty("slot",14);
        repair.addProperty("stamp",SlotStamp.of(slots[14]));
        repair.addProperty("second",15);
        repair.addProperty("secondStamp",SlotStamp.of(slots[15]));
        slots[15].setItemDamage(41);
        refuse(repair);
        slots[15].setItemDamage(42);
        slots[15].setTagCompound(new NBTTagCompound());
        assert !HuntGear.repairable(slots[15]);
        slots[15].setTagCompound(null);
        call(repair);
        assert slots[15]==null && slots[14].getItemDamage()==Math.max(0,82-sword.getMaxDamage()-sword.getMaxDamage()*5/100);
        refuse(repair);
        System.out.println("PASS patched MC two-stack repair, stale second slot, tagged exclusion, replay");
        scout("zombie",0);
        player.using=true;
        try { call(move("eat")); throw new AssertionError(); }
        catch(ActionProblem expected){ assert expected.status==409 && expected.getMessage().contains("正在使用物品"); }
        player.using=false;
        call(move("flee"));
        assert !SpiderHunt.blocksMining(id);
        waitTicks(40);
        scout("spider",0);
        arm(9,-1);
        call(move("engage"));
        var req=move("attack");
        player.inventory.armorInventory[2]=testArmor[2];
        refuse(req);
        player.inventory.armorInventory[2]=null;
        player.hp=16;
        refuse(req);
        req=move("attack");
        player.inventory.currentItem=4;
        player.dimension=-1;
        call(req);
        assert slots[9].getItemDamage()==1 && status().get("pinned").getAsBoolean();
        refuse(req);
        refuse(move("guard"));
        PlotClaims.active=false;
        waitTicks(50);
        assert status().get("cooldown").getAsInt()==10;
        PlotClaims.active=true;
        waitTicks(10);
        SpiderHunt.reset(server);
        assert status().get("pinned").getAsBoolean() && status().get("spiderHealth").getAsFloat()==11;
        slots[9].setItemDamage(3);
        refuse(move("attack"));
        arm(10,11);
        assert slots[11].getItemDamage()==1 && player.hp==15;
        waitTicks(10);
        req=move("attack");
        player.isDead=true;
        refuse(req);
        player.isDead=false;
        assert slots[10].getItemDamage()==0;
        player.hp=0;
        refuse(move("attack"));
        assert player.hp==0;
        call(move("flee"));
        waitTicks(80);
        player.hp=20;
        scout("skeleton",1);
        arm(12,-1);
        call(move("engage"));
        refuse(move("draw"));
        slots[8]=new ItemStack(arrow);
        call(move("draw"));
        assert status().get("drawn").getAsBoolean();
        waitTicks(10);
        call(move("attack"));
        assert slots[8]==null && slots[12].getItemDamage()==1 && player.hp==18;
        call(move("flee"));
        waitTicks(80);
        scout("zombie",0);
        arm(-1,-1);
        call(move("ambush"));
        call(move("guard"));
        waitTicks(10);
        player.hp=0.5F;
        assert call(move("attack")).get("state").getAsString().equals("defeat");
        assert player.hp==0.5F && !SpiderHunt.blocksMining(id);
        waitTicks(160);
        player.hp=20;
        scout("spider",0);
        arm(10,-1);
        call(move("ambush"));
        // Fix only the private RNG seed for a non-empty two-stack bundle.
        SpiderHunt.reset(server);
        var disk=new BattleStore(Path.of("."),id);
        while(Arrays.stream(disk.data.quantities()).min().getAsInt()==0) disk.data.seed++;
        disk.checkpoint();
        for(int i=0;i<36;i++) if(slots[i]==null)slots[i]=new ItemStack(arrow,64);
        slots[0]=null;
        for(int i=0;i<3;i++){call(move("attack"));waitTicks(10);}
        var proof=QuestEvents.begin();
        req=move("attack");
        call(req);
        assert proof.killType(id)==EntitySpider.class && proof.killSource().equals("player");
        assert proof.take() && !proof.take() && slots[0]==null;
        QuestEvents.end();
        refuse(req);
        assert status().get("pendingLoot").getAsBoolean();
        SpiderHunt.reset(server);
        refuse(move("collect"));
        slots[1]=null;
        req=move("collect");
        var receipt=QuestEvents.begin();
        call(req);
        assert slots[0]!=null && slots[1]!=null && receipt.killType(id)==null;
        QuestEvents.end();
        refuse(req);
        var old=move("arm");
        old.addProperty("weapon",-1);old.addProperty("shield",-1);
        var root=new NBTTagCompound();
        root.setTag("Inventory",player.inventory.writeToNBT(new NBTTagList()));
        root.setFloat("HealF",9);
        player.getFoodStats().writeNBT(root);
        Files.createDirectories(Path.of("playerdata"));
        try(var out=Files.newOutputStream(Path.of("playerdata",id+".dat"))){CompressedStreamTools.writeCompressed(root,out);}
        server.manager.playerEntityList.clear();
        refuse(old);
        assert status().get("health").getAsFloat()==9;
        assert !status().get("pendingLoot").getAsBoolean();
        waitTicks(10);
        scout("spider",0);
        call(move("engage"));
        call(move("guard"));
        assert !status().get("pinned").getAsBoolean();
        var token=move("guard");
        waitTicks(10);
        call(token);
        assert status().get("health").getAsFloat()==8;
        waitTicks(80);
        assert status().get("health").getAsFloat()==9;
        var journal=new BattleStore(Path.of("."),id);
        try{journal.commit(journal.data,journal.edit(),()->{throw new ActionProblem(500,"uncertain");});throw new AssertionError();}
        catch(ActionProblem expected){assert journal.blocked;}
        try{new BattleStore(Path.of("."),id);throw new AssertionError();}
        catch(java.io.IOException expected){}
        System.out.println("PASS six intents, scout, switch, spear, shield, bow, death, defeat, stale HP, pause, restart, loot, replay, disconnect, pending");
    }
}

final class PlotClaims {
    static boolean active=true;
    static boolean claimed(net.minecraft.server.MinecraftServer server, UUID id){return active;}
}
