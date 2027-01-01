package dev.liooil.gtnhwebterminal;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** One ledger per save. Batch 1 deliberately supports only personal overworld workshops. */
public final class PlotClaims extends WorldSavedData {
    private static final String KEY = "gtnhwebterminal_plots";
    private final Map<ChunkCoordIntPair, Claim> plots = new LinkedHashMap<>();
    private final Set<UUID> redeemed = new HashSet<>();
    private boolean valid;
    private static PlotClaims current;
    private static WorldServer scope;
    private static long ticks;

    static final class Claim {
        final UUID owner;
        final UUID id;
        final long created;
        boolean legacy, built, requested;
        long revision;
        String issue = "";

        Claim(UUID owner, UUID id, long created) {
            this.owner = owner;
            this.id = id;
            this.created = created;
        }

        String token() { return id + "/" + revision; }

        boolean accepts(UUID user, String stamp) {
            return owner.equals(user) && token().equals(stamp);
        }

        boolean active(boolean nativeClear, boolean ticket) {
            return !legacy && requested && nativeClear && ticket;
        }
    }

    public PlotClaims(String key) { super(key); }

    private static boolean flag(NBTTagCompound n, String key) {
        return n.hasKey(key, 1) && (n.getByte(key) == 0 || n.getByte(key) == 1);
    }

    private static UUID identifier(String text) {
        UUID value = UUID.fromString(text);
        if (!value.toString().equalsIgnoreCase(text)) throw new IllegalArgumentException("Invalid claim ID");
        return value;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        valid = false;
        plots.clear();
        redeemed.clear();
        int version = tag.getInteger("Version");
        // Only accept the two layouts emitted by the writers. Never collapse a future
        // dimension or silently discard reservation metadata on the next save.
        if (!tag.hasKey("Version", 3) || (version != 1 && version != 2) || !tag.hasKey("Plots", 9)
            || tag.func_150296_c().size() != (version == 1 ? 2 : 3)) return;
        NBTTagList rows = tag.getTagList("Plots", 10);
        if (rows.tagCount() != ((NBTTagList) tag.getTag("Plots")).tagCount()) return;
        Set<UUID> ids = new HashSet<>();
        try {
            if (version == 2) {
                if (!tag.hasKey("Redeemed", 9)) return;
                NBTTagList used = tag.getTagList("Redeemed", 8);
                if (used.tagCount() != ((NBTTagList) tag.getTag("Redeemed")).tagCount()) return;
                for (int i = 0; i < used.tagCount(); i++)
                    if (!redeemed.add(identifier(used.getStringTagAt(i)))) return;
            }
            for (int i = 0; i < rows.tagCount(); i++) {
                NBTTagCompound row = rows.getCompoundTagAt(i);
                if (!row.hasKey("X",3) || !row.hasKey("Z",3) || !row.hasKey("Most",4) || !row.hasKey("Least",4)) return;
                ChunkCoordIntPair pos = new ChunkCoordIntPair(row.getInteger("X"), row.getInteger("Z"));
                UUID owner = new UUID(row.getLong("Most"), row.getLong("Least"));
                boolean old = version == 1;
                if (row.func_150296_c().size() != (old ? 4 : 12)) return;
                if (!old && (!"Terminal".equals(row.getString("Source")) || !row.hasKey("Dim",3)
                    || row.getInteger("Dim") != 0 || !flag(row,"Legacy") || !flag(row,"Requested")
                    || !flag(row,"Built") || !row.hasKey("Revision",4) || row.getLong("Revision") < 0
                    || !row.hasKey("Created",4) || row.getLong("Created") < 0
                    || (row.getBoolean("Legacy") && (row.getBoolean("Requested") || !row.getBoolean("Built"))))) return;
                Claim c = new Claim(owner, old ? UUID.randomUUID() : identifier(row.getString("Id")),
                    row.getLong("Created"));
                c.legacy = old || row.getBoolean("Legacy");
                c.built = old || row.getBoolean("Built");
                c.requested = !c.legacy && row.getBoolean("Requested");
                c.revision = row.getLong("Revision");
                if (!ids.add(c.id) || plots.put(pos,c) != null) return;
                if (c.built) redeemed.add(owner);
            }
        } catch (IllegalArgumentException badId) { return; }
        valid = true;
    }

    @Override public void writeToNBT(NBTTagCompound tag) {
        if (!valid) throw new IllegalStateException("Invalid workshop ledger");
        NBTTagList rows = new NBTTagList(), used = new NBTTagList();
        for (Map.Entry<ChunkCoordIntPair, Claim> entry : plots.entrySet()) {
            Claim c = entry.getValue();
            NBTTagCompound row = new NBTTagCompound();
            row.setInteger("X",entry.getKey().chunkXPos);
            row.setInteger("Z",entry.getKey().chunkZPos);
            row.setLong("Most",c.owner.getMostSignificantBits());
            row.setLong("Least",c.owner.getLeastSignificantBits());
            row.setInteger("Dim",0);
            row.setString("Source","Terminal");
            row.setString("Id",c.id.toString());
            row.setLong("Created",c.created);
            row.setLong("Revision",c.revision);
            row.setBoolean("Legacy",c.legacy);
            row.setBoolean("Built",c.built);
            row.setBoolean("Requested",c.requested);
            rows.appendTag(row);
        }
        for (UUID id : redeemed) used.appendTag(new net.minecraft.nbt.NBTTagString(id.toString()));
        tag.setInteger("Version",2);
        tag.setTag("Plots",rows);
        tag.setTag("Redeemed",used);
    }

    private static PlotClaims ledger(WorldServer world) {
        if (!Config.allowProgression || world == null || world.provider.dimensionId != 0 || world.mapStorage == null) return null;
        if (world == scope) return current;
        stop();
        scope = world;
        PlotClaims data = (PlotClaims) world.mapStorage.loadData(PlotClaims.class, KEY);
        if (data == null) {
            java.io.File existing = world.getSaveHandler().getMapFileFromName(KEY);
            if (existing != null && existing.exists()) return null;
            data = new PlotClaims(KEY);
            data.valid = true;
            world.mapStorage.setData(KEY, data);
        }
        if (data.valid) current = data;
        else GtnhWebTerminal.LOG.error("Invalid workshop ledger; refusing to replace existing claims");
        return current;
    }

    private static WorldServer overworld(MinecraftServer server) {
        return server.worldServers == null || server.worldServers.length == 0 ? null : server.worldServers[0];
    }

    static void stop() {
        try { WorkshopTickets.stop(); }
        finally { discard(); }
    }

    static void discard() {
        WorkshopTickets.discard();
        current = null;
        scope = null;
        ticks = 0;
    }

    static void tick(MinecraftServer server) {
        WorldServer world = overworld(server);
        PlotClaims data = ledger(world); // switching ledgers clears all previous ticket state
        WorkshopTickets.checkServer(server);
        // Keep saved requests intact while SU starts. Losing authority later still revokes them.
        if (data == null || (ticks == 0 && WorkshopTickets.waiting())) return;
        // SU processes queued claims at START. Never force from callbacks or saved ticket data.
        ticks++;
        if (data.plots.isEmpty()) return;
        int remainingLoads = 2; // Bound startup work even after a full workshop restart.
        for (Map.Entry<ChunkCoordIntPair, Claim> e : data.plots.entrySet()) {
            Claim c = e.getValue();
            if (!c.requested || c.legacy) continue;
            ChunkCoordIntPair pos = e.getKey();
            if (!eligible(world,pos) || !WorkshopTickets.clear(pos) || WorkshopTickets.conflict(world,c.id,pos)) {
                WorkshopTickets.release(c.id);
                // Losing authority requires an explicit resume, even after a native unclaim.
                c.requested = false;
                c.revision++;
                data.markDirty();
                c.issue = "位置、领地或加载冲突，请核实后恢复";
            } else if (remainingLoads > 0 && !WorkshopTickets.holds(world,c.id,pos)
                && (c.issue.isEmpty() || ticks % 100 == 0)) {
                remainingLoads--;
                c.issue = WorkshopTickets.start(world,c.id,pos) ? "" : "未取得独立加载票，请检查额度或其他加载器";
            }
        }
    }

    private static boolean eligible(WorldServer w, ChunkCoordIntPair p) {
        return PlatformSite.inZone(w,p.chunkXPos,p.chunkZPos) && !PlatformSite.center(w,p.chunkXPos,p.chunkZPos);
    }

    private static boolean active(WorldServer w, ChunkCoordIntPair p, Claim c) {
        return c != null && c.requested && eligible(w,p)
            && c.active(WorkshopTickets.clear(p), WorkshopTickets.holds(w,c.id,p));
    }

    static boolean claimed(MinecraftServer server, UUID uuid) {
        WorldServer w = overworld(server);
        PlotClaims data = ledger(w);
        if (data != null) for (Map.Entry<ChunkCoordIntPair, Claim> e : data.plots.entrySet())
            if (e.getValue().owner.equals(uuid) && active(w,e.getKey(),e.getValue())) return true;
        return false;
    }

    static boolean owns(WorldServer world, UUID uuid, int cx, int cz) {
        PlotClaims data = ledger(world);
        ChunkCoordIntPair p = new ChunkCoordIntPair(cx,cz);
        Claim c = data == null ? null : data.plots.get(p);
        return c != null && c.built && c.owner.equals(uuid) && active(world,p,c);
    }

    interface Running { void visit(UUID owner, UUID claim, int cx, int cz); }

    static void running(WorldServer w, Running visitor) {
        PlotClaims data = ledger(w);
        if (data == null) return;
        for (Map.Entry<ChunkCoordIntPair,Claim> e : data.plots.entrySet()) {
            Claim c = e.getValue();
            ChunkCoordIntPair p = e.getKey();
            if (c.built && active(w,p,c)) visitor.visit(c.owner,c.id,p.chunkXPos,p.chunkZPos);
        }
    }

    static UUID runningId(WorldServer w, UUID owner, int x, int z) {
        if (!owns(w,owner,x,z)) return null;
        return current.plots.get(new ChunkCoordIntPair(x,z)).id;
    }

    static boolean hasBench(WorldServer world, UUID uuid) {
        PlotClaims data = ledger(world);
        if (data == null) return false;
        for (ChunkCoordIntPair pos : data.plots.keySet()) {
            int cx = pos.chunkXPos, cz = pos.chunkZPos;
            if (!owns(world, uuid, cx, cz)) continue;
            PlatformSite site = PlatformSite.at(world, cx, cz);
            if (site == null || site.floor == null) continue;
            for (int x = 1; x < 15; x++) for (int z = 1; z < 15; z++) {
                if (site.chunk.getBlock(x, PlatformPlan.Y, z) == Blocks.crafting_table) return true;
            }
        }
        return false;
    }

    static void verifyStamp(WorldServer world, UUID uuid, int cx, int cz, String stamp) throws ActionProblem {
        PlotClaims data = ledger(world);
        Claim c = data == null ? null : data.plots.get(new ChunkCoordIntPair(cx, cz));
        if (c == null || !c.accepts(uuid,stamp)) throw new ActionProblem(409,"申领已变化，请重新报价");
    }

    static boolean permits(WorldServer world, UUID uuid, int cx, int cz, boolean upgrade) {
        PlotClaims data = ledger(world);
        ChunkCoordIntPair p = new ChunkCoordIntPair(cx,cz);
        Claim c = data == null ? null : data.plots.get(p);
        return c != null && c.owner.equals(uuid) && c.built == upgrade && active(world,p,c);
    }

    static void commit(WorldServer world, UUID uuid, PlatformSite site, PlatformPayment payment) throws ActionProblem {
        if (!permits(world,uuid,site.cx,site.cz,false)) throw new ActionProblem(409,"申领已变化");
        Claim c = current.plots.get(new ChunkCoordIntPair(site.cx,site.cz));
        if (payment != null) payment.commit();
        else if (!current.redeemed.add(uuid)) throw new ActionProblem(409,"免费权益已使用");
        c.built = true;
        c.revision++;
        current.markDirty();
    }

    private boolean candidate(WorldServer w, UUID owner, ChunkCoordIntPair pos) {
        if (!eligible(w,pos) || plots.containsKey(pos)) return false;
        boolean any = false;
        int count = 0;
        for (Map.Entry<ChunkCoordIntPair,Claim> e : plots.entrySet()) {
            if (!e.getValue().owner.equals(owner)) continue;
            count++;
            ChunkCoordIntPair near = e.getKey();
            if (e.getValue().built && active(w,near,e.getValue())
                && Math.abs(near.chunkXPos-pos.chunkXPos)+Math.abs(near.chunkZPos-pos.chunkZPos)==1) any=true;
        }
        return count == 0 || (Config.allowPlatformBuild && count < Config.maxWorkshopChunks && any);
    }

    static void describe(WorldServer w, UUID uuid, JsonObject root) {
        PlotClaims data = ledger(w);
        JsonArray claims = new JsonArray(), offers = new JsonArray();
        root.add("claims",claims);
        root.add("plotOffers",offers);
        root.addProperty("claimed",false);
        if (data == null || uuid == null) return;
        boolean free = !data.redeemed.contains(uuid);
        root.addProperty("starterAvailable",free);
        for (Map.Entry<ChunkCoordIntPair,Claim> e : data.plots.entrySet()) {
            Claim c = e.getValue();
            if (!c.owner.equals(uuid)) continue;
            ChunkCoordIntPair pos = e.getKey();
            JsonObject row = coords(pos);
            boolean running = active(w,pos,c);
            row.addProperty("active",running);
            row.addProperty("built",c.built);
            row.addProperty("legacy",c.legacy);
            row.addProperty("requested",c.requested);
            row.addProperty("stamp",c.token());
            row.addProperty("created",c.created);
            row.addProperty("source","Terminal");
            row.addProperty("issue",c.requested && WorkshopTickets.waiting() ? "等待本世界的领地数据" : c.issue);
            claims.add(row);
            if (running) root.addProperty("claimed",true);
        }
        ChunkCoordinates spawn = w.getSpawnPoint();
        int radius = PlatformSite.RADIUS;
        for (int dx=-radius;dx<=radius;dx++) for (int dz=-radius;dz<=radius;dz++) {
            ChunkCoordIntPair p = new ChunkCoordIntPair(((spawn.posX+8)>>4)+dx, ((spawn.posZ+8)>>4)+dz);
            if (data.candidate(w,uuid,p)) offers.add(coords(p));
        }
    }

    private static JsonObject coords(ChunkCoordIntPair p) {
        JsonObject row = new JsonObject();
        row.addProperty("dim",0);
        row.addProperty("cx",p.chunkXPos);
        row.addProperty("cz",p.chunkZPos);
        return row;
    }

    static JsonObject run(MinecraftServer server, JsonObject request, UUID owner, String name) throws ActionProblem {
        WorldServer world = overworld(server);
        PlotClaims data = ledger(world);
        if (data == null || owner == null) throw new ActionProblem(503,"领地台账不可用");
        String type = ServerActions.requireString(request,"type");
        ChunkCoordIntPair pos = new ChunkCoordIntPair(ServerActions.requireInt(request,"cx"),
            ServerActions.requireInt(request,"cz"));
        JsonObject result = coords(pos);
        Claim c = data.plots.get(pos);
        if ("plot.claim".equals(type) || "plot.reserve".equals(type)) {
            if (!PlayerInventoryAccess.open(server,owner,name).exists) throw new ActionProblem(409,"请先建立背包");
            boolean starter = "plot.claim".equals(type);
            if (starter == data.redeemed.contains(owner) || (!starter && !Config.allowPlatformBuild)
                || !data.candidate(world,owner,pos) || !WorkshopTickets.clear(pos))
                throw new ActionProblem(409,"候选地不可用、已有原生申领或权益已变化");
            c = new Claim(owner,UUID.randomUUID(),System.currentTimeMillis());
            data.plots.put(pos,c);
            boolean committed = false;
            try {
                c.requested = true;
                if (!WorkshopTickets.start(world,c.id,pos)) throw new ActionProblem(409,"无法取得独立加载票");
                PlatformSite site = PlatformSite.at(world,pos.chunkXPos,pos.chunkZPos);
                if (site == null || !site.starterSpace(world))
                    throw new ActionProblem(409,"该位置没有完整净空，请另选区块");
                if (starter) {
                    PlatformBuild.starter(world,owner,site);
                    result.addProperty("floor",PlatformPlan.floorKey(PlatformPlan.STARTER.floor));
                    result.add("cost", new JsonObject());
                }
                committed = true;
                data.markDirty();
                result.addProperty("claimed",true);
            } finally {
                if (!committed) {
                    data.plots.remove(pos);
                    WorkshopTickets.release(c.id);
                }
            }
        } else {
            if (c == null || !c.accepts(owner,ServerActions.requireString(request,"stamp")))
                throw new ActionProblem(409,"申领记录已变化，请刷新");
            switch (type) {
                case "plot.confirm":
                case "plot.resume":
                    if (c.legacy != type.equals("plot.confirm") || !eligible(world,pos) || !WorkshopTickets.clear(pos)
                        || !WorkshopTickets.start(world,c.id,pos))
                        throw new ActionProblem(409,"请核对申领状态、原生领地或加载票");
                    c.legacy = false;
                    c.requested = true;
                    break;
                case "plot.pause":
                case "plot.release":
                    c.requested = false;
                    WorkshopTickets.release(c.id);
                    if (type.equals("plot.release")) data.plots.remove(pos);
                    break;
                default: throw new ActionProblem(400,"未知的申领操作");
            }
            c.revision++;
            c.issue = "";
            data.markDirty();
        }
        return result;
    }
}
