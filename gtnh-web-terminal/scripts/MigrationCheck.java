package dev.liooil.gtnhwebterminal;

import com.google.gson.JsonObject;
import java.nio.file.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;

/** Runs with only the copied NBT files in the foundations scratch directory. */
public final class MigrationCheck {
    static NBTTagCompound read(String name) throws Exception {
        try(var in=Files.newInputStream(Path.of(name))) {return CompressedStreamTools.readCompressed(in);}
    }
    static PlotClaims parse(NBTTagCompound n) {
        var ledger=new PlotClaims("gtnhwebterminal_plots");
        ledger.readFromNBT(n);
        return ledger;
    }
    static NBTTagCompound serialize(PlotClaims p) {
        var tag=new NBTTagCompound();p.writeToNBT(tag);return tag;
    }
    static void bad(NBTTagCompound source,java.util.function.Consumer<NBTTagCompound> edit) {
        var broken=(NBTTagCompound)source.copy();
        edit.accept(broken);
        var sentinel=new NBTTagCompound();sentinel.setInteger("Version",99);
        try {parse(broken).writeToNBT(sentinel);throw new AssertionError("accepted "+broken.func_150296_c());}
        catch(IllegalStateException expected){assert sentinel.getInteger("Version")==99&&!sentinel.hasKey("Plots");}
    }
    static NBTTagCompound first(NBTTagCompound n){return n.getTagList("Plots",10).getCompoundTagAt(0);}
    static UUID owner(NBTTagCompound n){return new UUID(n.getLong("Most"),n.getLong("Least"));}
    static void idle(MinecraftServer server,NBTTagCompound source) {
        WorldServer w=server.worldServers[0];
        PlotClaims.stop();w.saved=parse(source);
        for(int i=0;i<1301;i++){
            PlotClaims.tick(server);
            PlotClaims.running(w,(u,id,x,z)->{throw new AssertionError("scheduled legacy");});
        }
        var rows=source.getTagList("Plots",10);
        for(int i=0;i<2;i++){
            var in=rows.getCompoundTagAt(i);
            var view=new JsonObject();
            PlotClaims.describe(w,owner(in),view);
            assert !view.get("starterAvailable").getAsBoolean()&&!view.get("claimed").getAsBoolean();
            assert view.getAsJsonArray("claims").size()==1;
            var c=view.getAsJsonArray("claims").get(0).getAsJsonObject();
            assert c.get("legacy").getAsBoolean()&&c.get("built").getAsBoolean();
            assert !c.get("requested").getAsBoolean()&&!c.get("active").getAsBoolean();
            assert c.get("cx").getAsInt()==in.getInteger("X")&&c.get("cz").getAsInt()==in.getInteger("Z");
        }
        assert !w.saved.isDirty()&&w.loads==0&&w.tickets.isEmpty()&&PlatformSite.checked==0;
        assert NativeClaims.probes==0&&PlatformBuild.starts==0&&PlatformPayment.payments==0;
    }
    public static void main(String[] args)throws Exception{
        var server=new MinecraftServer();
        var w=server.worldServers[0];
        var level=read("level.dat").getCompoundTag("Data");
        assert level.hasKey("SpawnX",3)&&level.hasKey("SpawnZ",3);
        w.spawn=new net.minecraft.util.ChunkCoordinates(level.getInteger("SpawnX"),64,level.getInteger("SpawnZ"));
        System.out.println("spawn center "+((w.spawn.posX+8)>>4)+","+((w.spawn.posZ+8)>>4));
        WorkshopTickets.install();
        var old=read("plots.dat").getCompoundTag("data");
        var rows=old.getTagList("Plots",10);
        assert old.getInteger("Version")==1&&rows.tagCount()==2;
        idle(server,old);
        var v2=serialize((PlotClaims)w.saved);
        assert v2.getInteger("Version")==2&&v2.getTagList("Redeemed",8).tagCount()==2;
        var wrapper=new NBTTagCompound();wrapper.setTag("data",v2);
        try(var out=Files.newOutputStream(Path.of("v2.dat"),StandardOpenOption.CREATE_NEW)){
            CompressedStreamTools.writeCompressed(wrapper,out);
        }
        var copy=read("v2.dat").getCompoundTag("data");
        idle(server,copy);
        var again=serialize((PlotClaims)w.saved);
        assert again.getTag("Plots").equals(v2.getTag("Plots"));
        for(int i=0;i<2;i++){
            var from=rows.getCompoundTagAt(i);
            var to=again.getTagList("Plots",10).getCompoundTagAt(i);
            assert owner(from).equals(owner(to));
            int x=from.getInteger("X"),z=from.getInteger("Z");
            assert x==to.getInteger("X")&&z==to.getInteger("Z");
            assert PlatformSite.inZone(w,x,z)&&!PlatformSite.center(w,x,z);
            assert to.getString("Source").equals("Terminal")&&to.getInteger("Dim")==0;
            System.out.println("PASS owner preserved at "+x+","+z+" inactive built reserved");
        }
        bad(old,n->n.setInteger("Version",3));
        bad(old,n->first(n).removeTag("Most"));
        bad(old,n->n.getTagList("Plots",10).appendTag(first(n)));
        bad(copy,n->first(n).setString("Source","SU"));
        bad(copy,n->first(n).setString("Id","???"));
        bad(copy,n->n.removeTag("Redeemed"));
        bad(copy,n->first(n).removeTag("Created"));
        bad(copy,n->first(n).setBoolean("Requested",true));
        bad(copy,n->first(n).setByte("Built",(byte)2));
        bad(copy,n->first(n).setLong("Revision",-1));
        bad(old,n->first(n).setInteger("Dim",1));
        bad(old,n->n.setLong("Version",4294967297L));
        System.out.println("PASS compressed v1->v2->reload, 1301 idle ticks each, no native/fee/build/load, malformed refused");
    }
}
