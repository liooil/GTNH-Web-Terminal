package dev.liooil.gtnhwebterminal;

import java.nio.file.*;
import java.util.UUID;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.item.*;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

public class MiningActions {
    static final MinecraftServer server=new MinecraftServer();
    static final UUID owner=UUID.randomUUID();
    static JsonObject call(String type, Object... fields) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("type","mine."+type);
        for(int i=0; i<fields.length; i+=2) body.addProperty(fields[i].toString(),fields[i+1].toString());
        return HandMining.run(server,body,owner,"offline");
    }
    static void reject(int status,String type,Object... fields) throws Exception {
        try {call(type,fields);throw new AssertionError("unexpected success: "+type);}
        catch(ActionProblem ex){assert ex.status==status:ex;}
    }
    static void ticks(int n){for(int i=0;i<n;i++) HandMining.tick(server);}
    static String start(String face,int revision) throws Exception {
        return call("start","seq",0,"resource","dig","region",1,"revision",revision,"face",face,"level",1,
            "toolSlot",0,"toolStamp","stamp").get("id").getAsString();
    }
    static JsonObject beat(String id,int seq) throws Exception {
        ticks(6);
        return call("heartbeat","id",id,"seq",seq);
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory(Paths.get("."),"actions");
        server.worldServers[0].dir=root.toFile();
        MiningStore disk=new MiningStore(root,owner);
        for(String key:new String[]{"log","clay","reeds"}) reject(409,"start","resource",key);
        for(String key:new String[]{"gravel","sand","dirt"}){
            String id=call("start","resource",key).get("id").getAsString();
            call("stop","id",id);
        }
        reject(409,"start","resource","water");
        reject(409,"start","resource","cobblestone");
        call("explore","latest",0);
        reject(409,"explore","latest",0);
        MiningRegion r=disk.read(1);
        r.exposedMouth=false;
        r.shaft=new String[]{"-","Iron"};
        r.seams.clear();
        r.seams.put(1,new String[]{"Iron","-"});
        r.left.clear();
        r.deposit("out:Iron",1);
        r.deposit("clay",1);
        r.remaining=3;
        r.revision++;
        disk.commit(r,()->{});
        reject(409,"start","resource","dig","region",1,"revision",1,"seq",0,"face","along","level",1);
        reject(409,"start","resource","dig","region",1,"revision",1,"seq",0,"face","down");
        BackpackTxn.tool=new ItemStack(new Item("minecraft:stone_pickaxe"),1,0);
        reject(409,"start","resource","dig","region",1,"revision",1,"seq",0,"face","out:Iron",
            "toolSlot",0,"toolStamp","stamp");
        String id=start("down",1);
        reject(409,"start","resource","sand");
        reject(409,"remove","region",1,"revision",1);
        call("stop","id","wrong");
        ticks(10);
        assert call("heartbeat","id",id,"seq",1).get("progress").getAsInt()==6;
        reject(409,"heartbeat","id",id,"seq",1);
        reject(409,"heartbeat","id",id,"seq",3);
        call("stop","id",id);
        ticks(6);
        reject(404,"heartbeat","id",id,"seq",2);
        assert disk.read(1).depth==0;
        id=start("down",1);
        ticks(20);
        reject(404,"heartbeat","id",id,"seq",1);
        id=start("down",1);
        SpiderHunt.busy=true;
        reject(409,"heartbeat","id",id,"seq",1);
        SpiderHunt.busy=false;
        id=start("down",1);
        BackpackTxn.full=true;
        beat(id,1);
        ticks(6);
        reject(409,"heartbeat","id",id,"seq",2);
        assert BackpackTxn.paid==0 && BackpackTxn.tool.damage==0 && disk.read(1).depth==0;
        BackpackTxn.full=false;
        id=start("down",1);
        beat(id,1);
        assert beat(id,2).get("completed").getAsInt()==1;
        assert disk.read(1).depth==1 && BackpackTxn.paid==1;
        assert call("read","region",1).getAsJsonArray("path").size()==1;
        call("stop","id",id);
        reject(409,"start","resource","dig","region",1,"revision",1,"seq",0,"face","down");
        BackpackTxn.tool.item.grade=1;
        id=start("along",2);
        beat(id,1);
        beat(id,2);
        call("stop","id",id);
        assert disk.read(1).layer(1).equals("-") && disk.read(1).remaining==2;
        var before=call("read","region",1).getAsJsonArray("outcrops");
        assert before.size()==1 && before.get(0).getAsJsonObject().get("count").getAsInt()==1;
        var face=before.get(0).getAsJsonObject().get("key").getAsString();
        assert face.equals("out:Iron");
        id=start(face,3);
        reject(409,"start","resource","dig","region",1,"revision",3,"seq",0,"face","down");
        beat(id,1);
        var exhausted=beat(id,2);
        assert exhausted.get("done").getAsBoolean() && exhausted.get("collected").getAsInt()>0;
        assert exhausted.getAsJsonObject("region").getAsJsonArray("outcrops").size()==0;
        assert call("read","region",1).getAsJsonArray("outcrops").size()==0;
        reject(409,"start","resource","dig","region",1,"revision",4,"seq",0,"face",face);
        assert BackpackTxn.tool==null && BackpackTxn.paid==3 && disk.read(1).remaining==1;
        reject(404,"heartbeat","id",id,"seq",3);
        BackpackTxn.tool=new ItemStack(new Item("minecraft:iron_pickaxe"),1,0);
        BackpackTxn.tool.item.grade=1;
        id=start("down",4);
        beat(id,1);
        assert beat(id,2).get("reason").getAsString().contains("已采尽");
        HandMining.reset();
        assert call("read","region",1).get("exhausted").getAsBoolean();
        id=call("start","resource","clay","region",1,"revision",5,"seq",0).get("id").getAsString();
        beat(id,1);beat(id,2);
        assert beat(id,3).get("collected").getAsInt()==4;
        reject(409,"start","resource","clay","region",1,"revision",6,"seq",0);
        call("remove","region",1,"revision",6);
        reject(404,"read","region",1);
        reject(409,"remove","region",1,"revision",6);
        assert BackpackTxn.paid==8;
        System.out.println("actions passed");
    }
}
