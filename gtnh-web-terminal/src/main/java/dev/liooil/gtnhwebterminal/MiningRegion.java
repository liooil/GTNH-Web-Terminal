package dev.liooil.gtnhwebterminal;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** One private, versioned find. Only view() and summary() may cross the wire. */
final class MiningRegion {
    static final String ROCK = "-";
    int format = 1, number, revision, remaining, depth;
    boolean exhausted, removed, exposedMouth;
    long salt;
    String biome;
    Map<String, Integer> left = new LinkedHashMap<>();
    // Depths are one-based. If exposed, shaft[0] aliases the first unit of the matching outcrop.
    String[] shaft;
    Map<Integer, String[]> seams = new LinkedHashMap<>();
    Map<Integer, Integer> positions = new LinkedHashMap<>();

    void deposit(String key, int amount) {
        if (amount > 0) {
            left.put(key, left.getOrDefault(key, 0) + amount);
        }
    }

    static boolean ore(String name) { return name != null && !ROCK.equals(name); }

    static String label(String name) {
        if (name == null) return "到头了";
        if (ROCK.equals(name)) return "石头";
        return name.startsWith("~") ? "贫瘠" + MiningGenerator.label(name.substring(1)) : MiningGenerator.label(name);
    }

    String layer(int level) {
        String[] line = seams.get(level);
        int pos = positions.getOrDefault(level, 0);
        return line != null && pos < line.length ? line[pos] : null;
    }

    String target(String face, int level) throws ActionProblem {
        if ("down".equals(face)) return depth < shaft.length ? shaft[depth] : null;
        if ("along".equals(face)) {
            if (level <= 0 || level > depth) throw new ActionProblem(409, "只能回到挖开过的层");
            return layer(level);
        }
        if (left.getOrDefault(face, 0) <= 0) return null;
        return face.startsWith("out:") ? face.substring(4) : face;
    }

    String source(String face) {
        if (exposedMouth && depth == 0 && "down".equals(face)) return "out:" + shaft[0];
        return face;
    }

    boolean take(String face, int level) throws ActionProblem {
        String item = target(face, level);
        if (item == null) throw new ActionProblem(409, "当前已无可采材料");
        boolean mineral = "down".equals(face) || "along".equals(face) || face.startsWith("out:");
        face = source(face);
        if ("down".equals(face)) depth++;
        else if ("along".equals(face)) positions.put(level, positions.getOrDefault(level, 0) + 1);
        else {
            if (exposedMouth && depth == 0 && face.equals("out:" + shaft[0])) depth++;
            left.put(face, left.get(face) - 1);
        }
        revision++;
        boolean last = mineral && ore(item) && !item.startsWith("~") && --remaining == 0;
        if (last) exhausted = true;
        return last || target(face, level) == null;
    }

    JsonObject summary() {
        JsonObject out = new JsonObject();
        out.addProperty("number", number);
        out.addProperty("revision", revision);
        out.addProperty("biome", biome);
        out.addProperty("depth", depth);
        out.addProperty("exhausted", exhausted);
        return out;
    }

    JsonObject view() {
        JsonObject out = summary();
        JsonObject amounts = new JsonObject();
        JsonArray exposed = new JsonArray();
        int count = 0;
        for (Map.Entry<String, Integer> e : left.entrySet()) {
            String key = e.getKey();
            if (!key.startsWith("out:")) amounts.addProperty(key, e.getValue());
            else if (e.getValue() > 0) {
                JsonObject mineral = new JsonObject();
                mineral.addProperty("key", key);
                mineral.addProperty("label", label(key.substring(4)));
                mineral.addProperty("count", e.getValue());
                count += e.getValue();
                exposed.add(mineral);
            }
        }
        out.add("surface", amounts);
        out.add("outcrops", exposed);
        out.addProperty("exposed", count);
        if (depth < shaft.length) out.addProperty("down", label(shaft[depth]));
        JsonArray path = new JsonArray();
        for (int i = 0; i < depth; i++) path.add(new com.google.gson.JsonPrimitive(label(shaft[i])));
        out.add("path", path);
        JsonObject faces = new JsonObject();
        for (int i = depth; i > 0; --i) {
            String value = layer(i);
            if (value != null) faces.addProperty(Integer.toString(i), label(value));
        }
        out.add("along", faces);
        return out;
    }
}
