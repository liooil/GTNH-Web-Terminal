package dev.liooil.gtnhwebterminal;

import static betterquesting.api.properties.NativeProps.*;
import static dev.liooil.gtnhwebterminal.QuestEngine.*;
import static dev.liooil.gtnhwebterminal.ServerActions.requireString;

import java.util.*;
import com.google.gson.*;
import betterquesting.api.questing.*;
import betterquesting.api.questing.tasks.ITask;
import betterquesting.api.questing.rewards.*;
import betterquesting.api.storage.BQ_Settings;
import betterquesting.api.utils.BigItemStack;
import betterquesting.api2.storage.DBEntry;
import betterquesting.questing.QuestLineDatabase;
import bq_standard.tasks.*;
import bq_standard.rewards.*;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

/** No mutable BQ object, user list, raw NBT, or private progress escapes this projection. */
final class QuestView {
    private static final QuestLineDatabase LINES = QuestLineDatabase.INSTANCE;
    private static final String EXTRA = "unplaced";

    private static final Map<UUID, UUID> generations = new HashMap<>();

    static void clear() { generations.clear(); }

    static void invalidate(UUID user) {
        generations.remove(user);
    }

    static boolean masked(IQuest q, UUID user) {
        String v = q.getProperty(VISIBILITY).name();
        return "HIDDEN".equals(v) || ("SECRET".equals(v) && !q.isComplete(user) && !q.isUnlocked(user));
    }

    private static JsonObject title(UUID key, UUID user) throws ActionProblem {
        IQuest q = quest(key);
        JsonObject j = new JsonObject();
        j.addProperty("id", key.toString());
        j.addProperty("visibility", q.getProperty(VISIBILITY).name());
        if (masked(q,user)) j.addProperty("name", "隐藏任务");
        else QuestText.NAME.put(j, key, q.getProperty(NAME));
        j.addProperty("status", state(q,user));
        return j;
    }

    private static Set<UUID> extra() {
        Set<UUID> set = new TreeSet<>(DB.keySet());
        for (IQuestLine line : LINES.values()) set.removeAll(line.keySet());
        return set;
    }

    static JsonObject read(String type, JsonObject in, UUID user) throws ActionProblem {
        if (type.equals("quest.detail")) return detail(id(requireString(in, "id")), user);
        JsonObject out = new JsonObject();
        out.addProperty("version", DB.getDefinitionRevision() + "/" + LINES.getDefinitionRevision());
        if (type.equals("quest.lines")) {
            JsonArray lines = new JsonArray();
            for (Map.Entry<UUID,IQuestLine> entry : LINES.getOrderedEntries()) {
                IQuestLine line = entry.getValue();
                JsonObject row = new JsonObject();
                row.addProperty("id", entry.getKey().toString());
                QuestText.LINE_NAME.put(row, entry.getKey(), line.getProperty(NAME));
                QuestText.LINE_DESCRIPTION.put(row, entry.getKey(), line.getProperty(DESC));
                row.addProperty("count", line.size());
                lines.add(row);
            }
            int count = extra().size();
            if (count > 0) {
                JsonObject row = new JsonObject();
                row.addProperty("id", EXTRA);
                row.addProperty("name", "未编入章节");
                row.addProperty("count", count);
                lines.add(row);
            }
            out.add("lines", lines);
            return out;
        }
        String lineId = requireString(in, "line");
        IQuestLine line = EXTRA.equals(lineId) ? null : LINES.get(id(lineId));
        if (line == null && !EXTRA.equals(lineId)) throw new ActionProblem(404, "章节不存在");
        JsonArray nodes = new JsonArray();
        int pos = 0;
        for (UUID key : line == null ? extra() : line.keySet()) {
            IQuest q = quest(key);
            JsonObject row = title(key, user);
            if (type.equals("quest.map")) {
                IQuestLineEntry layout = line == null ? null : line.get(key);
                row.addProperty("x", layout == null ? 64 * (pos % 10) : layout.getPosX());
                row.addProperty("y", layout == null ? 64 * (pos / 10) : layout.getPosY());
                row.addProperty("w", layout == null ? 32 : layout.getSizeX());
                row.addProperty("h", layout == null ? 32 : layout.getSizeY());
                JsonArray edges = new JsonArray();
                for (UUID req : q.getRequirements()) {
                    JsonObject edge = new JsonObject();
                    edge.addProperty("id", req.toString());
                    edge.addProperty("kind", q.getRequirementType(req).name());
                    edges.add(edge);
                }
                row.add("requires", edges);
                BigItemStack icon = q.getProperty(ICON);
                if (icon != null && !masked(q,user)) row.addProperty("icon", GtnhArtwork.iconUrlForStack(icon.getBaseStack()));
            }
            nodes.add(row);
            pos++;
        }
        out.add("nodes", nodes);
        return out;
    }

    private static String lineFor(UUID id) {
        for (Map.Entry<UUID,IQuestLine> e : LINES.getOrderedEntries()) if (e.getValue().containsKey(id)) return e.getKey().toString();
        return EXTRA;
    }

    static String stamp(IQuest q, UUID user) {
        NBTTagCompound info = q.getCompletionInfo(user);
        StringBuilder b = new StringBuilder().append(generations.computeIfAbsent(user, u -> UUID.randomUUID()))
            .append('/').append(DB.lookupKey(q)).append('/').append(DB.getDefinitionRevision()).append('/').append(state(q,user))
            .append('/').append(info == null ? -1L : info.getLong("timestamp"));
        for (DBEntry<ITask> entry : q.getTasks().getEntries()) {
            ITask t = entry.getValue();
            b.append('/').append(entry.getID()).append(t.isComplete(user));
            if (t instanceof TaskRetrieval) b.append(Arrays.toString(((TaskRetrieval)t).getUsersProgress(user)));
            if (t instanceof TaskFluid) b.append(Arrays.toString(((TaskFluid)t).getUsersProgress(user)));
            if (t instanceof TaskCrafting) b.append(Arrays.toString(((TaskCrafting)t).getUsersProgress(user)));
            if (t instanceof TaskHunt) b.append(((TaskHunt)t).getUsersProgress(user));
        }
        return b.toString();
    }

    static JsonObject detail(UUID key, UUID user) throws ActionProblem {
        IQuest q = quest(key);
        JsonObject j = title(key,user);
        j.addProperty("line", lineFor(key));
        if (masked(q,user)) {
            j.addProperty("description", "此节点保留原地图位置，任务书隐藏了具体内容。");
            return j;
        }
        QuestText.DESCRIPTION.put(j, key, q.getProperty(DESC));
        j.addProperty("stamp", stamp(q,user));
        j.addProperty("auto", q.getProperty(AUTO_CLAIM));
        j.addProperty("repeat", q.getProperty(REPEAT_TIME));
        j.addProperty("unlocked", q.isUnlocked(user));
        j.addProperty("completed", q.isComplete(user));
        j.addProperty("claimed", q.getRewards().size() > 0 && q.hasClaimed(user));
        boolean supported = !q.getProperty(GLOBAL) && !q.getProperty(SIMULTANEOUS);
        j.addProperty("canClaim", supported && claimable(q, user));
        j.addProperty("logic", q.getProperty(LOGIC_TASK).name());
        j.addProperty("prerequisite", q.getProperty(LOGIC_QUEST).name());
        NBTTagCompound info = q.getCompletionInfo(user);
        if (info != null) j.addProperty("timestamp", info.getLong("timestamp"));
        JsonArray pre = new JsonArray(), tasks = new JsonArray(), rewards = new JsonArray();
        for (UUID req : q.getRequirements()) {
            JsonObject row = title(req,user);
            row.addProperty("line", lineFor(req));
            row.addProperty("kind", q.getRequirementType(req).name());
            pre.add(row);
        }
        for (DBEntry<ITask> e : q.getTasks().getEntries()) {
            ITask task = e.getValue();
            JsonObject row = new JsonObject();
            row.addProperty("index", e.getID());
            row.addProperty("type", task.getFactoryID().toString());
            row.addProperty("done", task.isComplete(user));
            row.addProperty("optional", task.ignored(user));
            row.addProperty("consume", supported && !task.ignored(user) && consumes(task));
            JsonArray values = new JsonArray();
            if (task instanceof TaskRetrieval) {
                TaskRetrieval t = (TaskRetrieval)task;
                items(values, t.requiredItems, t.getUsersProgress(user));
                row.addProperty("any", t.requireOnlyOneItem);
            } else if (task instanceof TaskCrafting) {
                TaskCrafting t = (TaskCrafting)task;
                items(values, t.requiredItems, t.getUsersProgress(user));
            } else if (task instanceof TaskFluid) {
                TaskFluid t = (TaskFluid)task;
                int[] counts = t.getUsersProgress(user);
                for (int i=0; i<counts.length; i++) {
                    FluidStack f = t.requiredFluids.get(i);
                    values.add(new JsonPrimitive(f.getFluid().getName() + " · " + counts[i] + "/" + f.amount + " mB"));
                }
            } else if (task instanceof TaskHunt) {
                TaskHunt t = (TaskHunt)task;
                values.add(new JsonPrimitive(t.idName + " · " + t.getUsersProgress(user) + "/" + t.required
                    + (t.ignoreNBT ? "" : " · 需要特定实体数据")));
            } else if (task instanceof TaskMeeting) {
                TaskMeeting t = (TaskMeeting)task;
                values.add(new JsonPrimitive(t.idName + " ×" + t.amount + " · 半径 " + t.range + " · 远征会面尚未开放"));
            } else if (task instanceof TaskLocation) {
                TaskLocation t = (TaskLocation)task;
                values.add(new JsonPrimitive((t.hideInfo ? "隐藏位置" : t.name + " · 维度 " + t.dim + " · "
                    + t.x + ", " + t.y + ", " + t.z + " · 半径 " + t.range) + " · 远征到访尚未开放"));
            }
            row.add("values", values);
            tasks.add(row);
        }
        for (DBEntry<IReward> e : q.getRewards().getEntries()) {
            IReward r = e.getValue();
            JsonObject row = new JsonObject();
            row.addProperty("index", e.getID());
            row.addProperty("type", r.getFactoryID().toString());
            row.addProperty("disabled", BQ_Settings.noRewards && !((AbstractReward)r).isIgnoreDisabled());
            JsonArray values = new JsonArray();
            if (r instanceof RewardChoice) items(values, ((RewardChoice)r).choices, null);
            if (r instanceof RewardItem) items(values, ((RewardItem)r).items, null);
            if (r instanceof RewardXP) {
                RewardXP xp = (RewardXP)r;
                values.add(new JsonPrimitive(xp.amount + (xp.levels ? " 级" : " 点经验")));
            }
            if (r instanceof RewardQuestCompletion) {
                UUID linked = ((RewardQuestCompletion)r).questNum;
                values.add(new JsonPrimitive("完成 " + title(linked,user).get("name").getAsString()));
            }
            row.add("values", values);
            rewards.add(row);
        }
        j.add("requires", pre);
        j.add("tasks", tasks);
        j.add("rewards", rewards);
        return j;
    }

    private static void items(JsonArray out, List<BigItemStack> stacks, int[] counts) {
        int n = 0;
        for (BigItemStack s : stacks) {
            String label = QuestEngine.oreName(s);
            if (label.isEmpty()) {
                net.minecraft.item.ItemStack item = s.getBaseStack();
                try { label = GtnhI18n.item(item.copy()); }
                catch (RuntimeException | LinkageError invalidTooltip) {
                    label = item == null ? "未注册物品" :
                        net.minecraft.item.Item.itemRegistry.getNameForObject(item.getItem()) + "@" + item.getItemDamage();
                }
            }
            out.add(new JsonPrimitive(label + (counts == null ? " ×" : " · " + counts[n++] + "/") + s.stackSize));
        }
    }
}
