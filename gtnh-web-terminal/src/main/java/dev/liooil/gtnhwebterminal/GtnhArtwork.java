package dev.liooil.gtnhwebterminal;

import java.net.URLDecoder;
import java.lang.reflect.Field;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

/** Resolve stack candidates on the tick thread using only the published index. */
public final class GtnhArtwork {
    private static volatile TextureStore store = new TextureStore(new AssetIndex(), 0);
    private GtnhArtwork() {}

    static void install(TextureStore next) {
        TextureStore old = store;
        store = next;
        old.close();
    }

    public static byte[] texture(String path) { return store.texture(path); }
    public static int textureCount() { return store.index.textures.size(); }
    public static long textureBytes() { return store.indexedBytes; }
    static int cachedBytes() { return store.cachedBytes(); }
    private static boolean contains(String path) { return store.index.textures.containsKey(path); }

    static boolean gray(String url) {
        try { return store.gray(URLDecoder.decode(url.substring(url.indexOf('=') + 1), "UTF-8")); }
        catch (java.io.IOException | IllegalArgumentException ignored) { return false; }
    }

    /** A same-origin URL for the real GTNH 16x16 item icon, or null if no native icon could be resolved. */
    public static String iconUrlForStack(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return null;
        String name = Item.itemRegistry.getNameForObject(stack.getItem());
        if (name == null) return null;
        String key = name + "@" + stack.getItemDamage();
        TextureStore current = store;
        String cached = current.icons.get(key);
        if (cached != null) return cached.isEmpty() ? null : cached;
        String path = iconPathForStack(stack, name);
        String url = path == null ? null : "/api/v1/artwork/texture?path=" + encodeQuery(path);
        current.icons.put(key, url == null ? "" : url);
        return url;
    }

    private static String iconPathForStack(ItemStack stack, String registryName) {
        Item item = stack.getItem();
        int meta = stack.getItemDamage();
        // GT5U's generated material items expose their actual icon ResourceLocation through IIconContainer.
        if (item.getClass().getName().startsWith("gregtech.")) {
            try {
                java.lang.reflect.Method method = item.getClass().getMethod("getIconContainer", int.class);
                Object container = method.invoke(item, Integer.valueOf(meta));
                String p = pathFromIconContainer(container);
                if (p != null && contains(p)) return p;
            } catch (Throwable ignored) {
                // fall through to registry-name based candidates
            }
        }

        int colon = registryName.indexOf(':');
        String ns = colon >= 0 ? registryName.substring(0, colon) : "minecraft";
        String base = colon >= 0 ? registryName.substring(colon + 1) : registryName;
        String direct = lookup(ns, base, meta);
        if (direct != null) return direct;
        String fromItemString = lookupItemStringFields(item);
        if (fromItemString != null) return fromItemString;
        if (item instanceof ItemBlock) {
            Block block = Block.getBlockFromItem(item);
            if (block != null) {
                String b = block.getUnlocalizedName();
                if (b != null && b.startsWith("tile.")) {
                    String blockPath = lookup(ns, b.substring(5), meta);
                    if (blockPath != null) return blockPath;
                }
            }
        }
        return null;
    }

    private static String lookup(String ns, String base, int meta) {
        String prefix = ns + "/textures/";
        String[] candidates = new String[] {
            prefix + "items/" + base + ".png",
            prefix + "items/" + base + "/" + meta + ".png",
            prefix + "items/" + base + "_" + meta + ".png",
            prefix + "blocks/" + base + ".png",
            prefix + "blocks/" + base + "_" + meta + ".png",
        };
        for (String c : candidates) if (contains(c)) return c;
        // Vanilla and modded metadata blocks often use a named variant (minecraft:log/0 -> log_oak).
        if ("minecraft".equals(ns) && "log".equals(base)) {
            String[] names = { "oak", "spruce", "birch", "jungle", "acacia", "dark_oak" };
            int i = meta & 7;
            if (i < names.length) {
                String c = prefix + "blocks/log_" + names[i] + ".png";
                if (contains(c)) return c;
            }
        }
        return null;
    }

    private static String lookupItemStringFields(Item item) {
        // Vanilla 1.7.10 Item subclasses store their registered icon string (e.g. redstone_dust)
        // in a String field whose obfuscated name varies; the value is stable, so try all of them.
        for (Class<?> c = item.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() != String.class) continue;
                try {
                    f.setAccessible(true);
                    Object value = f.get(item);
                    if (!(value instanceof String)) continue;
                    String s = ((String) value).trim();
                    if (s.isEmpty() || s.indexOf(' ') >= 0) continue;
                    String ns = "minecraft";
                    int colon = s.indexOf(':');
                    if (colon >= 0) { ns = s.substring(0, colon); s = s.substring(colon + 1); }
                    if (s.endsWith(".png")) s = s.substring(0, s.length() - 4);
                    String items = ns + "/textures/items/" + s + ".png";
                    if (contains(items)) return items;
                    String blocks = ns + "/textures/blocks/" + s + ".png";
                    if (contains(blocks)) return blocks;
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static String pathFromIconContainer(Object container) {
        if (container == null) return null;
        String[] preferred = new String[] { "iconResource", "iconFallbackResource", "overlayResource" };
        for (String fieldName : preferred) {
            Object value = readField(container, fieldName);
            if (value instanceof ResourceLocation) {
                String path = pathFromResource((ResourceLocation) value);
                if (path != null && contains(path)) return path;
            }
        }
        // Fall back to any ResourceLocation field on the container implementation.
        for (Field field : container.getClass().getDeclaredFields()) {
            if (!ResourceLocation.class.isAssignableFrom(field.getType())) continue;
            try {
                field.setAccessible(true);
                Object value = field.get(container);
                if (value instanceof ResourceLocation) {
                    String path = pathFromResource((ResourceLocation) value);
                    if (path != null && contains(path)) return path;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object readField(Object target, String name) {
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static String pathFromResource(ResourceLocation location) {
        if (location == null) return null;
        String domain = location.getResourceDomain();
        String path = location.getResourcePath();
        if (domain == null || path == null || path.isEmpty()) return null;
        String full = domain + "/" + path;
        if (!full.toLowerCase(Locale.ROOT).endsWith(".png")) full += ".png";
        return full;
    }

    private static String encodeQuery(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
