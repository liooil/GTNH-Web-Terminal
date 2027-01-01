package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.authlib.GameProfile;

import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandManager;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.server.CommandBroadcast;
import net.minecraft.command.server.CommandEmote;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.server.management.UserListOpsEntry;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraftforge.event.CommandEvent;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.Event;
import dev.liooil.gtnhwebterminal.AuthService.PlayerSession;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
import serverutils.ranks.ICommandWithPermission;
import serverutils.ranks.Ranks;

/** Always dispatch as the live player when present. Only known player-independent implementations
 * may receive the restricted ICommandSender: some mods treat every non-player as the console. */
final class ChatCommands implements ICommandSender {
    private static final int HELP_ROWS = 8;
    private static boolean ae2(ICommand command) {
        return command != null && "appeng.server.AECommand".equals(command.getClass().getName());
    }
    final WebQueries queries;
    private final MinecraftServer server;
    private final ChatService chat;
    private final PlayerSession session;
    private final GameProfile profile;
    private final EntityPlayerMP live;
    private final ICommandManager manager;
    private final List<String> replies = new ArrayList<>();
    private CommandEvent event;
    private ICommand publicBranch;

    ChatCommands(MinecraftServer server, ChatService chat, PlayerSession session, GameProfile profile, EntityPlayerMP live) {
        this.server = server;
        this.chat = chat;
        this.session = session;
        this.profile = profile;
        this.live = live;
        manager = server.getCommandManager();
        queries = new WebQueries(server, profile.getName());
    }

    // Once per world, after mod registration. No player names, command arguments or message content.
    void logRegistration() {
        Map<String, ICommand> table = manager.getCommands();
        Map<String, String> entries = new TreeMap<>();
        for (String name : Arrays.asList("help", "?", "list", "me", "say", "tell", "msg", "w")) {
            ICommand command = table.get(name);
            entries.put(name, command == null ? "-" : command.getClass().getName());
        }
        if (GtnhWebTerminal.LOG.isDebugEnabled()) {
            Map<String, String> all = new TreeMap<>();
            table.forEach((key, cmd) -> all.put(key, cmd.getClass().getName()));
            GtnhWebTerminal.LOG.debug("WT command registry {}", all);
        }
        GtnhWebTerminal.LOG.info("WT command bindings ({} keys): {}", table.size(), entries);
    }

    private boolean supported(ICommand command) {
        if (command == null || command instanceof CommandGtWeb) return false;
        if (live != null) return command.canCommandSenderUseCommand(live);
        WebCommand kind = WebCommand.of(command);
        // Reject unrelated implementations before *any* mod permission or completion callbacks.
        if (kind == null || denied(command)) return false;
        if (kind.publicQuery() || kind.publicBranch()) return true;
        return command.canCommandSenderUseCommand(this);
    }

    private boolean denied(ICommand command) {
        return Loader.isModLoaded("serverutilities")
            && RankPermission.lookup(profile, command) == Event.Result.DENY;
    }

    List<String> visibleNames() { return queries.visibleNames(); }

    private void listPlayers() {
        List<String> names = queries.roster(chat.auth);
        // Web visitors don't consume game slots. Split between names before the per-line cap.
        StringBuilder line = new StringBuilder("在线玩家 " + names.size());
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            if (line.length() + 3 + name.length() > 512) {
                chat.reply(session, line.toString(), false);
                line.setLength(0);
            }
            if (line.length() > 0) line.append(i == 0 ? " · " : ", ");
            line.append(name);
        }
        chat.reply(session, line.toString(), false);
    }

    private String name(String text) {
        int end = text.indexOf(' ');
        String key = text.substring(1, end < 0 ? text.length() : end);
        return live != null && manager.getCommands().containsKey(key) ? key : key.toLowerCase(Locale.ROOT);
    }

    // CommandHandler.getPossibleCommands(sender, prefix) probes EVERY matching mod's permissions.
    // Some assume console privileges or log an error for each non-player. Filter the real map first.
    private List<String> webNames(String prefix) {
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, ICommand> entry : manager.getCommands().entrySet()) {
            String key = entry.getKey();
            ICommand command = entry.getValue();
            if (!key.startsWith(prefix) || !supported(command) || !ChatService.valid(key)
                || ChatService.sensitive(key)) continue;
            names.add(key);
        }
        return names;
    }

    private List<String> webArguments(ICommand command, String input) {
        String[] args = input.split(" ", -1);
        WebCommand kind = WebCommand.of(command);
        if (kind == WebCommand.HELP) {
            if (args.length != 1) return Collections.emptyList();
            List<String> names = webNames("");
            for (int page = pages(names); page > 0; page--) names.add(0, String.valueOf(page));
            names.removeIf(key -> !key.startsWith(input.toLowerCase(Locale.ROOT)));
            return names;
        }
        List<String> values = kind.arguments(this, command, args);
        if (values == null) return Collections.emptyList();
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String value : values)
            if (value != null && value.toLowerCase(Locale.ROOT).startsWith(prefix)) matches.add(value);
        return matches;
    }

    private static int pages(List<String> names) {
        return (names.size() + HELP_ROWS - 1) / HELP_ROWS;
    }

    private void usage(String key) {
        ICommand command = manager.getCommands().get(key);
        String canonical = command.getCommandName();
        String alias = key.equals(canonical) ? "" : "/" + key + " → ";
        addChatMessage(new ChatComponentText((alias + "/" + canonical + " " + WebCommand.of(command).syntax).trim()));
    }

    // Vanilla and HelpFixer both enumerate every mod command with a non-player sender. Only show
    // entries a web session can address, including registered aliases, never console-only help.
    private void help(String argument) {
        List<String> names = webNames("");
        Collections.sort(names);
        String key = argument.toLowerCase(Locale.ROOT);
        if (names.contains(key)) {
            usage(key);
            return;
        }
        int last = pages(names);
        int page = 1;
        if (!key.isEmpty()) {
            try { page = Integer.parseInt(key); }
            catch (NumberFormatException ignored) { page = 0; }
        }
        if (page < 1 || page > last) {
            chat.reply(session, "请输入 /help 1 至 /help " + last + "，或 /help 加网页命令名", true);
            return;
        }
        addChatMessage(new ChatComponentText("网页命令 " + page + "/" + last + " · 进入游戏后可查完整帮助"));
        for (int i = (page - 1) * HELP_ROWS; i < Math.min(page * HELP_ROWS, names.size()); i++)
            usage(names.get(i));
    }

    void complete(String text, JsonObject response) {
        JsonArray result = new JsonArray();
        JsonArray descriptions = new JsonArray();
        response.add("options", result);
        response.add("descriptions", descriptions);
        try {
            boolean names = text.indexOf(' ') < 0;
            List<String> candidates;
            if (names) {
                candidates = live == null ? webNames(name(text)) : manager.getPossibleCommands(live, text.substring(1));
            } else {
                // 1.7.10 CommandHandler checks permissions for names but NOT for argument completion.
                ICommand command = manager.getCommands().get(name(text));
                if (!supported(command)) return;
                candidates = live == null || ae2(command) ? webArguments(command, text.substring(text.indexOf(' ') + 1))
                    : manager.getPossibleCommands(live, text.substring(1));
            }
            if (candidates == null) return;
            Set<String> seen = new LinkedHashSet<>();
            for (String option : candidates) {
                if (option == null || option.isEmpty() || !ChatService.valid(option) || ChatService.sensitive(option))
                    continue;
                String word = names ? "/" + option : option;
                if (word.length() + text.lastIndexOf(' ') + 1 > 100 || !seen.add(word)) continue;
                String description = "";
                if (names) {
                    ICommand command = manager.getCommands().get(option);
                    if (command == null || live != null && !supported(command)) continue;
                    description = CommandDescriptions.describe(command, live);
                }
                result.add(new JsonPrimitive(word));
                descriptions.add(new JsonPrimitive(description));
                if (result.size() >= 64) break;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // A mod's completer may depend on a particular player, dimension or optional integration.
            response.add("options", new JsonArray());
            response.add("descriptions", new JsonArray());
        }
    }

    CommandFeedback execute(String text) throws ActionProblem {
        String key = name(text);
        ICommand command = manager.getCommands().get(key);
        if (command instanceof CommandGtWeb || "gtweb".equalsIgnoreCase(key))
            throw new ActionProblem(403, "请在游戏或控制台使用 /gtweb 管理命令");
        int space = text.indexOf(' ');
        String tail = space < 0 ? "" : text.substring(space + 1);
        String[] args = tail.isEmpty() ? new String[0] : tail.split(" ");
        if (ae2(command) && !WebCommand.MOD_LIST.accepts(args))
            throw new ActionProblem(400, "网页用法 /ae2 list");
        boolean list = WebCommand.of(command) == WebCommand.LIST;
        if (list && (args.length > 1 || args.length == 1 && !"uuids".equalsIgnoreCase(args[0])))
            throw new ActionProblem(400, "网页用法 /list");
        if (live == null) {
            if (command == null) throw new ActionProblem(400, "服务器没有注册此命令");
            WebCommand kind = WebCommand.of(command);
            if (kind == null) throw new ActionProblem(409, "此命令未开放给无实体发送者，请在游戏中使用");
            if (!supported(command)) throw new ActionProblem(403, "当前玩家无权使用此命令");
            // Vanilla tell treats non-player senders as selector-capable, unlike EntityPlayerMP.
            if (text.contains(" @")) throw new ActionProblem(400, "纯网页命令请直接填写在线玩家名");
            String hint = "网页用法 /" + key + " " + kind.syntax;
            if (kind == WebCommand.HELP) {
                help(tail);
                for (String reply : replies) chat.reply(session, reply, false);
            } else if (list) {
                listPlayers();
            } else if (kind.publicQuery()) {
                String result = queries.query(kind, args);
                if (result == null) throw new ActionProblem(400, hint);
                chat.reply(session, result, false);
            } else {
                if (!kind.accepts(args)) throw new ActionProblem(400, hint);
                if ((kind == WebCommand.TELL || kind == WebCommand.KICK || kind == WebCommand.MUTE) && args.length > 0
                    && visibleNames().stream().noneMatch(args[0]::equalsIgnoreCase)) {
                    chat.reply(session, "找不到在线玩家", true);
                    return null;
                }
                if (kind.publicBranch()) publicBranch = command;
                int count;
                try {
                    count = manager.executeCommand(this, "/" + key + (space < 0 ? "" : " " + tail));
                } finally {
                    publicBranch = null;
                }
                publish(command, count);
            }
            return null;
        }

        CommandFeedback capture = new CommandFeedback(live.playerNetServerHandler.netManager.channel(), session);
        int count = 0;
        try {
            // Keep native live permissions and Forge hooks. Never request UUIDs from vanilla.
            count = manager.executeCommand(live, list ? "/" + key : text);
        } finally {
            capture.finish(cancelled() ? 0 : count, ae2List(command, count));
        }
        if (list && (count > 0 || event != null)) {
            // Discard the captured vanilla list, including any privileged view of vanished players.
            if (count > 0 && event != null && event.command == command && !cancelled()) listPlayers();
            else chat.reply(session, cancelled() ? "服务器已取消此命令" : "无法确认在线名单", true);
            return null;
        }
        return capture;
    }

    void observeLive(CommandEvent current) {
        if (event != null || current.sender != live) return;
        event = current;
        if (ae2(current.command) && (current.parameters == null || !WebCommand.MOD_LIST.accepts(current.parameters)))
            current.setCanceled(true);
    }

    private boolean cancelled() {
        return event != null && (event.isCanceled() || event.exception != null);
    }

    private boolean ae2List(ICommand command, int count) {
        return count == 0 && ae2(command) && event != null && event.command == command && !cancelled()
            && event.parameters != null && WebCommand.MOD_LIST.accepts(event.parameters);
    }

    void observe(CommandEvent current) {
        if (event != null) return;
        event = current;
        publicBranch = null;
        // A listener may have changed list/get into a writable sibling before this LOWEST callback.
        WebCommand kind = WebCommand.of(current.command);
        if (kind == null || current.parameters == null || !kind.accepts(current.parameters))
            current.setCanceled(true);
    }

    private void publish(ICommand command, int count) {
        // Forge can return 1 for a cancelled command. Check the event after all listeners have run.
        boolean cancelled = cancelled();
        boolean success = count > 0 && !cancelled && event != null && event.command == command;
        boolean emote = command.getClass() == CommandEmote.class;
        boolean announcement = command.getClass() == CommandBroadcast.class;
        if (success && (emote || announcement) && event.parameters != null && event.parameters.length > 0) {
            // These two vanilla implementations call sendChatMsg directly, bypassing ServerChatEvent.
            // Mirror their final literal arguments once, without sending a second packet to the server.
            String body = String.join(" ", event.parameters);
            if (ChatService.valid(body) && !body.startsWith("@") && !body.contains(" @")) {
                chat.broadcast(session, new ChatComponentTranslation(emote ? "chat.type.emote" : "chat.type.announcement",
                    emote ? func_145748_c_() : getCommandSenderName(), new ChatComponentText(body)));
                for (String reply : replies) chat.reply(session, reply, false);
                return;
            }
        }
        if (replies.isEmpty())
            chat.reply(session, cancelled ? "服务器已取消此命令" : count <= 0
                ? "命令执行失败" : "未收到可确认的命令反馈，请在游戏内核对结果", true);
        boolean list = ae2List(command, count);
        for (String reply : replies) chat.reply(session, reply, !success && !CommandFeedback.listReply(list, reply));
    }

    @Override public String getCommandSenderName() { return profile.getName(); }
    @Override public IChatComponent func_145748_c_() { return new ChatComponentText(profile.getName()); }
    @Override public World getEntityWorld() { return server.worldServers[0]; }
    @Override public ChunkCoordinates getPlayerCoordinates() { return getEntityWorld().getSpawnPoint(); }
    @Override public void addChatMessage(IChatComponent message) {
        if (replies.size() < 32) replies.add(ChatService.plain(message));
    }

    @Override
    public boolean canCommandSenderUseCommand(int level, String command) {
        ICommand registered = manager.getCommands().get(command);
        if (denied(registered)) return false;
        // Only the prevalidated read branch, only the exact registered instance, only until
        // Forge dispatch. Never carry an elevated permission into child commands.
        if (publicBranch != null && publicBranch == registered) return true;
        // Match EntityPlayerMP, including its special cases and per-profile OP level. Never use session.op.
        if ("tell".equals(command) || "help".equals(command) || "me".equals(command)
            || ("seed".equals(command) && !server.isDedicatedServer())) return true;
        ServerConfigurationManager players = server.getConfigurationManager();
        if (!players.func_152596_g(profile)) return false;
        UserListOpsEntry entry = (UserListOpsEntry) players.func_152603_m().func_152683_b(profile);
        return (entry == null ? server.getOpPermissionLevel() : entry.func_152644_a()) >= level;
    }

    // Keep the optional mod's types out of the outer class. Its command handler mixin only checks
    // EntityPlayerMP, so consult the same permission node using the authenticated profile.
    private static final class RankPermission {
        static Event.Result lookup(GameProfile profile, ICommand command) {
            if (!(command instanceof ICommandWithPermission) || Ranks.INSTANCE == null) return Event.Result.DEFAULT;
            String node = ((ICommandWithPermission) command).serverutilities$getPermissionNode();
            if (node == null || node.isEmpty()) return Event.Result.DEFAULT;
            return Ranks.INSTANCE.getPermissionResult(profile, node, true);
        }
    }
}
