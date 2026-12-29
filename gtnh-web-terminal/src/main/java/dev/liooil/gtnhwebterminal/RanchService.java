package dev.liooil.gtnhwebterminal;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import com.google.gson.JsonObject;
import net.minecraft.init.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Main-thread adapter. Only already loaded, authorized workshop chunks can advance a pasture. */
final class RanchService {
    private static final Map<UUID,RanchStore> stores = new HashMap<>();
    private static final Set<UUID> errors = new HashSet<>();
    private static final Random random = new Random();

    private static RanchStore store(WorldServer world, UUID user) {
        if (errors.contains(user)) return null;
        if (!stores.containsKey(user)) {
            try {
                stores.put(user, new RanchStore(world.getSaveHandler().getWorldDirectory().toPath(), user));
            } catch (IOException | RuntimeException error) {
                errors.add(user);
                GtnhWebTerminal.LOG.error("Cannot open ranch for {}", user, error);
            }
        }
        return stores.get(user);
    }

    private static void save(RanchStore store) {
        try { store.checkpoint(); }
        catch (IOException | RuntimeException e) {
            store.blocked = true;
            GtnhWebTerminal.LOG.error("Cannot checkpoint ranch {}", store.owner, e);
        }
    }

    static void stop() {
        for (RanchStore store : stores.values()) save(store);
        stores.clear();
        errors.clear();
    }

    static void tick(MinecraftServer server) {
        WorldServer world = server.worldServers[0];
        PlotClaims.running(world, (user, claim, x, z) -> {
            RanchStore store = store(world,user);
            if (store == null || store.blocked || store.data == null) return;
            Ranch ranch = store.data;
            if (!claim.equals(ranch.claim) || ranch.cx != x || ranch.cz != z) return;
            Chunk chunk = SnapshotCollector.loadedChunk(world,x,z);
            if (chunk == null) return;
            if (ranch.ticks % 20 == 0)
                ranch.grass = chunk.getBlock(7,PlatformPlan.Y - 1,7) == Blocks.grass;
            if ((ranch.ticks + 1) % 20 == 0)
                ranch.garden.light = Math.max(chunk.getSavedLightValue(net.minecraft.world.EnumSkyBlock.Block,7,PlatformPlan.Y,7),
                    chunk.getSavedLightValue(net.minecraft.world.EnumSkyBlock.Sky,7,PlatformPlan.Y,7) - world.skylightSubtracted);
            ranch.tick(random);
            if (ranch.ticks % 1200 == 0) save(store);
        });
    }

    // Only inspect the owner's existing model. Never open a store, tick or load chunks here.
    static JsonObject summary(WorldServer world, UUID user) {
        JsonObject info = new JsonObject();
        RanchStore store = stores.get(user);
        if (errors.contains(user) || (store != null && store.blocked)) {
            info.addProperty("unavailable", true);
            return info;
        }
        if (store == null || store.data == null) return info;
        Ranch a = store.data;
        boolean running = a.claim.equals(PlotClaims.runningId(world,user,a.cx,a.cz))
            && SnapshotCollector.loadedChunk(world, a.cx, a.cz) != null;
        info.addProperty("running", running);
        if (!running) return info;
        info.addProperty("pen", a.pen);
        info.addProperty("stock", a.stock());
        info.addProperty("fed", a.fed());
        info.addProperty("tracking", a.target != 0);
        info.addProperty("trail", a.expedition.current != null);
        Garden g = a.garden;
        info.addProperty("light", g.light);
        info.addProperty("water", g.water);
        info.addProperty("survey", g.trip != null);
        int beds = 0, planted = 0, ripe = 0, dry = 0;
        for (Garden.Bed b : g.beds) {
            if (b == null) continue;
            beds++;
            if (b.crop == null) continue;
            planted++;
            if (b.growth >= b.crop.seconds) ripe++;
            else if (b.moisture == 0) dry++;
        }
        info.addProperty("beds", beds);
        info.addProperty("planted", planted);
        info.addProperty("ripe", ripe);
        info.addProperty("dry", dry);
        return info;
    }

    static boolean tracking(WorldServer w, UUID user) {
        RanchStore store = stores.get(user);
        Ranch a = store == null ? null : store.data;
        return a != null && !store.blocked && a.target != 0 && a.claim.equals(PlotClaims.runningId(w,user,a.cx,a.cz));
    }

    static JsonObject run(MinecraftServer server, JsonObject in, UUID user, String name, String op) throws ActionProblem {
        WorldServer world = server.worldServers[0];
        RanchStore store = store(world,user);
        if (store == null || store.blocked) throw new ActionProblem(503,"牧场存档待核对，暂停结算");
        Ranch previous = store.data;
        boolean bound = previous != null && previous.claim.equals(PlotClaims.runningId(world,user,previous.cx,previous.cz));
        if ("status".equals(op)) return view(previous,bound);
        int cx = ServerActions.requireInt(in,"cx"), cz = ServerActions.requireInt(in,"cz");
        PlotClaims.verifyStamp(world,user,cx,cz,ServerActions.requireString(in,"stamp"));
        UUID claim = PlotClaims.runningId(world,user,cx,cz);
        if (claim == null || SnapshotCollector.loadedChunk(world,cx,cz) == null)
            throw new ActionProblem(409,"需要本人已建成且运行中的工坊");
        Ranch next = store.edit(ServerActions.requireInt(in,"revision"));
        try {
            if ("settle".equals(op)) {
                Ranch.require(!bound, "已有运行中的牧场");
                next.claim = claim;
                next.cx = cx;
                next.cz = cz;
                next.note = previous == null ? next.note : "已迁入，畜群、追踪和供给原样保留。";
                store.commit(next,null);
            } else {
                Ranch.require(bound && claim.equals(next.claim), "请先绑定或恢复牧场");
                boolean leave = "leave".equals(op);
                if (!leave && (SpiderHunt.blocksMining(user) || HandMining.busy(user)))
                    throw new Ranch.Failure("请先结束冒险或松开采集");
                PlayerInventoryAccess.Handle handle = PlayerInventoryAccess.open(server,user,name);
                BackpackTxn bag = new BackpackTxn(server,handle);
                if (!leave) {
                    HuntVitals v = handle.vitals();
                    Ranch.require(v.health > 0 && !v.invulnerable, "需要可行动的生存角色");
                }
                RanchGoods goods = new RanchGoods(bag,in);
                Ranch.Species kind = null;
                if ("scout".equals(op)) {
                    try { kind = Ranch.Species.valueOf(ServerActions.requireString(in,"region")); }
                    catch (IllegalArgumentException bad) { throw new Ranch.Failure("未知生境"); }
                }
                int id = in.has("id") ? ServerActions.requireInt(in,"id") : 0;
                if (op.startsWith("trail.")) {
                    Ranch.require(next.target==0 && next.garden.trip==null,"请先结束追踪或田埂采集");
                    next.expedition.act(op.substring(6),id,next.ticks,goods);
                    next.expedition.note+=goods.products();
                } else if (op.startsWith("garden.")) {
                    Ranch.require(!op.equals("garden.survey") || next.expedition.current==null,"请先从野外返程");
                    Ranch.require(next.target == 0, "请先结束牧场追踪");
                    Garden.Crop crop=null;
                    if (in.has("crop")) {
                        try { crop=Garden.Crop.valueOf(ServerActions.requireString(in,"crop")); }
                        catch (IllegalArgumentException invalid) { throw new Ranch.Failure("未知作物"); }
                    }
                    next.garden.act(op.substring(7),crop,id,next.ticks,goods);
                    next.garden.note += goods.products();
                } else {
                    next.act(op,kind,id,goods,random);
                    next.note += goods.products();
                }
                if (!claim.equals(PlotClaims.runningId(world,user,cx,cz))) throw new Ranch.Failure("地块已变化");
                store.commit(next,goods.changed ? bag::commit : null);
                if (next.victory != null) QuestEvents.hunted(user,next.victory);
            }
            return view(next,true);
        } catch (Ranch.Failure bad) {
            throw new ActionProblem(409,bad.getMessage());
        } catch (IOException error) {
            store.blocked = true;
            GtnhWebTerminal.LOG.error("Unconfirmed ranch action for {}",user,error);
            throw new ActionProblem(503,"牧场写入未确认，请核对背包与记录，勿重复操作");
        }
    }

    private static JsonObject view(Ranch ranch, boolean bound) {
        JsonObject out = new JsonObject();
        out.addProperty("bound",bound);
        out.addProperty("revision",ranch == null ? 0 : ranch.revision);
        if (ranch == null) return out;
        out.addProperty("cx",ranch.cx);
        out.addProperty("cz",ranch.cz);
        if (!bound) return out;
        out = RanchStore.JSON.toJsonTree(ranch).getAsJsonObject();
        out.remove("layers");
        JsonObject trail=out.getAsJsonObject("expedition");
        trail.remove("patches");
        trail.add("routes",ranch.expedition.routes(ranch.ticks));
        trail.addProperty("site",ranch.expedition.current==null?-1:ranch.expedition.current.ordinal());
        out.remove("owner");
        out.remove("claim");
        for (com.google.gson.JsonElement row : out.getAsJsonArray("animals")) row.getAsJsonObject().remove("seed");
        out.addProperty("bound",true);
        com.google.gson.JsonArray crops = new com.google.gson.JsonArray();
        for (Garden.Crop c:Garden.Crop.values()) {
            JsonObject row = new JsonObject();
            row.addProperty("key",c.name());
            row.addProperty("plant",c.plant());
            row.addProperty("label",c.label);
            row.addProperty("seconds",c.seconds);
            row.addProperty("perennial",c.tree() || c.bush());
            row.addProperty("root",c.root());
            crops.add(row);
        }
        out.add("crops",crops);
        out.addProperty("fed",ranch.fed());
        out.addProperty("capacity",Ranch.CAP);
        return out;
    }
}
