package dev.liooil.gtnhwebterminal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** All access serialized by HandMining on the server thread. Never recreate missing/corrupt finds. */
final class MiningStore {
    private static final Gson JSON = new Gson();
    private final Path dir;

    MiningStore(Path world, UUID owner) {
        dir = world.resolve("gtnhwebterminal-mines").resolve(owner.toString());
    }

    private Path file(int n) { return dir.resolve(n + ".json"); }
    private Path pending(int n) { return dir.resolve(n + ".pending"); }

    private List<Integer> ids() throws IOException {
        List<Integer> ids = new ArrayList<>();
        if (Files.notExists(dir)) return ids;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir, "*.json")) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (name.matches("[1-9][0-9]*\\.json")) ids.add(Integer.parseInt(name.substring(0, name.length()-5)));
            }
        }
        ids.sort(Collections.reverseOrder());
        return ids;
    }

    MiningRegion read(int n) throws IOException, ActionProblem {
        if (Files.exists(pending(n))) throw new ActionProblem(409, "这条记录有未完成的入包事务，需核对存档");
        if (n < 1 || Files.notExists(file(n))) throw new ActionProblem(404, "探索记录不存在");
        MiningRegion record = JSON.fromJson(new String(Files.readAllBytes(file(n)), StandardCharsets.UTF_8), MiningRegion.class);
        if (record == null || record.number != n || record.format != 1 || (!record.removed && record.shaft == null))
            throw new IOException("Invalid mining record");
        return record;
    }

    MiningRegion current(int n, int revision) throws IOException, ActionProblem {
        MiningRegion record = read(n);
        if (record.removed || record.revision != revision) throw new ActionProblem(409, "记录已变化，请刷新");
        return record;
    }

    JsonObject list(int before) throws IOException, ActionProblem {
        List<Integer> ids = ids();
        JsonObject out = new JsonObject();
        JsonArray page = new JsonArray();
        out.addProperty("latest", ids.isEmpty() ? 0 : ids.get(0));
        for (int n : ids) {
            if (n >= before) continue;
            if (page.size() >= 20) {
                out.addProperty("before", n + 1);
                break;
            }
            if (Files.exists(pending(n))) {
                JsonObject locked = new JsonObject();
                locked.addProperty("number", n);
                locked.addProperty("locked", true);
                page.add(locked);
            } else {
                MiningRegion record = read(n);
                if (!record.removed) page.add(record.summary());
            }
        }
        out.add("records", page);
        return out;
    }

    MiningRegion explore(int latest, long seed) throws IOException, ActionProblem {
        List<Integer> ids = ids();
        if (latest != (ids.isEmpty() ? 0 : ids.get(0))) throw new ActionProblem(409, "已探索过新区，请刷新列表");
        MiningRegion region = MiningGenerator.generate(seed);
        region.number = Math.addExact(latest, 1);
        write(region, file(region.number));
        return region;
    }

    void remove(int n, int revision) throws IOException, ActionProblem {
        current(n, revision);
        MiningRegion marker = new MiningRegion();
        marker.number = n;
        marker.removed = true;
        write(marker, file(n)); // retain the sequence number, never reuse a deleted ID
    }

    private void write(MiningRegion record, Path dest) throws IOException {
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, "mine-", ".tmp");
        try {
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(JSON.toJson(record));
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            replace(temp, dest);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void replace(Path from, Path to) throws IOException {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    interface Publish { void commit() throws ActionProblem; }

    // A crash between the two stores must never make a paid ore available again.
    void commit(MiningRegion next, Publish bag) throws IOException, ActionProblem {
        current(next.number, next.revision - 1);
        Path journal = pending(next.number);
        write(next, journal);
        try {
            bag.commit();
        } catch (ActionProblem rejected) {
            // Validation conflicts are known rejections. Leave ambiguous persistence failures locked.
            if (rejected.status < 500) Files.delete(journal);
            throw rejected;
        }
        replace(journal, file(next.number));
    }
}
