package dev.liooil.gtnhwebterminal;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Startup-only index. HTTP input may select an existing key, never a filesystem path. */
final class AssetIndex implements AutoCloseable {
    static final int PNG_LIMIT = 2 << 20, LANG_LIMIT = 4 << 20;
    private static final int SOURCE_LIMIT = 100000, INDEX_LIMIT = 200000;
    private static final Pattern PNG = Pattern.compile(
        "[^/]+/textures/(?:items|blocks)/.+[.](?i:png)|minecraft/textures/entity/chest/(?:normal|trapped)(?:_double)?[.]png");
    private static final Pattern LANG = Pattern.compile("[^/]+/lang/(?i:en_us|zh_cn)[.]lang");
    private static final Pattern TX = Pattern.compile("(?:forceload|load)/(?:[^/]+/)+lang/(?i:en_us|zh_cn)[.]lang");
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cntrl}\\\\:%?#]|(?:^|/)(?:[.]{1,2})?(?:/|$)");

    static final class Entry {
        final Path root;
        final String name;
        final long size, crc;
        Entry next;

        Entry(Path root, String name, long size, long crc) {
            this.root = root;
            this.name = name;
            this.size = size;
            this.crc = crc;
        }
    }

    final Map<String, Entry> textures = new HashMap<>();
    final Map<String, Entry> languages = new TreeMap<>();
    private int entries;
    int skipped, conflicts;

    static boolean safe(String key) {
        return key != null && !key.isEmpty() && key.length() <= 512 && !UNSAFE.matcher(key).find();
    }

    /** Only local, non-link sources. Reject junctions and re-check files before reading. */
    static Path local(String value) throws IOException {
        if (value == null || value.isEmpty() || value.replace('\\', '/').startsWith("//") || value.contains("://"))
            throw new IOException("Not a local asset");
        Path path = Paths.get(value).toAbsolutePath().normalize();
        Path part = path.getRoot();
        for (Path component : path) {
            part = part.resolve(component);
            BasicFileAttributes attrs = Files.readAttributes(part, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink() || attrs.isOther()) throw new IOException("Unsupported link or device");
        }
        if (!path.toRealPath().equals(path)) throw new IOException("Non-canonical asset path");
        return path;
    }

    static Path child(Path root, String key) throws IOException {
        if (!safe(key)) throw new IOException("Invalid asset key");
        Path path = local(root.resolve(key).toString());
        if (!path.startsWith(root)) throw new IOException("Outside asset root");
        return path;
    }

    enum Kind { MOD, CLIENT, PACK, TX }

    // Higher-priority sources are added last. Keep lower choices for damaged entries.
    boolean add(Path root, Kind kind, String languageGroup) {
        Map<String, Entry> found = new TreeMap<>();
        try {
            Path source = local(root.toString());
            if (Files.isDirectory(source) && kind != Kind.CLIENT) {
                if (kind == Kind.TX) {
                    directory(source, "forceload", found, true);
                    directory(source, "load", found, true);
                } else directory(source, "assets", found, false);
            } else {
                if (kind == Kind.TX || !Files.isRegularFile(source) || Files.size(source) > (512L << 20))
                    throw new IOException("Invalid archive");
                try (ZipFile zip = new ZipFile(source.toFile())) {
                    if (zip.size() > SOURCE_LIMIT) throw new IOException("Too many entries");
                    Enumeration<? extends ZipEntry> all = zip.entries();
                    while (all.hasMoreElements()) {
                        ZipEntry e = all.nextElement();
                        if (e.isDirectory() || e.getCompressedSize() <= 0 || e.getSize() > e.getCompressedSize() * 300L)
                            continue;
                        consider(found, new Entry(source, e.getName(), e.getSize(), e.getCrc()), false);
                    }
                    if (kind == Kind.CLIENT && (!found.containsKey("minecraft/textures/blocks/dirt.png")
                        || !found.containsKey("minecraft/lang/en_US.lang")
                        || !found.containsKey("minecraft/textures/items/apple.png")))
                        throw new IOException("Missing client markers");
                }
            }
            if (entries + found.size() > INDEX_LIMIT) throw new IOException("Index full");
        } catch (IOException | RuntimeException ignored) {
            skipped++;
            return false;
        }
        for (Map.Entry<String, Entry> row : found.entrySet()) {
            String key = row.getKey();
            if (kind == Kind.CLIENT && !key.startsWith("minecraft/")) continue;
            Entry entry = row.getValue();
            if (kind == Kind.TX || LANG.matcher(key).matches()) {
                String locale = key.substring(key.length() - 10).toLowerCase(Locale.ROOT);
                entry.next = languages.put(locale + '/' + languageGroup + '/' + key.substring(0, key.length() - 10), entry);
            } else entry.next = textures.put(key, entry);
            if (entry.next != null) conflicts++;
            entries++;
        }
        return true;
    }

    private static void consider(Map<String, Entry> found, Entry entry, boolean tx) {
        if (entry.size <= 0 || entry.size > LANG_LIMIT || (!tx && !entry.name.startsWith("assets/"))) return;
        String key = tx ? entry.name : entry.name.substring(7);
        if (!safe(key)) return;
        if (tx ? TX.matcher(key).matches() : LANG.matcher(key).matches()
            || (entry.size <= PNG_LIMIT && PNG.matcher(key).matches())) found.put(key, entry);
    }

    private static void directory(Path root, String sub, Map<String, Entry> found, boolean tx) throws IOException {
        if (!Files.exists(root.resolve(sub), LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(child(root, sub), new SimpleFileVisitor<Path>() {
            int count;
            @Override public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) throws IOException {
                if (++count > SOURCE_LIMIT) throw new IOException("Too many directories");
                if (attrs.isOther() || attrs.isSymbolicLink() || root.relativize(path).getNameCount() > 24
                    || !path.toRealPath().equals(path)) return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                if (++count > SOURCE_LIMIT) throw new IOException("Too many files");
                if (attrs.isRegularFile() && !attrs.isSymbolicLink() && !attrs.isOther()) {
                    String key = root.relativize(path).toString().replace(File.separatorChar, '/');
                    consider(found, new Entry(root, key, attrs.size(), -1), tx);
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path path, IOException error) {
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static final class Handle {
        final ZipFile zip;
        int readers;
        Handle(Path path) throws IOException { zip = new ZipFile(local(path.toString()).toFile()); }
        void close() { try { zip.close(); } catch (IOException ignored) {} }
    }
    private final Map<Path, Handle> handles = new LinkedHashMap<>(8, .75f, true);
    private volatile boolean closed;

    private synchronized Handle acquire(Path path) throws IOException {
        if (closed) throw new IOException("Closed");
        Handle handle = handles.get(path);
        if (handle == null) {
            if (handles.size() >= 8) {
                java.util.Iterator<Handle> it = handles.values().iterator();
                while (it.hasNext()) {
                    Handle old = it.next();
                    if (old.readers != 0) continue;
                    it.remove();
                    old.close();
                    break;
                }
                if (handles.size() >= 8) throw new IOException("Busy");
            }
            handle = new Handle(path);
            handles.put(path, handle);
        }
        handle.readers++;
        return handle;
    }

    byte[] read(Entry entry) throws IOException {
        if (closed) throw new IOException("Closed");
        if (entry.crc < 0) {
            Path file = child(entry.root, entry.name);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing file");
            try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                return bounded(input, (int) entry.size);
            }
        }
        Handle handle = acquire(entry.root);
        try {
            ZipEntry actual = handle.zip.getEntry(entry.name);
            if (actual == null || actual.getSize() != entry.size || actual.getCrc() != entry.crc
                || actual.getCompressedSize() * 300L < entry.size) throw new IOException("Archive changed");
            try (InputStream input = handle.zip.getInputStream(actual)) {
                byte[] bytes = bounded(input, (int) entry.size);
                CRC32 crc = new CRC32();
                crc.update(bytes);
                if (bytes.length != entry.size || crc.getValue() != entry.crc) throw new IOException("Bad entry");
                return bytes;
            }
        } finally {
            synchronized (this) { handle.readers--; }
        }
    }

    static byte[] bounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = input.read(buffer, 0, Math.min(buffer.length, limit - out.size() + 1))) != -1) {
            if (out.size() + n > limit) throw new IOException("Asset exceeds budget");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    @Override public synchronized void close() {
        closed = true;
        for (Handle handle : handles.values()) handle.close();
        handles.clear();
    }
}
