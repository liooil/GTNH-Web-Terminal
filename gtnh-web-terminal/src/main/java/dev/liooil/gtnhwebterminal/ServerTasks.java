package dev.liooil.gtnhwebterminal;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One logical server. Only the tick thread takes work. No game calls under the queue lock. */
final class ServerTasks {
    enum Phase { READY, PAUSED, RESYNC, STOPPING }

    static final class Status {
        final Phase phase;
        final long sequence;

        Status(Phase phase, long sequence) {
            this.phase = phase;
            this.sequence = sequence;
        }
    }

    static final class Refused extends RejectedExecutionException {
        final String code;
        Refused(String code) { super(code); this.code = code; }
    }

    private final ArrayDeque<Pending<?>> queue = new ArrayDeque<>();
    final String worldRunId = UUID.randomUUID().toString(); // public freshness marker, never a credential
    final boolean integrated;
    private volatile Status status;
    private volatile long lastTick = System.nanoTime();

    ServerTasks(boolean integrated) {
        this.integrated = integrated;
        status = new Status(integrated ? Phase.RESYNC : Phase.READY, 0);
    }

    Status status() { return status; }

    String label(Status s) {
        if (integrated && s.phase == Phase.READY && System.nanoTime() - lastTick > TimeUnit.SECONDS.toNanos(3))
            return "BUSY";
        return s.phase.name();
    }

    synchronized void sample(boolean paused) {
        if (!integrated || status.phase == Phase.STOPPING) return;
        if (paused && status.phase != Phase.PAUSED) invalidate(Phase.PAUSED);
        if (!paused && status.phase == Phase.PAUSED) status = new Status(Phase.RESYNC, status.sequence);
    }

    // A pause save can precede the next client sample. Fence old input even on a very short pause.
    synchronized void outsideTickSave() {
        if (integrated && status.phase == Phase.READY) invalidate(Phase.RESYNC);
    }

    synchronized void endTick(Status observed) {
        lastTick = System.nanoTime();
        if (observed == status && observed.phase == Phase.RESYNC)
            status = new Status(Phase.READY, observed.sequence);
    }

    synchronized void close() {
        if (status.phase != Phase.STOPPING) invalidate(Phase.STOPPING);
    }

    private void invalidate(Phase next) {
        status = new Status(next, status.sequence + 1);
        // Futures are private, only get() waits on them. Wake workers without waiting for another tick.
        while (!queue.isEmpty()) queue.remove().result.completeExceptionally(refusal(next));
    }

    private static Refused refusal(Phase phase) {
        return new Refused(phase == Phase.PAUSED ? "WORLD_PAUSED" : phase.name());
    }

    void check(String stamp) {
        Status s = status;
        if (s.phase != Phase.READY) throw refusal(s.phase);
        if (integrated && stamp != null && !stamp.equals(worldRunId + ":" + s.sequence))
            throw new Refused("STALE_ACTION");
        if (integrated && "BUSY".equals(label(s))) throw new Refused("BUSY");
    }

    <T> T submit(Callable<T> task, long timeoutMs, String stamp)
        throws InterruptedException, TimeoutException, ExecutionException {
        Pending<T> item = new Pending<>(task, timeoutMs);
        synchronized (this) {
            check(stamp);
            if (queue.size() >= 64) throw new Refused("BUSY");
            queue.add(item);
        }
        try {
            return item.result.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            synchronized (this) {
                if (queue.remove(item)) throw new Refused("EXPIRED");
            }
            throw e; // Already started. A timeout never authorizes another attempt.
        } catch (InterruptedException e) {
            synchronized (this) { queue.remove(item); }
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Refused) throw (Refused) e.getCause();
            throw e;
        }
    }

    void drain() {
        for (int i = 0; i < 16; i++) {
            Pending<?> next;
            synchronized (this) {
                if (status.phase != Phase.READY || queue.isEmpty()) return;
                next = queue.remove();
                if (System.nanoTime() - next.deadline >= 0) {
                    next.result.completeExceptionally(new Refused("EXPIRED"));
                    continue;
                }
                // Removing a live item commits it to this tick, atomically with respect to pause/timeout.
            }
            next.execute();
        }
    }

    synchronized int pending() { return queue.size(); }

    private static final class Pending<T> {
        final Callable<T> task;
        final CompletableFuture<T> result = new CompletableFuture<>();
        final long deadline;

        Pending(Callable<T> task, long timeoutMs) {
            this.task = task;
            deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        }

        void execute() {
            try { result.complete(task.call()); }
            catch (Throwable failure) { result.completeExceptionally(failure); }
        }
    }

    /** Per session, accept parallel HTTP arrivals out of order but never accept a used or retired number. */
    static final class Actions {
        private final Map<String, Window> pages = new HashMap<>();

        synchronized void accept(String id) {
            if (id == null || !id.matches("[a-f0-9]{32}:[1-9][0-9]{0,15}")) throw new Refused("STALE_ACTION");
            String page = id.substring(0, 32);
            if (!pages.containsKey(page) && pages.size() >= 1024) throw new Refused("PAGE_LIMIT");
            Window w = pages.computeIfAbsent(page, key -> new Window());
            long n = Long.parseLong(id.substring(33));
            if (n > w.high) {
                long advance = n - w.high;
                w.seen = advance >= 64 ? 0 : w.seen << advance;
                w.high = n;
            }
            long age = w.high - n;
            if (age >= 64 || (w.seen & (1L << age)) != 0) throw new Refused("DUPLICATE_ACTION");
            w.seen |= 1L << age;
        }

        private static final class Window { long high, seen; }
    }
}
