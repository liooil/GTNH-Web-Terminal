package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import java.util.*;
import java.nio.file.Path;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

public class RanchCheck {
    static final MinecraftServer server = new MinecraftServer();
    static final UUID user = UUID.randomUUID();
    static int revision;
    static JsonObject call(String op, long id, String region) throws Exception {
        JsonObject in=new JsonObject();
        in.addProperty("revision",revision);
        in.addProperty("cx",2);
        in.addProperty("cz",3);
        in.addProperty("id",id);
        in.addProperty("region",region);
        if (!region.isEmpty() && op.startsWith("garden.")) in.addProperty("crop",region);
        in.addProperty("stamp","ok");
        JsonObject out=RanchService.run(server,in,user,"fixture",op);
        revision=out.get("revision").getAsInt();
        if (out.has("animals")) for (com.google.gson.JsonElement animal:out.getAsJsonArray("animals"))
            assert !animal.getAsJsonObject().has("seed");
        return out;
    }
    static JsonObject status() throws Exception {return call("status",0,"");}
    static void act(String op,long id) throws Exception {call(op,id,"");}
    static void denied(String op,long id) throws Exception {
        try {act(op,id);throw new AssertionError(op);}
        catch(ActionProblem expected){assert expected.status==409:expected;}
    }
    static void tick(int n) throws Exception {
        for(int i=0;i<n;i++) RanchService.tick(server);
        status();
    }
    static Ranch read() throws Exception {return new RanchStore(Path.of("."),user).data;}
    static void capture(int id) throws Exception {
        tick(40); act("track",id); act("bait",id); tick(20); act("capture",id);
    }
    static void supply() throws Exception {
        if(status().get("food").getAsInt()<=84)act("feed",0);
        if(status().get("water").getAsInt()<=72)act("water",0);
    }
    public static void main(String[] args) throws Exception {
        assert !status().get("bound").getAsBoolean();
        assert read()==null;
        act("settle",0);
        for(Ranch.Species s:Ranch.Species.values())call("scout",0,s.name());
        assert read().animals.size()==16;
        try {call("scout",0,"PIG");throw new AssertionError();}catch(ActionProblem correct){}
        act("build",0);
        assert BackpackTxn.debits==4;
        var guide=RanchService.summary(server.worldServers[0],user);
        assert guide.get("running").getAsBoolean() && guide.get("pen").getAsBoolean();
        assert guide.get("beds").getAsInt()==0 && guide.get("stock").getAsInt()==0;
        assert RanchService.summary(server.worldServers[0],UUID.randomUUID()).entrySet().isEmpty();
        capture(1); capture(2);
        assert read().stock()==2 && read().count(false,Ranch.Species.PIG,false)==2;
        denied("breed",1);
        supply();
        act("breed",1);
        assert read().stock()==3 && read().find(17).parent==1;
        denied("breed",1);
        tick(6000);
        int age=status().getAsJsonArray("animals").get(16).getAsJsonObject().get("age").getAsInt();
        assert age>0 && age<Ranch.GROW;
        tick(1200);
        assert age==status().getAsJsonArray("animals").get(16).getAsJsonObject().get("age").getAsInt();
        for(int i=0;i<6;i++)act("feed",0);
        for(int i=0;i<3;i++)act("water",0);
        tick(24000);
        act("separate",17); assert read().find(17).adult() && read().find(17).separate;
        act("butcher",17);
        assert read().stock()==2 && BackpackTxn.items.get("porkchop")>0 && QuestEvents.kills==0;
        denied("butcher",17);
        capture(5);supply();denied("milk",5);
        tick(2400);act("milk",5);denied("milk",5);
        capture(9);act("shear",9);denied("shear",9);
        supply();tick(3600);act("shear",9);
        assert BackpackTxn.items.get("wool")>=2;
        capture(13);capture(14);
        for(int i=0;i<6;i++)act("feed",0);
        for(int i=0;i<2;i++)supply();
        tick(12000);act("incubate",0);act("collect",0);
        assert BackpackTxn.items.get("egg")>=1;
        supply();supply();supply();
        tick(6000);act("separate",13);
        assert read().count(true,Ranch.Species.CHICKEN,false)==3;
        tick(40); act("track",3);act("sneak",3);denied("sneak",3);
        tick(20);act("sneak",3);tick(20);
        RanchGoods.damage=1;
        act("strike",3);
        tick(20);act("sneak",3);
        assert read().target==0 && read().find(3).hp==9 && QuestEvents.kills==0;
        tick(40);act("track",3);act("bait",3);tick(20);
        RanchGoods.damage=0;denied("strike",3);
        RanchGoods.damage=15;RanchGoods.full=true;
        denied("strike",3);
        assert read().find(3).hp==9 && QuestEvents.kills==0;
        int rolled=RanchGoods.rolled;
        RanchService.stop(); tick(20);
        assert read().target==3;
        RanchGoods.full=false;
        int before=revision;
        BackpackTxn.stale=true;denied("strike",3);BackpackTxn.stale=false;
        assert QuestEvents.kills==0 && read().target==3;
        act("strike",3);
        assert read().find(3)==null && QuestEvents.kills==1 && RanchGoods.rolled==rolled;
        revision=before;denied("strike",3);status();denied("strike",3);
        assert QuestEvents.kills==1;
        long t=read().ticks;
        PlotClaims.running=false; tick(5000);denied("feed",0);
        PlotClaims.running=true; SnapshotCollector.loaded=false; tick(5000);
        assert !RanchService.summary(server.worldServers[0],user).get("running").getAsBoolean();
        SnapshotCollector.loaded=true; assert status().get("ticks").getAsLong()==t;
        PlotClaims.claim=UUID.randomUUID();tick(5000);
        assert !RanchService.summary(server.worldServers[0],user).get("running").getAsBoolean();
        assert !status().get("bound").getAsBoolean();
        act("settle",0);
        assert read().ticks==t && read().find(3)==null;
        assert new RanchStore(Path.of("."),UUID.randomUUID()).data==null;
        RanchService.stop();
        RanchStore store=new RanchStore(Path.of("."),user);
        var a=store.edit(revision);var b=store.edit(revision);
        store.commit(a,null);
        try{store.commit(b,null);throw new AssertionError();}catch(ActionProblem ok){}
        try{store.commit(store.edit(a.revision),()->{throw new ActionProblem(500,"unknown");});throw new AssertionError();}
        catch(ActionProblem ok){assert store.blocked;}
        try{read();throw new AssertionError();}catch(java.io.IOException expected){}
        System.out.println("PASS four species, care, maturation, birth, milk, shear, hatch, escape, full bag, stale, death once, reload, ticket loss, rebind, journal");
    }
}
class ServerActions {
    static class ActionProblem extends Exception {final int status;ActionProblem(int s,String msg){super(msg);status=s;}}
    static int requireInt(JsonObject j,String k){return j.get(k).getAsInt();}
    static String requireString(JsonObject j,String k){return j.get(k).getAsString();}
}
class PlotClaims {
    static UUID claim=UUID.randomUUID();
    static boolean running=true;
    interface Callback {void visit(UUID owner,UUID claim,int x,int z);}
    static void running(WorldServer w,Callback fn){if(running)fn.visit(RanchCheck.user,claim,2,3);}
    static UUID runningId(WorldServer w,UUID u,int x,int z){return running && u.equals(RanchCheck.user) && x==2 && z==3 ? claim:null;}
    static void verifyStamp(WorldServer w,UUID owner,int x,int z,String token){assert token.equals("ok");}
}
class SnapshotCollector {static boolean loaded=true;static Chunk loadedChunk(WorldServer w,int x,int z){return loaded?new Chunk():null;}}
class PlatformPlan {static int Y=200;}
class SpiderHunt {static boolean blocksMining(UUID u){return false;}}
class HandMining {static boolean busy(UUID u){return false;}}
class PlayerInventoryAccess {
    static class Handle { HuntVitals vitals(){return new HuntVitals();} }
    static Handle open(MinecraftServer s,UUID id,String name){return new Handle();}
}
class HuntVitals {int health=20;boolean invulnerable;}
class BackpackTxn {
    static int debits;
    static boolean stale;
    static final Map<String,Integer> items=new HashMap<>();
    final Map<String,Integer> add=new HashMap<>();
    int debit;
    BackpackTxn(MinecraftServer s,PlayerInventoryAccess.Handle h){}
    void commit() throws ActionProblem {
        if(stale)throw new ActionProblem(409,"changed");
        debits+=debit;
        add.forEach((k,v)->items.merge(k,v,Integer::sum));
    }
}
class RanchGoods implements Ranch.Goods {
    static float damage;
    static int rolled;
    static boolean full;
    boolean changed;
    BackpackTxn bag;
    String products(){return "";}
    RanchGoods(BackpackTxn bag,JsonObject request){this.bag=bag;}
    public void spend(String k,int n){bag.debit+=n;changed=true;}
    public void receive(String k,int n,int meta)throws Ranch.Failure{
        rolled=n;
        if(full)throw new Ranch.Failure("full");
        bag.add.put(k,n);changed=true;
    }
    public float strike(){changed=true;return damage;}
}
class QuestEvents {
    static int kills;
    static void hunted(UUID u,Ranch.Animal a){assert !a.penned && a.hp==0 && a.id==3;kills++;}
}
class GtnhWebTerminal {
    static final GtnhWebTerminal LOG=new GtnhWebTerminal();
    void error(String message,Object... args){throw new AssertionError(message);}
}
