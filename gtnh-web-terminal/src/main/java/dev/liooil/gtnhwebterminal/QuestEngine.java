package dev.liooil.gtnhwebterminal;

import static betterquesting.api.properties.NativeProps.*;
import static dev.liooil.gtnhwebterminal.ServerActions.requireInt;
import static dev.liooil.gtnhwebterminal.ServerActions.requireString;

import java.util.*;
import java.util.concurrent.TimeUnit;
import com.google.gson.JsonObject;
import betterquesting.api2.cache.QuestCache;
import betterquesting.api.questing.IQuest;
import betterquesting.api.questing.tasks.ITask;
import betterquesting.api.questing.rewards.*;
import betterquesting.api.storage.BQ_Settings;
import betterquesting.api.utils.BigItemStack;
import betterquesting.api.utils.ItemComparison;
import betterquesting.api2.storage.DBEntry;
import betterquesting.handlers.SaveLoadHandler;
import betterquesting.questing.QuestDatabase;
import betterquesting.questing.party.PartyManager;
import bq_standard.NBTReplaceUtil;
import bq_standard.rewards.*;
import bq_standard.tasks.*;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fluids.*;

/** Server thread only. BQ owns all progress; events and detached inventory edits live for one call. */
final class QuestEngine {
    static final QuestDatabase DB = QuestDatabase.INSTANCE;
    static final SaveLoadHandler IO = SaveLoadHandler.INSTANCE;
    private static final Map<UUID, Long> wakes = new HashMap<>();
    private final UUID user;
    private final String name;
    private final MinecraftServer server;
    private final List<UUID> members = new ArrayList<>();
    private PlayerInventoryAccess.Handle handle;
    private final Set<UUID> dirty = new HashSet<>();
    private final Map<UUID, Set<UUID>> changes = new HashMap<>();
    private final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1500);
    private final long now = System.currentTimeMillis();
    private QuestEngine(MinecraftServer server, UUID user, String name) throws ActionProblem {
        this.server = server;
        this.user = user;
        this.name = name;
        if (user == null || !Config.allowProgression) throw new ActionProblem(403, "任务系统未开放");
        if (DB.isEmpty() || !IO.ensurePlayerProgressLoaded(user) || IO.hasFailedProgressRead(user))
            throw new ActionProblem(503, "任务库或玩家进度不可读");
    }

    private void writable() throws ActionProblem {
        members.add(user);
        DBEntry<betterquesting.api.questing.party.IParty> party = PartyManager.INSTANCE.getParty(user);
        if (party != null) for (UUID id : party.getValue().getMembers()) if (!members.contains(id)) members.add(id);
        if (!IO.ensurePlayerProgressLoaded(members)) throw conflict("队伍进度未能完整加载");
        for (UUID id : members) if (IO.hasFailedProgressRead(id)) throw conflict("队伍进度不可读");
        handle = PlayerInventoryAccess.open(server, user, name);
        if (!handle.exists) throw conflict("请先在网页建立背包");
        if (PlayerInventoryAccess.questPending(handle)) throw conflict("有未确认的任务交易，请核对存档");
        PlayerInventoryAccess.checkHostReceipt(server, handle);
    }

    static void clear() {
        wakes.clear();
        QuestView.clear();
    }

    private static long deadline(IQuest q, UUID id) {
        if (q.getProperty(REPEAT_TIME) < 0 || !q.hasClaimed(id)) return Long.MAX_VALUE;
        NBTTagCompound info = q.getCompletionInfo(id);
        if (info == null || info.getBoolean("rewardForfeited") || info.getLong("timestamp") <= 0)
            return Long.MAX_VALUE;
        return QuestRules.due(info.getLong("timestamp"), q.getProperty(REPEAT_TIME), q.getProperty(REPEAT_REL));
    }

    private static void arm(UUID id, long time) {
        if (time != Long.MAX_VALUE) wakes.merge(id, time, Math::min);
    }

    // Only timers armed by actual progression are processed. Reads never schedule mutations.
    static void tick(MinecraftServer server) {
        long now = System.currentTimeMillis();
        UUID due = null;
        for (Map.Entry<UUID,Long> entry : wakes.entrySet()) {
            if (entry.getValue() <= now) { due = entry.getKey(); break; }
        }
        if (due == null) return;
        wakes.remove(due);
        // No background progression outside a running workshop. Explicit actions recheck elapsed cooldowns.
        if (!PlotClaims.claimed(server, due)) return;
        try {
            QuestEngine run = new QuestEngine(server, due, due.toString());
            run.writable();
            for (IQuest q : DB.values()) {
                if (q.getProperty(REPEAT_TIME) >= 0 && !q.getProperty(GLOBAL) && !q.getProperty(SIMULTANEOUS)
                    && IO.canUseQuestProgress(q))
                    run.cooldown(q);
            }
            run.flush();
        } catch (ActionProblem e) {
            if (e.status != 409) GtnhWebTerminal.LOG.warn("Quest cooldown for {}", due, e);
        }
    }

    private void cooldown(IQuest q) {
        long end = deadline(q,user);
        if (end <= now) {
            q.resetUser(user, false);
            changed(user, q);
        } else arm(user, end);
    }

    static ActionProblem conflict(String message) { return new ActionProblem(409, message); }

    static UUID id(String value) throws ActionProblem {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equals(value)) return id;
        } catch (IllegalArgumentException ignored) {}
        throw new ActionProblem(400, "无效任务标识");
    }

    static IQuest quest(UUID key) throws ActionProblem {
        IQuest q = DB.get(key);
        if (q == null) throw new ActionProblem(404, "任务不存在");
        if (!IO.canUseQuestProgress(q)) throw new ActionProblem(503, "任务数据不可用");
        return q;
    }

    static boolean targets(IQuest q, UUID id) {
        int count = 0, size = 0;
        for (DBEntry<ITask> e : q.getTasks().getEntries()) {
            ITask t = e.getValue();
            if (t.ignored(id)) continue;
            size++;
            if (t.isComplete(id)) count++;
        }
        return count > 0 && q.getProperty(LOGIC_TASK).getResult(count, size);
    }

    static boolean claimable(IQuest q, UUID id) {
        NBTTagCompound info = q.getCompletionInfo(id);
        return info != null && info.getLong("timestamp") > 0 && q.getRewards().size() > 0 && !q.hasClaimed(id)
            && !info.getBoolean("rewardForfeited") && (q.getProperty(REPEAT_TIME) < 0 || targets(q, id));
    }

    static boolean working(IQuest q, UUID id) {
        NBTTagCompound info = q.getCompletionInfo(id);
        return info == null || (q.getProperty(REPEAT_TIME) >= 0 && !info.getBoolean("claimed")
            && info.getLong("timestamp") == 0);
    }

    static String state(IQuest q, UUID id) {
        if (!IO.canUseQuestProgress(q)) return "error";
        NBTTagCompound info = q.getCompletionInfo(id);
        if (info != null && info.getBoolean("rewardForfeited")) return "forfeited";
        if (claimable(q, id)) return "ready";
        if (working(q, id)) return q.isUnlocked(id) ? "active" : "locked";
        if (q.getProperty(REPEAT_TIME) >= 0) return "cooldown";
        return q.getRewards().size() == 0 ? "complete" : "claimed";
    }

    static JsonObject request(MinecraftServer server, UUID user, String name, JsonObject in, String type)
        throws ActionProblem {
        QuestEngine run = new QuestEngine(server, user, name);
        if (type.equals("quest.detail")) return run.detail(id(requireString(in, "id")));
        if (type.equals("quest.lines") || type.equals("quest.map") || type.equals("quest.state"))
            return QuestView.read(type, in, user);
        if (!type.equals("quest.check") && !type.equals("quest.submit") && !type.equals("quest.claim"))
            throw new ActionProblem(400, "未知任务操作");
        UUID key = id(requireString(in, "id"));
        IQuest q = quest(key);
        if (QuestView.masked(q, user)) throw new ActionProblem(403, "任务内容未公开");
        run.writable();
        if (q.getProperty(GLOBAL) || q.getProperty(SIMULTANEOUS)) throw conflict("暂不支持此类任务的提交");
        if (!run.stamp(q).equals(requireString(in, "stamp"))) throw conflict("任务或背包已变化，请核对最新状态");
        QuestView.invalidate(user);
        boolean committed = false;
        try {
            if (type.equals("quest.claim")) {
                run.claim(key, q, in);
            } else {
                if (!q.isUnlocked(user) || !working(q, user)) throw conflict("任务未解锁或已完成");
                int index = requireInt(in, "index");
                ITask t = q.getTasks().getValue(index);
                if (t == null || t.isComplete(user) || t.ignored(user)) throw conflict("目标不存在、可跳过或已达成");
                if (type.equals("quest.check") && t instanceof TaskCheckbox) {
                    run.record(q, t, null, true);
                    run.completeIfReady(q);
                    run.flush();
                } else if (type.equals("quest.submit") && consumes(t)) run.inventory(key, t, true);
                else throw conflict("不支持的目标操作");
            }
            // claim/submit have already persisted the trade and cleared its marker.
            // A newly unlocked objective or a tooltip must never reverse that receipt.
            committed = true;
            run.advanceAndFlush(new QuestEvents(), type.equals("quest.submit") ? q : null);
            JsonObject detail = run.detail(key);
            detail.addProperty("committed", true);
            return detail;
        } catch (ActionProblem | RuntimeException | LinkageError failure) {
            boolean pending = PlayerInventoryAccess.questPending(run.handle);
            if (!committed && !pending && run.dirty.isEmpty()) throw failure;
            GtnhWebTerminal.LOG.warn("Quest {} {} for {} (committed={}, pending={})", type, key, user,
                committed, pending, failure);
            JsonObject receipt = new JsonObject();
            receipt.addProperty("id", key.toString());
            receipt.addProperty("committed", committed);
            receipt.addProperty("pending", pending);
            receipt.addProperty("questWarning", (committed ? "本次操作已提交，后续任务同步未确认"
                : pending ? "背包已写入，任务交易待核对" : "任务进度已变更，保存待核对")
                + (pending ? "，请联系服主核对存档" : "") + "，请勿重复提交");
            return receipt;
        }
    }

    private JsonObject detail(UUID key) throws ActionProblem {
        JsonObject out = QuestView.detail(key, user);
        if (out.has("stamp")) out.addProperty("stamp", stamp(quest(key)));
        return out;
    }

    private String stamp(IQuest q) throws ActionProblem {
        String base = QuestView.stamp(q, user);
        if (server == null || !working(q, user)) return base;
        for (DBEntry<ITask> entry : q.getTasks().getEntries()) {
            ITask task = entry.getValue();
            if (!consumes(task) || task.isComplete(user) || task.ignored(user)) continue;
            PlayerInventoryAccess.Handle snapshot = handle == null ? PlayerInventoryAccess.open(server, user, name) : handle;
            if (!snapshot.exists) return base;
            StringBuilder slots = new StringBuilder();
            for (int i = 0; i < PlayerInventoryAccess.MAIN_SIZE; i++)
                slots.append('/').append(SlotStamp.of(snapshot.inventory.mainInventory[i]));
            return base + "/" + UUID.nameUUIDFromBytes(slots.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return base;
    }

    static void advance(MinecraftServer server, UUID user, String name, QuestEvents events) throws ActionProblem {
        QuestEngine run = new QuestEngine(server, user, name);
        run.writable();
        run.advanceAndFlush(events, null);
    }

    private void advanceAndFlush(QuestEvents events, IQuest submitted) throws ActionProblem {
        try {
            if (submitted != null) completeIfReady(submitted);
            process(events);
        } catch (ActionProblem | RuntimeException | LinkageError failure) {
            // Preserve earlier progress if a later objective fails. Never clear/replay a pending trade.
            if (!PlayerInventoryAccess.questPending(handle) && !dirty.isEmpty() && System.nanoTime() < deadlineNanos) {
                try { flush(); }
                catch (ActionProblem | RuntimeException | LinkageError save) { failure.addSuppressed(save); }
            }
            throw failure;
        }
        flush();
    }

    // The first pass receives the action once. Later passes see only inventory and chain rewards.
    private void process(QuestEvents events) throws ActionProblem {
        if (!events.take()) return;
        Set<UUID> settled = new HashSet<>();
        List<UUID> automatic = new ArrayList<>();
        List<UUID> candidates = new ArrayList<>();
        Set<UUID> completed = new HashSet<>();
        // Only use the snapshot to prune impossible candidates. BQ still decides actual unlocks.
        for (Map.Entry<UUID,IQuest> entry : DB.entrySet()) {
            IQuest q = entry.getValue();
            if (q.getProperty(GLOBAL) || q.getProperty(SIMULTANEOUS)) continue;
            if (q.getProperty(REPEAT_TIME) >= 0 && IO.canUseQuestProgress(q)) cooldown(q);
            if (q.getProperty(AUTO_CLAIM)) automatic.add(entry.getKey());
            if (q.isComplete(user)) completed.add(entry.getKey());
            if (!completed.contains(entry.getKey()) || q.getProperty(REPEAT_TIME) >= 0) candidates.add(entry.getKey());
        }
        for (int pass = 0; pass <= candidates.size(); pass++) {
            boolean changed = false;
            List<UUID> active = new ArrayList<>();
            for (UUID key : candidates) {
                IQuest q = DB.get(key);
                if (!q.getProperty(LOCKED_PROGRESS) && !q.getRequirements().isEmpty()
                    && !q.getProperty(LOGIC_QUEST).getResult(0, q.getRequirements().size())
                    && Collections.disjoint(completed, q.getRequirements())) continue;
                if (IO.canUseQuestProgress(q) && working(q, user)
                    && (q.getProperty(LOCKED_PROGRESS) || q.isUnlocked(user))) active.add(key);
            }
            for (UUID key : active) {
                IQuest q = quest(key);
                for (DBEntry<ITask> e : q.getTasks().getEntries()) {
                    ITask t = e.getValue();
                    if (t.isComplete(user) || t.ignored(user)) continue;
                    if (t instanceof TaskRetrieval || t instanceof TaskFluid) {
                        if (!consumes(t) || (auto(t) && q.isUnlocked(user))) inventory(key, t, false);
                    } else if (pass == 0 && t instanceof TaskCrafting) craft(q, (TaskCrafting)t, events);
                    else if (pass == 0 && t instanceof TaskHunt) hunt(q, (TaskHunt)t, events.killType(user),events.killSource());
                }
                changed |= completeIfReady(q);
                if (q.isComplete(user)) completed.add(key);
            }
            for (UUID key : automatic) {
                IQuest q = DB.get(key);
                if (!IO.canUseQuestProgress(q) || !claimable(q, user) || !settled.add(key)) continue;
                try {
                    claim(key, q, new JsonObject());
                    for (DBEntry<IReward> e : q.getRewards().getEntries()) {
                        if (e.getValue() instanceof RewardQuestCompletion)
                            completed.add(((RewardQuestCompletion)e.getValue()).questNum);
                    }
                    changed = true;
                } catch (ActionProblem failure) {
                    if (failure.status != 409 || PlayerInventoryAccess.questPending(handle)) throw failure;
                    // No room or choice needed. Leave the reward available for manual collection.
                }
            }
            if (!changed) break;
        }
    }

    private boolean completeIfReady(IQuest q) {
        boolean completed = false;
        for (UUID member : members) {
            if (working(q, member) && q.isUnlocked(member) && targets(q, member)) {
                completion(q, member);
                completed = true;
            }
        }
        return completed;
    }

    private void completion(IQuest q, UUID member) {
        NBTTagCompound info = new NBTTagCompound();
        info.setLong("timestamp", now);
        info.setBoolean("claimed", false);
        q.setCompletionInfo(member, info);
        changed(member, q);
        arm(member, deadline(q,member));
    }

    private void changed(UUID member, IQuest q) {
        IO.addDirtyPlayers(member);
        dirty.add(member);
        QuestView.invalidate(member);
        UUID key = DB.lookupKey(q);
        if (key != null) changes.computeIfAbsent(member, ignored -> new HashSet<>()).add(key);
    }

    private void record(IQuest q, ITask task, Object value, boolean satisfied) {
        for (UUID member : members) {
            if (task.isComplete(member) || !working(q, member)) continue;
            Object progress = value;
            boolean done = satisfied;
            if (!member.equals(user) && task instanceof TaskHunt && value != null) {
                TaskHunt hunt = (TaskHunt)task;
                int n = Math.min(hunt.required, hunt.getUsersProgress(member) + 1);
                progress = n;
                done = n >= hunt.required;
            }
            QuestProgress.merge(task, member, progress, done);
            changed(member, q);
        }
    }

    // Each party member keeps previous credit. A shared delivery adds only the new delta.
    private void recordCounts(IQuest q, ITask task, int[] before, int[] after, int[] need, boolean any, boolean delta, boolean group) {
        for (UUID member : members) {
            if (task.isComplete(member) || !working(q, member)) continue;
            int[] result = after;
            if (!member.equals(user)) {
                int[] existing;
                if (task instanceof TaskCrafting) existing = ((TaskCrafting)task).getUsersProgress(member);
                else if (task instanceof TaskFluid) existing = ((TaskFluid)task).getUsersProgress(member);
                else existing = ((TaskRetrieval)task).getUsersProgress(member);
                result = after.clone();
                for (int i = 0; i < existing.length; i++) {
                    if (delta) result[i] = (int)Math.min(need[i], (long)existing[i] + after[i] - before[i]);
                    else if (!group && existing[i] >= need[i]) result[i] = need[i];
                }
            }
            QuestProgress.merge(task, member, result, QuestRules.met(result, need, any));
            changed(member, q);
        }
    }

    static boolean consumes(ITask t) {
        return t instanceof TaskRetrieval && ((TaskRetrieval)t).consume || t instanceof TaskFluid && ((TaskFluid)t).consume;
    }

    private static boolean auto(ITask t) {
        return t instanceof TaskRetrieval ? ((TaskRetrieval)t).autoConsume : ((TaskFluid)t).autoConsume;
    }

    // BQ's presence predicate expands wildcard entries via client-only Item.getSubItems.
    static String oreName(BigItemStack stack) {
        String name = stack.getOreDict();
        return name == null ? "" : name;
    }

    static boolean match(BigItemStack requirement, ItemStack actual, boolean ignore, boolean partial) {
        return ItemComparison.StackMatch(requirement.getBaseStack(), actual, !ignore, partial)
            || (!oreName(requirement).isEmpty() && ItemComparison.OreDictionaryMatch(requirement.getOreIngredient(),
                requirement.GetTagCompound(), actual, !ignore, partial));
    }

    private static int[] amounts(List<BigItemStack> items) {
        return items.stream().mapToInt(item -> item.stackSize).toArray();
    }

    private void craft(IQuest q, TaskCrafting task, QuestEvents events) {
        if (events.crafts.isEmpty() && events.smelt == null) return;
        int[] have = task.getUsersProgress(user).clone(), need = amounts(task.requiredItems);
        List<ItemStack> outputs = new ArrayList<>();
        if (task.allowCraft) outputs.addAll(events.crafts);
        if (task.allowSmelt && events.smelt != null) outputs.add(events.smelt);
        int added = 0;
        for (ItemStack output : outputs) added += QuestRules.allocate(output.stackSize, have, need,
            i -> match(task.requiredItems.get(i), output, task.ignoreNBT, task.partialMatch), false);
        if (added > 0) recordCounts(q, task, task.getUsersProgress(user), have, need, false, true, false);
    }

    private void hunt(IQuest q, TaskHunt task, Class<?> enemy, String source) {
        if (enemy == null || task.required <= 0 || (!task.ignoreNBT && !task.targetTags.hasNoTags())
            || !(task.damageType.isEmpty() || task.damageType.equalsIgnoreCase(source))) return;
        Class<?> target = net.minecraft.entity.EntityList.stringToClassMapping.get(task.idName);
        String registered = net.minecraft.entity.EntityList.classToStringMapping.get(enemy);
        if (target == null || registered == null || (task.subtypes ? !target.isAssignableFrom(enemy)
            : target != enemy || !task.idName.equals(registered))) return;
        int count = Math.min(task.required, task.getUsersProgress(user) + 1);
        record(q, task, count, count >= task.required);
    }

    private void inventory(UUID key, ITask task, boolean manual) throws ActionProblem {
        IQuest q = quest(key);
        boolean debit = consumes(task);
        BackpackTxn bag = debit ? new BackpackTxn(server, handle) : null;
        // BQ inspects the whole InventoryPlayer. Never debit worn equipment or mod-only slots.
        ItemStack[] slots;
        if (debit) slots = bag.slots;
        else {
            ItemStack[] main = handle.inventory.mainInventory, armor = handle.inventory.armorInventory;
            slots = Arrays.copyOf(main, main.length + armor.length);
            System.arraycopy(armor, 0, slots, main.length, armor.length);
        }
        int[] have, need, prior;
        boolean any = false;
        if (task instanceof TaskRetrieval) {
            TaskRetrieval t = (TaskRetrieval)task;
            prior = t.getUsersProgress(user);
            need = amounts(t.requiredItems);
            have = QuestRules.initial(prior, need, debit, t.groupDetect);
            any = t.requireOnlyOneItem;
            for (int slot = 0; slot < slots.length; slot++) {
                ItemStack stack = slots[slot];
                if (stack == null) continue;
                int n = QuestRules.allocate(stack.stackSize, have, need,
                    i -> match(t.requiredItems.get(i), stack, t.ignoreNBT, t.partialMatch), any);
                if (debit && (stack.stackSize -= n) == 0) slots[slot] = null;
                if (any && QuestRules.met(have, need, true)) break;
            }
        } else {
            TaskFluid t = (TaskFluid)task;
            prior = t.getUsersProgress(user);
            need = t.requiredFluids.stream().mapToInt(f -> f.amount).toArray();
            have = QuestRules.initial(prior, need, debit, t.groupDetect);
            for (int slot = 0; slot < slots.length; slot++) {
                ItemStack stack = slots[slot];
                if (stack == null) continue;
                ItemStack one = stack.copy();
                one.stackSize = 1;
                IFluidContainerItem tank = one.getItem() instanceof IFluidContainerItem
                    ? (IFluidContainerItem)one.getItem() : null;
                FluidStack f = tank == null ? FluidContainerRegistry.getFluidForFilledItem(one) : tank.getFluid(one);
                if (f == null || f.amount <= 0) continue;
                for (int i = 0; i < need.length; i++) {
                    FluidStack expected = t.requiredFluids.get(i);
                    if (have[i] >= need[i] || f.getFluid() != expected.getFluid()
                        || (!t.ignoreNbt && !f.isFluidEqual(expected))) continue;
                    int n = (int)Math.min(need[i] - have[i], (long)f.amount * stack.stackSize);
                    if (debit) {
                        int units = tank == null ? n / f.amount : 1;
                        if (units == 0) break;
                        ItemStack empty;
                        if (tank == null) {
                            empty = FluidContainerRegistry.drainFluidContainer(one);
                            n = units * f.amount;
                        } else {
                            FluidStack drained = tank.drain(one, Math.min(n, f.amount), true);
                            if (drained == null || drained.amount <= 0 || drained.amount > n
                                || drained.getFluid() != expected.getFluid()
                                || (!t.ignoreNbt && !drained.isFluidEqual(expected))) break;
                            n = drained.amount;
                            empty = one;
                        }
                        if ((stack.stackSize -= units) == 0) slots[slot] = null;
                        if (empty != null) {
                            empty.stackSize = units;
                            bag.add(empty);
                        }
                    }
                    have[i] += n;
                    break;
                }
            }
        }
        boolean done = QuestRules.met(have, need, any);
        if (Arrays.equals(prior, have) && !done) {
            if (manual) throw conflict("没有可提交的物品或足量流体");
            return;
        }
        if (debit && (Arrays.equals(prior, have) || !QuestRules.valid(prior, need))) throw conflict("没有有效的新交付");
        if (debit) {
            checkBudget();
            bag.quest(0, 0, "submit/" + key, false);
        }
        boolean group = task instanceof TaskRetrieval ? ((TaskRetrieval)task).groupDetect : ((TaskFluid)task).groupDetect;
        recordCounts(q, task, prior, have, need, any, debit, group);
        if (debit) finishTrade();
    }

    private void grant(BackpackTxn bag, BigItemStack reward) throws ActionProblem {
        for (ItemStack stack : reward.copy().getCombinedStacks()) {
            if (stack.hasTagCompound()) {
                NBTTagCompound tag = NBTReplaceUtil.replaceStrings(stack.getTagCompound(), "VAR_NAME", name);
                stack.setTagCompound(NBTReplaceUtil.replaceStrings(tag, "VAR_UUID", user.toString()));
            }
            bag.add(stack);
        }
    }

    private void claim(UUID key, IQuest q, JsonObject in) throws ActionProblem {
        if (!claimable(q, user)) throw conflict("奖励不可领或已领取");
        BackpackTxn bag = new BackpackTxn(server, handle);
        int levels = 0, points = 0;
        List<IQuest> links = new ArrayList<>();
        for (DBEntry<IReward> e : q.getRewards().getEntries()) {
            IReward r = e.getValue();
            if (BQ_Settings.noRewards && !((AbstractReward)r).isIgnoreDisabled()) continue;
            if (r instanceof RewardItem) {
                for (BigItemStack item : ((RewardItem)r).items) grant(bag, item);
            } else if (r instanceof RewardChoice) {
                String field = "choice" + e.getID();
                if (!in.has(field)) throw conflict("请为每组奖励选择一项");
                int index = requireInt(in, field);
                List<BigItemStack> choices = ((RewardChoice)r).choices;
                if (index < 0 || index >= choices.size()) throw conflict("奖励选项无效");
                grant(bag, choices.get(index));
            } else if (r instanceof RewardXP) {
                RewardXP xp = (RewardXP)r;
                if (xp.levels) levels = Math.addExact(levels, xp.amount);
                else points = Math.addExact(points, xp.amount);
            } else if (r instanceof RewardQuestCompletion) {
                IQuest linked = quest(((RewardQuestCompletion)r).questNum);
                if (linked.getProperty(GLOBAL) || linked.getProperty(SIMULTANEOUS))
                    throw conflict("不支持此类联动任务");
                links.add(linked);
            } else throw conflict("奖励类型不受支持");
        }
        List<UUID> recipients = drethic.questbook.config.QBConfig.syncQuestRewards ? members : Collections.singletonList(user);
        for (UUID member : recipients) {
            if (!claimable(q, member)) throw conflict("队伍领奖进度不一致，请刷新");
        }
        checkBudget();
        bag.quest(levels, points, "claim/" + key, true);
        for (UUID member : recipients) {
            for (IQuest linked : links) {
                if (linked.isComplete(member)) continue;
                completion(linked, member);
            }
            q.setClaimed(member, Math.max(now, System.currentTimeMillis()));
            arm(member, deadline(q,member));
            changed(member, q);
        }
        finishTrade();
    }

    private void checkBudget() throws ActionProblem {
        if (deadlineNanos - System.nanoTime() < TimeUnit.MILLISECONDS.toNanos(200))
            throw new ActionProblem(503, "任务处理超时，未开始新交易");
    }

    private void finishTrade() throws ActionProblem {
        flush();
        PlayerInventoryAccess.finishQuest(server, handle);
    }

    private void flush() throws ActionProblem {
        try {
            for (UUID id : dirty) {
                net.minecraft.entity.player.EntityPlayerMP player = PlayerInventoryAccess.live(server, id);
                if (player == null) continue;
                Set<UUID> keys = changes.getOrDefault(id, Collections.emptySet());
                try {
                    QuestCache cache = (QuestCache) player.getExtendedProperties(QuestCache.LOC_QUEST_CACHE.toString());
                    if (cache != null) {
                        for (UUID key : keys) cache.markQuestDirty(key);
                        cache.updateCache(player);
                    } else betterquesting.network.handlers.NetQuestSync.sendSync(player, keys, false, true, true);
                } catch (RuntimeException | LinkageError failure) {
                    GtnhWebTerminal.LOG.warn("BQ client refresh deferred for {}", id, failure);
                }
            }
            // The first Future may belong to an older snapshot. One shared deadline for both
            // barriers and the whole party, never one full HTTP timeout per member.
            for (int pass = 0; pass < 2; pass++) {
                List<java.util.concurrent.Future<Void>> saves = new ArrayList<>();
                for (UUID id : dirty) saves.add(IO.savePlayerProgress(id));
                for (java.util.concurrent.Future<Void> save : saves)
                    save.get(Math.max(0L, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
            }
            dirty.clear();
            changes.clear();
        } catch (Exception e) {
            IO.addDirtyPlayers(dirty);
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            GtnhWebTerminal.LOG.error("Unconfirmed quest save for {}", user, e);
            throw new ActionProblem(503, "任务存档未确认，请核对，勿重复提交");
        }
    }
}
