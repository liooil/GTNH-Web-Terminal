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
import java.util.UUID;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** One committed encounter per owner per world. Fail closed on an ambiguous body write. Server thread only. */
final class BattleStore {
    static final Gson JSON = new Gson();
    final UUID owner;
    final Path file, pending;
    Battle data;
    boolean blocked;

    BattleStore(Path world, UUID owner) throws IOException {
        this.owner = owner;
        Path dir = world.resolve("gtnhwebterminal-battles");
        file = dir.resolve(owner + ".json");
        pending = dir.resolve(owner + ".pending");
        if (!Files.notExists(pending)) throw new IOException("Unconfirmed battle transaction");
        if (Files.notExists(file)) { data = new Battle(); data.owner = owner; return; }
        JsonObject root = JSON.fromJson(new String(Files.readAllBytes(file), StandardCharsets.UTF_8), JsonObject.class);
        if (!root.has("version") || !root.has("token") || !root.has("state")) throw new IOException("Invalid battle");
        data = JSON.fromJson(root,Battle.class);
        AdventureEnemy target = AdventureEnemy.named(data.enemy);
        if (!owner.equals(data.owner) || data.version!=1 || data.route<0 || data.route>=Battle.ROUTES.length
            || data.weapon < -1 || data.weapon >=36 || data.shield < -1 || data.shield>=36
            || data.locked() && (target==null || !(data.hp>0 && data.hp<=target.health) || data.distance<1 || data.distance>4)
            || data.pendingLoot && (!"victory".equals(data.state) || target==null))
            throw new IOException("Invalid battle data");
    }

    Battle edit() {
        Battle copy = JSON.fromJson(JSON.toJson(data),Battle.class);
        copy.token=UUID.randomUUID().toString();
        return copy;
    }

    interface Publish { void run() throws ActionProblem; }

    void commit(Battle before, Battle next, Publish bag) throws IOException, ActionProblem {
        if (blocked || !owner.equals(next.owner) || data != before || data.token.equals(next.token))
            throw new ActionProblem(409, "战斗提交已过期");
        if (!Files.notExists(pending)) throw new IOException("Pending battle edit");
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

    private void write(Battle record, Path dest) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), "battle-", ".tmp");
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
