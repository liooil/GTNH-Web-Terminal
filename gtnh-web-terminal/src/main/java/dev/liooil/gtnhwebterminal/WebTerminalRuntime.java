package dev.liooil.gtnhwebterminal;

import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import net.minecraft.server.MinecraftServer;
import java.util.UUID;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Owns the server-side snapshot and the guarded bridge from HTTP worker threads to the server thread.
 * <p>
 * HTTP handlers never touch a World or TileEntity. Session reads and actions enqueue a
 * Callable here and wait for it to run on the server tick.
 */
public final class WebTerminalRuntime {

    private static final int MAX_PENDING_TASKS = 64;
    private static final int MAX_TASKS_PER_TICK = 16;

    private final MinecraftServer server;
    private final HttpApiServer http;
    private final AuthService auth;
    private final Queue<PendingTask<?>> tasks = new ConcurrentLinkedQueue<>();

    private volatile long revision = 0;
    private volatile Thread serverThread;
    private volatile boolean running;
    public WebTerminalRuntime(MinecraftServer server) {
        this.server = server;
        this.auth = new AuthService(this);
        this.http = new HttpApiServer(this);
    }

    public void start() {
        this.serverThread = Thread.currentThread();
        FMLCommonHandler.instance().bus().register(this);
        this.running = true;
        try {
            RuntimeAssets.start();
            http.start();
        } catch (Exception e) {
            RuntimeAssets.stop();
            this.running = false;
            FMLCommonHandler.instance().bus().unregister(this);
            GtnhWebTerminal.LOG.error("Could not start the web service", e);
        }
    }

    public void stop() {
        if (!running) return;
        running = false;
        FMLCommonHandler.instance().bus().unregister(this);
        http.stop();
        RuntimeAssets.stop();
        HandMining.reset();
        SpiderHunt.reset(server);
        RecipeBook.reset();
        if (Config.allowProgression) QuestEngine.clear();
        RanchService.stop();
        PlotClaims.stop();
        PendingTask<?> pending;
        while ((pending = tasks.poll()) != null) {
            pending.future.completeExceptionally(new RejectedExecutionException("Server is stopping"));
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !running) return;
        serverThread = Thread.currentThread();
        if (Config.allowProgression) PlotClaims.tick(server);
        if (Config.allowProgression) {
            RanchService.tick(server);
            SpiderHunt.tick(server);
        }
        drainTasks();
        if (Config.allowProgression) {
            HandMining.tick(server);
            try {
                QuestEngine.tick(server);
            } catch (RuntimeException | LinkageError e) {
                GtnhWebTerminal.LOG.error("Quest cooldown processing failed", e);
            }
        }
    }

    private void drainTasks() {
        for (int i = 0; i < MAX_TASKS_PER_TICK; i++) {
            PendingTask<?> pending = tasks.poll();
            if (pending == null) return;
            pending.run();
        }
    }

    // Snapshots are built on demand on the server thread, never cached across identities.
    public String snapshotJson(UUID owner) {
        return SnapshotCollector.collectJson(server, ++revision, owner);
    }

    public void requestRefresh() {
        revision++;
    }

    /**
     * Runs a callable on the Minecraft server thread and blocks the calling worker for its result.
     */
    public <T> T callOnServerThread(Callable<T> task, long timeoutMillis)
        throws TimeoutException, ExecutionException, InterruptedException {
        if (Thread.currentThread() == serverThread) {
            try {
                return task.call();
            } catch (Exception e) {
                throw new ExecutionException(e);
            }
        }
        if (!running) throw new RejectedExecutionException("Web Terminal runtime is not running");
        if (tasks.size() >= MAX_PENDING_TASKS) throw new RejectedExecutionException("Server action queue is full");
        PendingTask<T> pending = new PendingTask<>(task);
        tasks.add(pending);
        try {
            return pending.future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (tasks.remove(pending)) {
                pending.future.cancel(false);
            }
            throw e;
        }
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

    private static final class PendingTask<T> {

        private final Callable<T> task;
        private final CompletableFuture<T> future = new CompletableFuture<>();

        private PendingTask(Callable<T> task) {
            this.task = task;
        }

        private void run() {
            try {
                future.complete(task.call());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        }
    }
}
