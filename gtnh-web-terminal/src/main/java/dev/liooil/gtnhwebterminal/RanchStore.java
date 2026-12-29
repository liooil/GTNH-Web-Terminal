package dev.liooil.gtnhwebterminal;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** One ecology per owner per world. Claim changes never reseed a herd. Server thread only. */
final class RanchStore {
    static final Gson JSON = new Gson();
    final UUID owner;
    final Path file, pending;
    Ranch data;
    boolean blocked;

    RanchStore(Path world, UUID owner) throws IOException {
        this.owner = owner;
        Path dir = world.resolve("gtnhwebterminal-ranches");
        file = dir.resolve(owner + ".json");
        pending = dir.resolve(owner + ".pending");
        if (!Files.notExists(pending)) throw new IOException("Unconfirmed ranch transaction");
        if (Files.notExists(file)) return;
        JsonObject root = JSON.fromJson(new String(Files.readAllBytes(file), StandardCharsets.UTF_8), JsonObject.class);
        if (!root.has("version") || !root.has("animals") || !root.has("herds")) throw new IOException("Invalid ranch");
        data = JSON.fromJson(root, Ranch.class);
        if (!owner.equals(data.owner) || data.version != 1 || data.claim == null || data.herds.length != 4
            || data.layers.size() != data.eggs || data.food < 0 || data.food > 96 || data.water < 0 || data.water > 96
            || data.stock() > Ranch.CAP || data.eggs < 0 || data.eggs > 16 || data.animals.size() > 34
            || (data.target != 0 && data.find(data.target) == null)) throw new IOException("Invalid ranch data");
        data.garden.validate();
        data.expedition.validate();
        Set<Long> seen = new HashSet<>();
        for (Ranch.Animal a : data.animals)
            if (a.id <= 0 || a.id > data.nextId || !seen.add(a.id) || a.species == null
                || data.herds[a.species.ordinal()] == null || !(a.hp > 0 && a.hp <= a.species.hp))
                throw new IOException("Invalid animal");
    }

    Ranch edit(long expected) throws ActionProblem {
        if (blocked || expected != (data == null ? 0 : data.revision))
            throw new ActionProblem(409, "牧场已变化，请刷新");
        Ranch copy = data == null ? new Ranch() : JSON.fromJson(JSON.toJson(data), Ranch.class);
        copy.owner = owner;
        copy.revision++;
        return copy;
    }

    interface Publish { void run() throws ActionProblem; }

    void commit(Ranch next, Publish bag) throws IOException, ActionProblem {
        if (blocked || !owner.equals(next.owner) || next.revision != (data == null ? 1 : data.revision + 1))
            throw new ActionProblem(409, "牧场提交已过期");
        if (!Files.notExists(pending)) throw new IOException("Pending ranch edit");
        if (bag == null) write(next, file);
        else {
            write(next, pending);
            blocked = true;
            try {
                bag.run();
            } catch (ActionProblem denied) {
                if (denied.status < 500) {
                    Files.delete(pending);
                    blocked = false;
                }
                throw denied;
            }
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            blocked = false;
        }
        data = next;
    }

    void checkpoint() throws IOException {
        if (!blocked && data != null) write(data, file);
    }

    private void write(Ranch record, Path dest) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), "ranch-", ".tmp");
        try {
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(JSON.toJson(record));
            try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
