package dev.liooil.gtnhwebterminal;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.google.gson.JsonObject;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;

/** Cosmetic choices only. Never create data during snapshot reads. Main thread. */
public final class GuidePreferences extends WorldSavedData {
    private static final String KEY = "gtnhwebterminal_guide";
    private final Map<UUID, String> choices = new HashMap<>();

    public GuidePreferences(String key) { super(key); }

    private static boolean valid(String value) { return value.matches("(home|food|wild):[01]"); }

    private static GuidePreferences load(WorldServer world) {
        return (GuidePreferences) world.mapStorage.loadData(GuidePreferences.class, KEY);
    }

    static String read(WorldServer world, UUID owner) {
        if (world.mapStorage == null) return "";
        GuidePreferences prefs = load(world);
        return prefs == null ? "" : prefs.choices.getOrDefault(owner, "");
    }

    static JsonObject save(WorldServer world, UUID owner, String choice) throws ServerActions.ActionProblem {
        if (world.mapStorage == null) throw new ServerActions.ActionProblem(503, "请等待世界就绪");
        if (!valid(choice)) throw new ServerActions.ActionProblem(400, "导览偏好无效");
        GuidePreferences prefs = load(world);
        if (prefs == null) {
            prefs = new GuidePreferences(KEY);
            world.mapStorage.setData(KEY, prefs);
        }
        if (!choice.equals(prefs.choices.put(owner, choice))) prefs.markDirty();
        JsonObject result = new JsonObject();
        result.addProperty("choice", choice);
        return result;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        choices.clear();
        NBTTagList rows = tag.getTagList("Choices", 10);
        for (int i = 0; i < rows.tagCount(); i++) {
            NBTTagCompound row = rows.getCompoundTagAt(i);
            String choice = row.getString("Choice");
            if (valid(choice)) choices.put(new UUID(row.getLong("Most"), row.getLong("Least")), choice);
        }
    }

    @Override public void writeToNBT(NBTTagCompound tag) {
        NBTTagList rows = new NBTTagList();
        choices.forEach((id, choice) -> {
            NBTTagCompound row = new NBTTagCompound();
            row.setLong("Most", id.getMostSignificantBits());
            row.setLong("Least", id.getLeastSignificantBits());
            row.setString("Choice", choice);
            rows.appendTag(row);
        });
        tag.setTag("Choices", rows);
    }
}
