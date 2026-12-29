package dev.liooil.gtnhwebterminal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Read only the logical names selected by the language and sound providers. */
final class MinecraftObjects {
    private final Path root;
    private final JsonObject objects;

    MinecraftObjects(Path root) throws IOException {
        this.root = root;
        byte[] bytes = file("indexes/1.7.10.json");
        String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        try {
            objects = new JsonParser().parse(json).getAsJsonObject().getAsJsonObject("objects");
            if (objects == null) throw new IOException("Invalid asset index");
        } catch (RuntimeException | StackOverflowError malformed) { throw new IOException("Invalid asset index"); }
    }

    private byte[] file(String path) throws IOException {
        Path file = AssetIndex.child(root, path);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid object");
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            return AssetIndex.bounded(in, 1 << 20);
        }
    }

    byte[] read(String logical) {
        JsonElement entry = objects.get(logical);
        if (entry == null) return null;
        try {
            String hash = entry.getAsJsonObject().get("hash").getAsString();
            if (!hash.matches("[a-f0-9]{40}")) return null;
            byte[] bytes = file("objects/" + hash.substring(0, 2) + "/" + hash);
            if (bytes.length != entry.getAsJsonObject().get("size").getAsLong()) return null;
            // Existing launcher content address, used only for an object identity check.
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(bytes);
            for (int i = 0; i < digest.length; i++) {
                if ((digest[i] & 255) != Integer.parseInt(hash.substring(i * 2, i * 2 + 2), 16)) return null;
            }
            return bytes;
        } catch (IOException | RuntimeException | NoSuchAlgorithmException ex) { return null; }
    }
}
