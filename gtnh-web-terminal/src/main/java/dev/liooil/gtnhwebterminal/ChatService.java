package dev.liooil.gtnhwebterminal;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import dev.liooil.gtnhwebterminal.AuthService.PlayerSession;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Owned by one logical server. The HTTP threads never touch the log or a player. */
public final class ChatService {
    private static final int LIMIT = 256;
    private static final Pattern PATH = Pattern.compile(
        "(?i)(?:[a-z]:[\\\\/]|\\\\\\\\|file:/|/(?:home|users|root|var|tmp|srv|opt|etc|mnt|data)/|(?:^|\\s)\\.{1,2}[\\\\/])");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202a-\\u202e\\u2066-\\u2069]");
    private final MinecraftServer server;
    final AuthService auth;
    private final Thread serverThread = Thread.currentThread();
    private final ArrayDeque<Line> history = new ArrayDeque<>();
    private final ArrayDeque<ServerChatEvent> pending = new ArrayDeque<>();
    private final ArrayDeque<CommandFeedback> feedback = new ArrayDeque<>();
    private final Map<UUID, long[]> limits = new LinkedHashMap<>(16, .75f, true);
    private long sequence;
    private boolean loggedCommands;
    private ChatCommands liveDispatch;

    ChatService(MinecraftServer server, AuthService auth) {
        this.server = server;
        this.auth = auth;
    }

    private static final class Line {
        final long seq;
        final PlayerSession recipient;
        final JsonObject data = new JsonObject();

        Line(long seq, String type, UUID uuid, String name, String text, PlayerSession recipient) {
            this.seq = seq;
            this.recipient = recipient;
            data.addProperty("seq", seq);
            data.addProperty("time", System.currentTimeMillis());
            data.addProperty("type", type);
            if (recipient == null) data.addProperty("uuid", uuid.toString());
            data.addProperty("name", name);
            data.addProperty("text", text);
        }
    }

    private void append(String type, UUID uuid, String name, String text, PlayerSession recipient) {
        if (text == null || text.isEmpty()) return;
        String clean = CONTROL.matcher(text.replaceAll("§.", "")).replaceAll(" ");
        if (recipient != null && sensitive(clean)) clean = "反馈含本地路径，已隐藏，请在游戏中查看。";
        if (clean.length() > 512) clean = clean.substring(0, 511) + "…";
        if (history.size() == LIMIT) history.removeFirst();
        history.addLast(new Line(++sequence, type, uuid, name, clean, recipient));
    }

    static boolean sensitive(String text) { return PATH.matcher(text).find(); }

    static String plain(IChatComponent component) {
        try { return component.getUnformattedText(); }
        catch (RuntimeException | LinkageError ignored) { return "无法显示这条游戏消息"; }
    }

    void reply(PlayerSession session, String text, boolean error) {
        append(error ? "error" : "command", session.uuid, session.name, text, session);
    }

    void broadcast(PlayerSession session, IChatComponent message) {
        append("chat", session.uuid, session.name, plain(message), null);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onCommand(CommandEvent event) {
        if (Thread.currentThread() != serverThread) return;
        if (event.sender instanceof ChatCommands) ((ChatCommands) event.sender).observe(event);
        else if (liveDispatch != null) liveDispatch.observeLive(event);
    }

    void presence(EntityPlayer player, boolean joined) {
        String name = player.getCommandSenderName();
        append("system", player.getUniqueID(), name, name + (joined ? " 加入了游戏" : " 离开了游戏"), null);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onChat(ServerChatEvent event) {
        if (Thread.currentThread() != serverThread || event.player.mcServer != server) return;
        // Inspect cancellation and the final component after all listeners, including other LOWEST handlers.
        if (pending.size() == LIMIT) pending.removeFirst();
        pending.addLast(event);
    }

    void flush() {
        while (!pending.isEmpty()) {
            ServerChatEvent event = pending.removeFirst();
            if (!event.isCanceled() && event.component != null)
                append("chat", event.player.getUniqueID(), event.username, plain(event.component), null);
        }
        for (Iterator<CommandFeedback> it = feedback.iterator(); it.hasNext();)
            if (it.next().publish(this)) it.remove();
    }

    private JsonObject poll(JsonObject request, PlayerSession session) throws ActionProblem {
        JsonElement cursor = request.get("after");
        if (cursor == null || !cursor.isJsonPrimitive() || !cursor.getAsJsonPrimitive().isNumber()
            || !cursor.getAsString().matches("[0-9]{1,18}")) throw new ActionProblem(400, "无效的聊天序号");
        long after = cursor.getAsLong();
        if (after > sequence) throw new ActionProblem(409, "聊天记录已重置，请重新登录");
        JsonObject result = new JsonObject();
        JsonArray rows = new JsonArray();
        for (Line line : history)
            if (line.seq > after && (line.recipient == null || line.recipient == session)) rows.add(line.data);
        result.addProperty("gap", after > 0 && after < sequence - history.size());
        result.addProperty("seq", sequence);
        result.add("messages", rows);
        return result;
    }

    private void throttle(UUID uuid, boolean sending) throws ActionProblem {
        long now = System.nanoTime();
        long[] times = limits.computeIfAbsent(uuid, key -> new long[2]);
        if (limits.size() > 4096) limits.remove(limits.keySet().iterator().next());
        int i = sending ? 0 : 1;
        if (times[i] != 0 && now - times[i] < (sending ? 800_000_000L : 120_000_000L))
            throw new ActionProblem(429, "操作太快，请稍候再试");
        times[i] = now;
    }

    static boolean valid(String text) {
        if (text.length() > 100 || CONTROL.matcher(text).find()) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!ChatAllowedCharacters.isAllowedCharacter(c) || Character.isLowSurrogate(c)) return false;
            if (Character.isHighSurrogate(c)
                && (++i == text.length() || !Character.isLowSurrogate(text.charAt(i)))) return false;
        }
        return true;
    }

    JsonObject request(PlayerSession session, JsonObject request) throws ActionProblem {
        String type = ServerActions.requireString(request, "type");
        ServerConfigurationManager players = server.getConfigurationManager();
        GameProfile profile = new GameProfile(session.uuid, session.name);
        if (players.func_152608_h().func_152702_a(profile) || !players.func_152607_e(profile))
            throw new ActionProblem(403, "当前身份已无法进入服务器");
        if ("poll".equals(type)) return poll(request, session);
        boolean send = "send".equals(type);
        if (!send && !"complete".equals(type)) throw new ActionProblem(400, "未知的聊天操作");
        String raw = ServerActions.requireString(request, "text");
        if (!valid(raw)) throw new ActionProblem(400, "最多 100 个字符，不可含换行、控制符或颜色码");
        String text = send ? raw.trim().replaceAll(" +", " ") : raw;
        if (text.isEmpty() || text.matches("[\\p{Z}\\p{Cf}]+") || (send && "/".equals(text)))
            throw new ActionProblem(400, "请输入消息或命令");
        if (!send && !text.startsWith("/")) throw new ActionProblem(400, "命令以 / 开头");
        throttle(session.uuid, send);

        EntityPlayerMP live = PlayerInventoryAccess.live(server, session.uuid);
        if (live != players.func_152612_a(session.name) || live != null && (!session.name.equals(live.getCommandSenderName())
            || live.playerNetServerHandler == null || live.playerNetServerHandler.playerEntity != live
            || !live.playerNetServerHandler.netManager.isChannelOpen()))
            throw new ActionProblem(409, "游戏玩家身份或连接已变化，请刷新后再试");
        if (live != null && live.func_147096_v() == EntityPlayer.EnumChatVisibility.HIDDEN)
            throw new ActionProblem(403, "游戏中已关闭聊天");
        JsonObject result = new JsonObject();
        result.addProperty("online", live != null);
        if (text.startsWith("/")) {
            ChatCommands commands = new ChatCommands(server, this, session, profile, live);
            if (!loggedCommands) {
                loggedCommands = true;
                commands.logRegistration();
            }
            if (!send) commands.complete(text, result);
            else {
                if (feedback.size() >= 64) throw new ActionProblem(503, "命令反馈繁忙，请稍后再试");
                liveDispatch = live == null ? null : commands;
                try {
                    CommandFeedback capture = commands.execute(text);
                    if (capture != null) feedback.addLast(capture);
                } finally {
                    liveDispatch = null;
                }
            }
        } else {
            IChatComponent display = live == null ? new ChatComponentText(session.name) : live.func_145748_c_();
            ChatComponentTranslation component =
                new ChatComponentTranslation("chat.type.text", display, ForgeHooks.newChatWithLinks(text));
            if (live != null) {
                component = ForgeHooks.onServerChatEvent(live.playerNetServerHandler, text, component);
                if (component == null) throw new ActionProblem(403, "服务器已取消这条消息");
            }
            players.sendChatMsgImpl(component, false);
            // ServerChatEvent requires a real connected player. Never construct a surrogate entity.
            if (live == null) broadcast(session, component);
        }
        return result;
    }
}
