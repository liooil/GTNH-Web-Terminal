package dev.liooil.gtnhwebterminal;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** One immutable source generation. Only HTTP workers wait for IO. */
final class TextureStore implements AutoCloseable {
    final AssetIndex index;
    final Map<String, String> icons = lru(8192);
    final long indexedBytes;
    private final int budget;
    private final Map<String, byte[]> cache = new LinkedHashMap<>(256, .75f, true);
    private final Map<String, Long> failed = lru(2048);
    private final Map<String, Boolean> gray = lru(8192);
    private final Map<String, CompletableFuture<byte[]>> pending = new HashMap<>();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(64), task -> {
            Thread thread = new Thread(task, "gtweb-textures");
            thread.setDaemon(true);
            return thread;
        });
    private int cachedBytes;

    TextureStore(AssetIndex index, int mib) {
        this.index = index;
        this.budget = Math.max(0, Math.min(128, mib)) << 20;
        long bytes = 0;
        for (AssetIndex.Entry e : index.textures.values()) bytes += e.size;
        indexedBytes = bytes;
        workers.allowCoreThreadTimeOut(true);
    }

    private static <V> Map<String, V> lru(int limit) {
        return Collections.synchronizedMap(new LinkedHashMap<String, V>(256, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, V> entry) { return size() > limit; }
        });
    }

    synchronized int cachedBytes() { return cachedBytes; }

    boolean gray(String path) {
        if (!material(path)) return false;
        Boolean known = gray.get(path);
        if (known == null) request(path);
        return Boolean.TRUE.equals(known);
    }

    private static boolean material(String path) {
        return path.startsWith("gregtech/textures/items/materialicons/") && !path.endsWith("_OVERLAY.png");
    }

    byte[] texture(String path) {
        try { return request(path).get(5, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {}
        return null;
    }

    private synchronized CompletableFuture<byte[]> request(String key) {
        if (workers.isShutdown() || !AssetIndex.safe(key) || !index.textures.containsKey(key))
            return CompletableFuture.completedFuture(null);
        byte[] cached = cache.get(key);
        if (cached != null && (!material(key) || gray.containsKey(key))) return CompletableFuture.completedFuture(cached);
        Long last = failed.get(key);
        if (last != null && System.nanoTime() - last < TimeUnit.SECONDS.toNanos(30))
            return CompletableFuture.completedFuture(null);
        CompletableFuture<byte[]> future = pending.get(key);
        if (future != null) return future;
        CompletableFuture<byte[]> result = new CompletableFuture<>();
        pending.put(key, result);
        try {
            workers.execute(() -> {
                byte[] bytes = null;
                Boolean tint = null;
                try {
                    bytes = cached != null ? cached : load(key);
                    if (bytes != null && material(key)) tint = isGray(bytes);
                } finally {
                    finish(key, bytes, tint);
                }
            });
        } catch (RejectedExecutionException busy) {
            pending.remove(key);
            result.complete(null);
        }
        return result;
    }

    private synchronized void finish(String key, byte[] bytes, Boolean tint) {
        CompletableFuture<byte[]> future = pending.remove(key);
        if (future == null) return; // shut down
        if (bytes == null) failed.put(key, System.nanoTime());
        else {
            if (tint != null) gray.put(key, tint);
            if (bytes.length <= budget && cache.put(key, bytes) == null) cachedBytes += bytes.length;
            while (cachedBytes > budget || cache.size() > 2048) {
                cachedBytes -= cache.remove(cache.keySet().iterator().next()).length;
            }
        }
        future.complete(bytes);
    }

    private byte[] load(String key) {
        for (AssetIndex.Entry e = index.textures.get(key); e != null; e = e.next) {
            try {
                byte[] bytes = index.read(e);
                if (png(bytes)) return bytes;
            } catch (IOException | RuntimeException ignored) {}
        }
        return null;
    }

    // Bound dimensions before any ImageIO decode. Verify chunk framing, type and CRC without inflating pixels.
    static boolean png(byte[] bytes) {
        if (bytes.length < 57 || bytes.length > AssetIndex.PNG_LIMIT) return false;
        ByteBuffer b = ByteBuffer.wrap(bytes);
        if (b.getLong() != 0x89504e470d0a1a0aL || b.getInt(8) != 13 || b.getInt(12) != 0x49484452) return false;
        int w = b.getInt(16), h = b.getInt(20);
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || w * h > 4194304) return false;
        boolean pixels = false;
        CRC32 crc = new CRC32();
        for (int count = 0; b.remaining() >= 12 && count < 4096; count++) {
            int size = b.getInt(), type = b.getInt();
            if (size < 0 || size > b.remaining() - 4 || (count > 0 && type == 0x49484452)) return false;
            crc.reset();
            crc.update(bytes, b.position() - 4, size + 4);
            b.position(b.position() + size);
            if ((int) crc.getValue() != b.getInt()) return false;
            if (type == 0x49444154 && size > 0) pixels = true;
            if (type == 0x49454e44) return pixels && size == 0 && !b.hasRemaining();
        }
        return false;
    }

    private static boolean isGray(byte[] png) {
        try {
            BufferedImage image = ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(png)));
            if (image == null) return false;
            boolean visible = false;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int pixel = image.getRGB(x, y);
                    if ((pixel >>> 24) == 0) continue;
                    visible = true;
                    if ((pixel & 0xffff) != ((pixel >>> 8) & 0xffff)) return false;
                }
            }
            return visible;
        } catch (IOException | RuntimeException ignored) { return false; }
    }

    @Override public synchronized void close() {
        workers.shutdownNow();
        for (CompletableFuture<byte[]> pendingRead : pending.values()) pendingRead.complete(null);
        pending.clear();
        index.close();
        cache.clear();
        icons.clear();
        failed.clear();
        gray.clear();
        cachedBytes = 0;
    }
}
