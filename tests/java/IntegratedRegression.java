package dev.liooil.gtnhwebterminal;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraftforge.common.MinecraftForge;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Test-only classpath. No network, game process or save files. */
public final class IntegratedRegression {
    private static void tick(WebTerminalRuntime runtime) {
        TickEvent.ServerTickEvent e = new TickEvent.ServerTickEvent();
        e.phase = TickEvent.Phase.START;
        runtime.onServerTick(e);
        e.phase = TickEvent.Phase.END;
        runtime.onServerTick(e);
    }

    private static void awaitPending(ServerTasks tasks, int count) {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (tasks.pending() != count) {
            if (System.nanoTime() > limit) throw new AssertionError("Missing queued task");
            Thread.yield();
        }
    }

    private static void rejected(Future<?> result, String code) throws Exception {
        try { result.get(1,TimeUnit.SECONDS); throw new AssertionError("unexpected execution"); }
        catch (ExecutionException e) { assert ((ServerTasks.Refused)e.getCause()).code.equals(code); }
    }

    public static void main(String[] args) throws Exception {
        ClientProxy proxy = new ClientProxy();
        Minecraft mc = Minecraft.getMinecraft();
        proxy.preInit(new FMLPreInitializationEvent());
        proxy.init(null);
        proxy.clientTick(null); // menu
        mc.theWorld = new Object();
        proxy.clientTick(null); // remote world, no local server events
        assert HttpApiServer.bound == 0 && proxy.runtime == null && WorkshopTickets.installed == 1;
        FMLServerStartingEvent event = new FMLServerStartingEvent();
        event.server = mc.local = new IntegratedServer();
        proxy.serverStarting(event);
        proxy.serverStarted();
        assert proxy.runtime == null && event.command == null; // disabled by config
        Config.enabled = true;
        HttpApiServer.fail = true;
        proxy.serverStarting(event);
        proxy.serverStarted();
        assert proxy.runtime == null && HttpApiServer.bound == 0 && RuntimeAssets.active == 0;
        HttpApiServer.fail = false;
        ExecutorService workers = Executors.newFixedThreadPool(6);
        AtomicInteger writes = new AtomicInteger();
        String previous = "";
        try {
            for (String world : new String[]{"A","B","A"}) {
                event.server = mc.local = new IntegratedServer();
                proxy.serverStarting(event);
                assert HttpApiServer.bound == 0;
                proxy.serverStarted();
                WebTerminalRuntime rt = proxy.runtime;
                ServerTasks tasks = rt.tasks;
                assert HttpApiServer.bound == 1 && RuntimeAssets.active == 1 && RuntimeAssets.game == mc.mcDataDir;
                assert !tasks.worldRunId.equals(previous) && rt.server() == mc.local;
                previous = tasks.worldRunId;
                tick(rt);
                assert rt.available();
                String stamp = previous+":0";
                Future<?>[] waiting = new Future<?>[4];
                for(int i=0;i<4;i++) waiting[i]=workers.submit(() -> tasks.submit(writes::incrementAndGet,5000,stamp));
                awaitPending(tasks,4);
                mc.currentScreen = mc;
                proxy.clientTick(null);
                for(Future<?> f : waiting) rejected(f,"WORLD_PAUSED");
                mc.paused = true;
                mc.currentScreen = null;
                proxy.clientTick(null);
                assert tasks.status().phase == ServerTasks.Phase.PAUSED && tasks.status().sequence == 1;
                int resets = HandMining.resets;
                mc.paused = false;
                proxy.clientTick(null);
                assert !rt.available();
                tick(rt);
                assert rt.available() && HandMining.resets == resets+1 && Kitchen.clears == HandMining.resets;
                try {tasks.check(stamp); throw new AssertionError();} catch(ServerTasks.Refused e){assert e.code.equals("STALE_ACTION");}
                assert writes.get()==0;
                mc.local.lan=true;
                mc.currentScreen=mc;
                proxy.clientTick(null);
                assert rt.available() && HttpApiServer.bound==1;
                mc.currentScreen=null;
                Future<?> stop = workers.submit(() -> tasks.submit(writes::incrementAndGet,5000,null));
                awaitPending(tasks,1);
                if (!world.equals("B")) proxy.serverStopping(null);
                proxy.serverStopped();
                rejected(stop,"STOPPING");
                assert HttpApiServer.bound==0 && RuntimeAssets.active==0 && proxy.runtime==null;
                assert FMLCommonHandler.instance().count==1 && MinecraftForge.EVENT_BUS.count==0;
            }
            event.server = new MinecraftServer();
            CommonProxy dedicated = new CommonProxy();
            dedicated.serverStarting(event); dedicated.serverStarted();
            assert dedicated.runtime.available() && RuntimeAssets.game==null;
            dedicated.serverStopping(null);
            assert !RecipeBook.ready;
            Config.allowProgression = false;
            dedicated.serverStarting(event); dedicated.serverStarted();
            assert dedicated.runtime.available() && !RecipeBook.ready;
            dedicated.serverStopping(null);
            Config.allowProgression = true;

            ServerTasks q = new ServerTasks(true);
            q.endTick(q.status());
            Future<?> expired = workers.submit(() -> q.submit(writes::incrementAndGet,30,null));
            rejected(expired,"EXPIRED");
            q.drain();
            assert writes.get()==0;
            CountDownLatch running=new CountDownLatch(1), finish=new CountDownLatch(1);
            Future<Integer> active=workers.submit(() -> q.submit(() -> {
                running.countDown(); finish.await(); return writes.incrementAndGet();
            },5000,null));
            awaitPending(q,1);
            Future<?> pending=workers.submit(() -> q.submit(writes::incrementAndGet,5000,null));
            awaitPending(q,2);
            Future<?> drain=workers.submit(q::drain);
            assert running.await(1,TimeUnit.SECONDS);
            q.sample(true); rejected(pending,"WORLD_PAUSED"); finish.countDown();
            assert active.get()==1; drain.get();
            q.sample(false); q.endTick(q.status()); q.drain();
            assert writes.get()==1;
            CountDownLatch entered=new CountDownLatch(1), complete=new CountDownLatch(1);
            Future<Integer> late=workers.submit(() -> q.submit(() -> {
                entered.countDown(); complete.await(); return writes.incrementAndGet();
            },500,null));
            awaitPending(q,1);
            Future<?> draining=workers.submit(q::drain);
            assert entered.await(2,TimeUnit.SECONDS);
            try { late.get(2,TimeUnit.SECONDS); throw new AssertionError("should be unconfirmed"); }
            catch (ExecutionException timeout) { assert timeout.getCause() instanceof TimeoutException; }
            q.sample(true); complete.countDown(); draining.get();
            q.sample(false); q.endTick(q.status()); q.drain();
            assert writes.get()==2 && q.pending()==0;
            q.outsideTickSave();
            ServerTasks.Status old=q.status();
            q.sample(true); q.endTick(old);
            assert q.status().phase==ServerTasks.Phase.PAUSED;
            q.close(); q.sample(false); q.endTick(old);
            assert q.status().phase==ServerTasks.Phase.STOPPING;
            ServerTasks.Actions actions=new ServerTasks.Actions();
            String id="0123456789abcdef0123456789abcdef:";
            actions.accept(id+3); actions.accept(id+1); actions.accept(id+2);
            try {actions.accept(id+1); throw new AssertionError();} catch(ServerTasks.Refused expected){}
            actions.accept(id+100);
            try {actions.accept(id+2); throw new AssertionError();} catch(ServerTasks.Refused expected){}
            System.out.println("PASS remote, disabled, failed bind, A/B/A, LAN, dedicated, queued/active/expired, replay");
        } finally { workers.shutdownNow(); }
    }
}

class Config {
    static boolean enabled, allowProgression=true;
    static String microsoftClientId="";
    static void synchronizeConfiguration(File f) {}
}
class Tags { static String VERSION="test"; }
class GtnhWebTerminal {
    static GtnhWebTerminal LOG=new GtnhWebTerminal();
    void info(String s,Object o){} void warn(String s,Object... args){} void error(String s,Throwable t){}
}
class HttpApiServer {
    static int bound; static boolean fail;
    HttpApiServer(WebTerminalRuntime rt){}
    void start(){
        assert RecipeBook.ready == Config.allowProgression;
        bound++;
        if (fail) throw new IllegalStateException();
    }
    void stop(){ bound--; }
}
class RuntimeAssets {
    static int active; static File game;
    static void start(File g){active++;game=g;} static void stop(){active--;}
}
class AuthService { AuthService(WebTerminalRuntime rt){} void clear(){} }
class ChatService {
    ChatService(MinecraftServer server, AuthService auth) {}
    void presence(Object player,boolean joined) {}
    void flush() {}
}
class CommandGtWeb { CommandGtWeb(WebTerminalRuntime rt){} }
class SnapshotCollector { static String collectJson(MinecraftServer s,long r,UUID u){return null;} }
class HandMining { static int resets; static void reset(){resets++;} static void tick(MinecraftServer s){} }
class Kitchen { static int clears; static void clearPreviews(){clears++;} }
class WorkshopTickets { static int installed; static void install(){installed++;} }
class RecipeBook {
    static boolean ready;
    static void warmUp(){
        assert !ready && RuntimeAssets.active == 1 && HttpApiServer.bound == 0;
        ready = true;
    }
    static void reset(){ready = false;}
}
class QuestEngine { static void tick(MinecraftServer s){} static void clear(){} }
class PlotClaims { static void tick(MinecraftServer s){} static void stop(){} static void discard(){} }
class RanchService extends PlotClaims {}
class SpiderHunt extends PlotClaims { static void reset(MinecraftServer s){} }
