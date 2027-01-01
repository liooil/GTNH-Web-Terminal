package dev.liooil.gtnhwebterminal;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Created by FMLServerStarting, owned exclusively by that server until Stopping/Stopped. */
public final class WebTerminalRuntime {
    private final MinecraftServer server;
    private final WorldServer overworld;
    private final HttpApiServer http;
    private final AuthService auth;
    final ServerTasks tasks;
    final ChatService chat;
    private volatile long revision;
    private volatile Thread serverThread;
    private boolean running, inTick, registered, observingSaves, observingChat;

    public WebTerminalRuntime(MinecraftServer server) {
        this.server = server;
        overworld = server.worldServers == null || server.worldServers.length == 0 ? null : server.worldServers[0];
        tasks = new ServerTasks(!server.isDedicatedServer());
        auth = new AuthService(this);
        chat = new ChatService(server, auth);
        http = new HttpApiServer(this);
    }

    boolean start(File clientDirectory) {
        serverThread = Thread.currentThread();
        try {
            if (overworld == null || overworld.isRemote || overworld.provider.dimensionId != 0)
                throw new IllegalStateException("No logical overworld");
            FMLCommonHandler.instance().bus().register(this);
            registered = true;
            MinecraftForge.EVENT_BUS.register(chat);
            observingChat = true;
            if (tasks.integrated) {
                MinecraftForge.EVENT_BUS.register(this);
                observingSaves = true;
            }
            RuntimeAssets.start(tasks.integrated ? clientDirectory : null);
            if (Config.allowProgression) {
                try {
                    RecipeBook.warmUp();
                } catch (RuntimeException | LinkageError failure) {
                    GtnhWebTerminal.LOG.warn("Craft catalog warm-up failed, retaining on-demand lookup", failure);
                }
            }
            http.start();
            running = true;
            if (server.isServerInOnlineMode() && Config.microsoftClientId.trim().isEmpty())
                GtnhWebTerminal.LOG.warn("Web login requires general.microsoftClientId on this online-mode server.");
            return true;
        } catch (Exception | LinkageError failure) {
            GtnhWebTerminal.LOG.error("Could not start the web service", failure);
            stop(false);
            return false;
        }
    }

    boolean available() {
        return running && tasks.status().phase == ServerTasks.Phase.READY;
    }

    private static void cleanup(Runnable step) {
        try { step.run(); }
        catch (RuntimeException | LinkageError e) { GtnhWebTerminal.LOG.error("Web Terminal cleanup failed", e); }
    }

    void stop(boolean save) {
        tasks.close();
        boolean checkpoint = save && running;
        running = false;
        cleanup(http::stop);
        if (registered) cleanup(() -> FMLCommonHandler.instance().bus().unregister(this));
        if (observingSaves) cleanup(() -> MinecraftForge.EVENT_BUS.unregister(this));
        if (observingChat) cleanup(() -> MinecraftForge.EVENT_BUS.unregister(chat));
        registered = observingSaves = observingChat = false;
        auth.clear();
        if (checkpoint) {
            cleanup(() -> SpiderHunt.reset(server));
            cleanup(RanchService::stop);
            cleanup(PlotClaims::stop);
        }
        cleanup(SpiderHunt::discard);
        cleanup(RanchService::discard);
        cleanup(PlotClaims::discard);
        cleanup(this::clearInput);
        cleanup(RecipeBook::reset);
        if (Config.allowProgression) cleanup(QuestEngine::clear);
        cleanup(RuntimeAssets::stop);
        serverThread = null;
    }

    private void clearInput() {
        HandMining.reset();
        Kitchen.clearPreviews();
    }

    @SubscribeEvent
    public void save(WorldEvent.Save event) {
        if (event.world == overworld && !inTick && Thread.currentThread() == serverThread)
            tasks.outsideTickSave();
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (Thread.currentThread() == serverThread) chat.presence(event.player, true);
    }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (Thread.currentThread() == serverThread) chat.presence(event.player, false);
        if (tasks.integrated && Thread.currentThread() == serverThread
            && event.player.getCommandSenderName().equals(server.getServerOwner())) tasks.close();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (!running || Thread.currentThread() != serverThread) return;
        if (!server.isServerRunning() || server.worldServers == null || server.worldServers.length == 0
            || server.worldServers[0] != overworld) {
            tasks.close();
            return;
        }
        if (event.phase == TickEvent.Phase.START) {
            inTick = true;
            return;
        }
        ServerTasks.Status observed = tasks.status();
        try {
            if (observed.phase == ServerTasks.Phase.STOPPING || observed.phase == ServerTasks.Phase.PAUSED) return;
            if (observed.phase == ServerTasks.Phase.RESYNC) clearInput();
            chat.flush();
            if (Config.allowProgression) {
                PlotClaims.tick(server);
                RanchService.tick(server);
                SpiderHunt.tick(server);
            }
            tasks.drain();
            if (Config.allowProgression) {
                HandMining.tick(server);
                try { QuestEngine.tick(server); }
                catch (RuntimeException | LinkageError e) {
                    GtnhWebTerminal.LOG.error("Quest cooldown processing failed", e);
                }
            }
            tasks.endTick(observed);
        } finally {
            inTick = false;
        }
    }

    // Snapshots are built on demand on the server thread, never cached across identities.
    public String snapshotJson(UUID owner) {
        return SnapshotCollector.collectJson(server, ++revision, owner);
    }

    public void requestRefresh() {
        revision++;
    }

    public <T> T callOnServerThread(Callable<T> task, long timeoutMillis)
        throws TimeoutException, ExecutionException, InterruptedException {
        return callOnServerThread(task, timeoutMillis, null);
    }

    <T> T callOnServerThread(Callable<T> task, long timeoutMillis, String stamp)
        throws TimeoutException, ExecutionException, InterruptedException {
        if (Thread.currentThread() == serverThread) {
            tasks.check(stamp);
            try { return task.call(); }
            catch (Exception e) { throw new ExecutionException(e); }
        }
        return tasks.submit(task, timeoutMillis, stamp);
    }

    public long revision() {
        return revision;
    }

    public MinecraftServer server() {
        return server;
    }

    public HttpApiServer http() {
        return http;
    }

    public AuthService auth() {
        return auth;
    }
}
