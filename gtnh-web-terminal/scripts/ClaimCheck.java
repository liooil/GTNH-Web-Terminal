package dev.liooil.gtnhwebterminal;

import java.util.*;
import com.google.gson.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.*;
import net.minecraftforge.common.ForgeChunkManager;

public class ClaimCheck {
    static final UUID owner = UUID.randomUUID();
    static final MinecraftServer server = new MinecraftServer();
    static final WorldServer w = server.worldServers[0];
    static JsonObject snapshot() {
        JsonObject out = new JsonObject();
        PlotClaims.describe(w,owner,out);
        return out;
    }
    static JsonObject action(String type, int x, String stamp) {
        JsonObject in = new JsonObject();
        in.addProperty("type","plot."+type); in.addProperty("cx",x); in.addProperty("cz",0);
        in.addProperty("stamp",stamp);
        return in;
    }
    static void apply(JsonObject in, boolean success) throws Exception {
        try {
            PlotClaims.run(server,in,owner,"fixture");
            assert success : in;
        } catch (ServerActions.ActionProblem ex) { assert !success : in; }
    }
    static String stamp() {
        return snapshot().getAsJsonArray("claims").get(0).getAsJsonObject().get("stamp").getAsString();
    }
    public static void main(String[] args) throws Exception {
        WorldServer prefs = new WorldServer();
        assert GuidePreferences.read(prefs,owner).isEmpty() && prefs.saved == null;
        try { GuidePreferences.save(prefs,owner,"wild:2"); throw new AssertionError(); }
        catch (ServerActions.ActionProblem expected) { assert prefs.saved == null; }
        GuidePreferences.save(prefs,owner,"wild:0");
        NBTTagCompound serialized = new NBTTagCompound();
        prefs.saved.writeToNBT(serialized);
        prefs.saved = new GuidePreferences("roundtrip");
        prefs.saved.readFromNBT(serialized);
        assert GuidePreferences.read(prefs,owner).equals("wild:0");
        assert GuidePreferences.read(prefs,UUID.randomUUID()).isEmpty();
        assert GuidePreferences.read(w,owner).isEmpty();
        assert prefs.loads == 0 && prefs.tickets.isEmpty();
        WorkshopTickets.install();
        for(int i=0;i<1300;i++) PlotClaims.tick(server);
        assert !PlotClaims.claimed(server,owner) && w.tickets.isEmpty() && w.loads==0 && PlatformSite.checked==0;
        NativeClaims.conflict=true;
        apply(action("claim",1,""),false);
        assert w.tickets.isEmpty() && PlatformSite.checked==0;
        NativeClaims.conflict=false;
        ForgeChunkManager.fail=true;
        apply(action("claim",1,""),false);
        ForgeChunkManager.fail=false;
        PlatformSite.free=false;
        apply(action("claim",1,""),false);
        assert w.tickets.isEmpty() && snapshot().get("starterAvailable").getAsBoolean();
        PlatformSite.free=true;
        apply(action("claim",1,""),true);
        apply(action("claim",1,""),false);
        assert PlotClaims.owns(w,owner,1,0) && !PlotClaims.owns(w,UUID.randomUUID(),1,0);
        assert !PlotClaims.owns(w,owner,2,0);
        for(int i=0;i<1301;i++)PlotClaims.tick(server);
        assert w.tickets.size()==1;
        apply(action("reserve",3,""),false);
        apply(action("reserve",2,""),true);
        assert w.tickets.size()==2 && !PlotClaims.owns(w,owner,2,0);
        assert PlotClaims.permits(w,owner,2,0,false);
        String old=stamp();
        apply(action("pause",1,old),true);
        apply(action("resume",1,old),false);
        assert !PlotClaims.owns(w,owner,1,0) && w.tickets.size()==1;
        apply(action("resume",1,stamp()),true);
        NBTTagCompound saved=new NBTTagCompound(); w.saved.writeToNBT(saved);
        PlotClaims.stop();
        assert w.tickets.isEmpty();
        assert new WorkshopTickets().ticketsLoaded(List.of(new ForgeChunkManager.Ticket()),w,1).isEmpty();
        w.saved=new PlotClaims("reload"); w.saved.readFromNBT(saved);
        PlotClaims.tick(server);
        assert w.tickets.size()==2 && PlotClaims.owns(w,owner,1,0);
        apply(action("release",1,stamp()),true);
        assert !PlotClaims.owns(w,owner,1,0) && w.tickets.size()==1;
        NativeClaims.conflict=true;
        PlotClaims.tick(server);
        assert w.tickets.isEmpty() && !PlotClaims.claimed(server,owner);
        NativeClaims.conflict=false;
        for(int i=0;i<201;i++) PlotClaims.tick(server);
        assert w.tickets.isEmpty();
        apply(action("resume",2,stamp()),true);
        var p=new ChunkCoordIntPair(2,0);
        var external=new ForgeChunkManager.Ticket();
        w.tickets.put(p,external);
        PlotClaims.tick(server);
        assert !PlotClaims.claimed(server,owner) && w.tickets.size()==1 && w.tickets.containsEntry(p,external);
        PlotClaims.stop();
        assert w.tickets.remove(p,external);
        NBTTagList rows=new NBTTagList();
        for(int x=1;x<=2;x++){
            NBTTagCompound row=new NBTTagCompound();
            row.setInteger("X",x);row.setInteger("Z",0);
            row.setLong("Most",owner.getMostSignificantBits());row.setLong("Least",owner.getLeastSignificantBits());
            rows.appendTag(row);
        }
        NBTTagCompound v1=new NBTTagCompound();v1.setInteger("Version",1);v1.setTag("Plots",rows);
        w.saved=new PlotClaims("v1");w.saved.readFromNBT(v1);
        PlotClaims.tick(server);
        assert w.tickets.isEmpty() && !PlotClaims.claimed(server,owner);
        assert snapshot().getAsJsonArray("claims").size()==2 && !snapshot().get("starterAvailable").getAsBoolean();
        apply(action("confirm",1,stamp()),true);
        assert w.tickets.size()==1 && PlotClaims.owns(w,owner,1,0) && !PlotClaims.owns(w,owner,2,0);
        NBTTagCompound v2=new NBTTagCompound();w.saved.writeToNBT(v2);
        assert v2.getInteger("Version")==2 && v2.getTagList("Plots",10).tagCount()==2;
        PlotClaims.stop();
        System.out.println("PASS real ledger + stub tickets: 1301 ticks, failures, scoped expansion, replay, restart, release, SU exclusion, two legacy claims");
    }
}
class NativeClaims {
    static boolean conflict; static int probes;
    static boolean clear(ChunkCoordIntPair pos){probes++;return !conflict;}
}
class PlatformSite {
    static final int RADIUS=3;
    static boolean free=true;
    static int checked;
    int cx,cz;
    Object floor, dummy;
    PlatformSite chunk=this;
    Object getBlock(int x,int y,int z){return null;}
    static boolean center(WorldServer w,int x,int z){return x==((w.spawn.posX+8)>>4)&&z==((w.spawn.posZ+8)>>4);}
    static boolean inZone(WorldServer w,int x,int z){return Math.abs((long)x-((w.spawn.posX+8)>>4))<=3&&Math.abs((long)z-((w.spawn.posZ+8)>>4))<=3;}
    static PlatformSite at(WorldServer w,int x,int z){checked++; PlatformSite s=new PlatformSite();s.cx=x;s.cz=z;return s;}
    boolean starterSpace(WorldServer w){return free;}
}
class PlatformBuild {
    static int starts;
    static void starter(WorldServer w,UUID id,PlatformSite s)throws ServerActions.ActionProblem{starts++;PlotClaims.commit(w,id,s,null);}
}
class PlatformPlan {
    static final int Y=200;
    static final PlatformPlan STARTER=new PlatformPlan();
    Object floor;
    static String floorKey(Object o){return "grass";}
}
class PlatformPayment {static int payments;void commit(){payments++;}}
class Config {static boolean allowProgression=true,allowPlatformBuild=true;static int maxWorkshopChunks=4;}
class ServerActions {
    static class ActionProblem extends Exception {ActionProblem(int code,String msg){super(msg);}}
    static String requireString(JsonObject o,String k){return o.get(k).getAsString();}
    static int requireInt(JsonObject o,String k){return o.get(k).getAsInt();}
}
class PlayerInventoryAccess {
    boolean exists=true;
    static PlayerInventoryAccess open(MinecraftServer s,UUID id,String name){return new PlayerInventoryAccess();}
}
class SnapshotCollector {static Object loadedChunk(WorldServer w,int x,int z){return w.loads>0 ? w : null;}}
class GtnhWebTerminal {
    static final Object instance=new Object();
    static final GtnhWebTerminal LOG=new GtnhWebTerminal();
    void error(String s, Throwable... causes){throw new AssertionError(s);}
}
