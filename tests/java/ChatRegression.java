package dev.liooil.gtnhwebterminal;

import java.util.*;
import java.util.concurrent.*;

import com.google.gson.*;
import com.mojang.authlib.GameProfile;

import net.minecraft.command.*;
import net.minecraft.command.server.*;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.*;
import net.minecraftforge.common.ForgeHooks;
import static net.minecraftforge.common.MinecraftForge.EVENT_BUS;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.eventhandler.Event;
import serverutils.ranks.Ranks;

import dev.liooil.gtnhwebterminal.AuthService.PlayerSession;
import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;

/** Runs against the patched vanilla command manager, with a local-only Forge bus and memory channel. */
public class ChatRegression {
    static final MinecraftServer server = MinecraftServer.instance = new MinecraftServer();
    static final AuthService auth = new AuthService(new WebTerminalRuntime());
    static final PlayerSession user = login("Alex"), other = login("Alex"), peer = login("Bea");
    static PlayerSession login(String name) {
        try { return auth.offlineLogin(name); }
        catch (AuthService.AuthProblem e) { throw new AssertionError(e); }
    }
    static ChatService chat;
    static int invoked, completed, unsupported;

    static class RankHelp extends CommandHelp implements serverutils.ranks.ICommandWithPermission {
        public String serverutilities$getPermissionNode(){return "help";}
    }

    static class ModCommand extends CommandBase {
        public String getCommandName() { return "fixture"; }
        static String usage="fixture sub";
        public String getCommandUsage(ICommandSender sender) {
            assert sender instanceof EntityPlayerMP;
            if (usage == null) throw new IllegalStateException("broken help");
            return usage;
        }
        public boolean canCommandSenderUseCommand(ICommandSender sender) {
            if (!(sender instanceof EntityPlayerMP)) unsupported++;
            return super.canCommandSenderUseCommand(sender);
        }
        public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
            assert sender == server.players.live && sender.getPlayerCoordinates().posX == 5;
            completed++;
            return Arrays.asList("sub", "sub", "other", "C:\\private\\key");
        }
        public void processCommand(ICommandSender sender, String[] args) {
            assert sender == server.players.live;
            invoked++;
            sender.addChatMessage(new ChatComponentText("§aonly me"));
            sender.addChatMessage(new ChatComponentText("C:\\private\\key"));
        }
    }

    static void reset() {
        chat = new ChatService(server, auth);
        ForgeHooks.observer = chat::onChat;
        ForgeHooks.cancel = false;
        EVENT_BUS.observer = chat::onCommand;
        EVENT_BUS.cancel = false;
        EVENT_BUS.rewrite = null;
    }
    static JsonObject call(String type, String text) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("type", type);
        body.addProperty("text", text);
        body.addProperty("name", "forged");
        return chat.request(user,body);
    }
    static JsonObject poll(PlayerSession who,long cursor) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("type","poll");
        body.addProperty("after",cursor);
        return chat.request(who,body);
    }
    static void refused(String text,int status) throws Exception {
        try { call("send",text); throw new AssertionError(text); }
        catch (ActionProblem e) { assert e.status == status : e.getMessage(); }
    }
    static void flush() {
        server.players.live.net.runPendingTasks();
        chat.flush();
    }

    static void register(String mode) throws Exception {
        server.commands = new ServerCommandManager();
        reset();
        // Check actual CommandHelp.addChatMessage delivery independently of WT's filtered index.
        ChatCommands sender = new ChatCommands(server,chat,user,new GameProfile(user.uuid,user.name),null);
        assert server.commands.executeCommand(sender,"/help")==1;
        var field = ChatCommands.class.getDeclaredField("replies");
        field.setAccessible(true);
        assert ((List<?>)field.get(sender)).size()>1;
        System.out.println("Vanilla /help replies via addChatMessage: "+field.get(sender));
        if ("pack".equals(mode)) {
            Class<?> fix=Class.forName("com.matthewprenger.helpfixer.HelpFixer");
            fix.getMethod("serverStarting",FMLServerStartingEvent.class)
                .invoke(fix.getConstructor().newInstance(),new FMLServerStartingEvent());
            assert server.commands.getCommands().get("help").getClass().getName().equals(fix.getName()+"$1");
        } else server.commands.registerCommand(new RankHelp());
        Map<String,ICommand> table=server.commands.getCommands();
        assert table.get("help") instanceof CommandHelp && table.get("help").getClass()!=CommandHelp.class;
        assert table.get("?")==table.get("help");
        assert table.get("list").getClass()==CommandListPlayers.class;
        assert table.get("msg")==table.get("tell") && table.get("w")==table.get("tell");
        System.out.println("Registration source: "+mode);
        new ChatCommands(server,chat,user,new GameProfile(user.uuid,user.name),null).logRegistration();
        server.commands.registerCommand(new ModCommand());
        server.commands.registerCommand(new rwg2.commands.RwgBugInfoCommand());
        server.commands.registerCommand(new glowredman.amazingtrophies.CommandTrophy());
    }

    static void query(String command,String expected) throws Exception {
        reset();
        call("send",command);
        String response=poll(user,0).toString();
        assert response.contains(expected) && !response.contains("Vanished") : response;
        assert poll(peer,0).getAsJsonArray("messages").size()==0;
    }

    static void queryPolicy() throws Exception {
        query("/list","Alex, Bea");
        query("/msg Vanished private","找不到在线玩家");
        query("/time query day","主世界天数 2");
        query("/time query daytime","日内刻 13");
        query("/time query gametime","78901");
        query("/gamerule keepInventory","keepInventory = false");
        query("/rwg_buginfo","rwg-info");
        query("/trophy list","trophy catalog");
        reset(); refused("/trophy award Alex",400);
        reset(); assert call("complete","/trophy ").toString().contains("list");
        var board=server.worldServers[0].getScoreboard();
        var visible=board.addScoreObjective("public",net.minecraft.scoreboard.IScoreObjectiveCriteria.field_96641_b);
        var secret=board.addScoreObjective("hidden",net.minecraft.scoreboard.IScoreObjectiveCriteria.field_96641_b);
        board.func_96530_a(1,visible);
        board.func_96529_a("Alex",visible).setScorePoints(14);
        board.func_96529_a("Vanished",visible).setScorePoints(75);
        board.func_96529_a("Bea",secret).setScorePoints(45);
        query("/scoreboard objectives list","public");
        assert !poll(user,0).toString().contains("hidden");
        query("/scoreboard players list","Alex");
        assert !poll(user,0).toString().contains("Bea");
        query("/scoreboard players list Alex","public = 14");
        query("/scoreboard players list Vanished","没有该玩家");
        reset(); assert call("complete","/time q").toString().contains("query");
        reset(); assert !call("complete","/time ").toString().contains("set");
        reset(); assert call("complete","/gamerule keep").toString().contains("keepInventory");
        reset(); assert call("complete","/scoreboard objectives ").toString().contains("list");
        for(String command:List.of("/time set night","/gamerule keepInventory true","/scoreboard players set Alex public 9",
            "/scoreboard objectives add hidden dummy","/rwg_buginfo reload")){
            reset(); refused(command,400);
        }
        query("/gamerule keepInventory","keepInventory = false");
        query("/scoreboard players list Alex","public = 14");
        for(String command:List.of("/tp Bea","/stop","/save-off","/op Alex","/give Alex stone")){
            reset(); refused(command,409);
        }
        for(String command:List.of("/kick Bea","/whitelist list","/seed","/save-all","/ban Bea")){
            reset(); refused(command,403);
        }
        server.players.op=true;
        server.level=2;
        query("/seed","7654321");
        reset(); refused("/ban Bea",403);
        reset(); assert !call("complete","/").toString().contains("/save-all");
        server.level=3;
        reset(); EVENT_BUS.cancel=true; call("send","/ban Bea");
        assert poll(user,0).toString().contains("取消");
        reset(); refused("/save-all",403);
        reset(); assert call("complete","/whitelist ").toString().contains("remove");
        server.level=4;
        reset(); assert call("complete","/").toString().contains("/save-all");
        reset(); refused("/banlist ips",400);
        reset(); refused("/whitelist op Alex",400);
        reset(); refused("/stop",409);
        server.players.op=false;
        assert unsupported==0 : unsupported;
    }

    static void broadcast(String line,String expected) throws Exception {
        int before=server.players.sent.size();
        call("send",line);
        chat.flush();chat.flush();
        assert server.players.sent.size()==before+1;
        String actual=server.players.sent.remove(before);
        assert actual.contains(expected) : actual;
        for (PlayerSession who : List.of(user,other,peer)) {
            JsonArray rows=poll(who,0).getAsJsonArray("messages");
            assert rows.size()==1 : rows;
            JsonObject row=rows.get(0).getAsJsonObject();
            assert row.get("type").getAsString().equals("chat") && row.get("text").getAsString().equals(actual) : row;
            assert row.get("uuid").getAsString().equals(user.uuid.toString());
            assert poll(who,1).getAsJsonArray("messages").size()==0;
        }
    }

    static String feedback(String command, String type) throws Exception {
        call("send",command);
        if (server.players.live != null) flush();
        JsonArray rows=poll(user,0).getAsJsonArray("messages");
        assert rows.size()==1 : rows;
        JsonObject row=rows.get(0).getAsJsonObject();
        assert row.get("type").getAsString().equals(type) && !row.has("uuid") : row;
        return row.get("text").getAsString();
    }

    static Map<String,String> descriptions(String prefix) throws Exception {
        reset();
        JsonObject result=call("complete",prefix);
        JsonArray words=result.getAsJsonArray("options"), notes=result.getAsJsonArray("descriptions");
        assert words.size()==notes.size() : result;
        Map<String,String> map=new HashMap<>();
        for(int i=0;i<words.size();i++){
            String word=words.get(i).getAsString(), note=notes.get(i).getAsString();
            assert !note.isBlank() && note.length()<=24 && !ChatService.sensitive(note) : result;
            assert map.put(word,note)==null;
        }
        return map;
    }

    static void ae2() throws Exception {
        reset();
        assert feedback("/ae2 list","command").equals(appeng.server.AECommand.LIST);
        reset(); refused("/ae2 bogus",400);
        reset(); refused("/ae2 toggleFullAccess",400);
        reset(); refused("/ae2 list extra",400);
        reset(); EVENT_BUS.cancel=true; feedback("/ae2 list","error");
        reset(); appeng.server.AECommand.broken=true;
        assert feedback("/ae2 list","error").contains("permission denied");
        appeng.server.AECommand.broken=false;
        reset(); assert call("complete","/ae2 ").getAsJsonArray("options").toString().equals("[\"list\"]");
        assert descriptions("/a").get("/ae2").equals("AE2 子命令清单");
    }

    static void webPresence() throws Exception {
        PlayerSession one=login("Cora"), two=login("Cora"), third=login("Dawn");
        PlayerSession hidden=login("Vanished"), sameName=login("vanished"), renamed=login("HiddenAlt");
        EntityPlayerMP invisible=new EntityPlayerMP();
        invisible.profile=new GameProfile(renamed.uuid,"Vanished");
        server.players.playerEntityList.add(invisible);
        reset();
        String full=feedback("/list uuids","command");
        assert full.equals("在线玩家 4 · Alex, Bea, Cora（仅网页）, Dawn（仅网页）") : full;
        reset(); assert !call("complete","/msg ").toString().contains("Cora");
        assert feedback("/tell Cora hello","error").contains("找不到");
        server.players.op=true;
        reset(); assert !call("complete","/kick ").toString().contains("Dawn");
        assert feedback("/kick Dawn","error").contains("找不到");
        reset(); assert !call("complete","/mute ").toString().contains("Dawn");
        assert feedback("/mute Dawn","error").contains("找不到");
        reset(); assert !call("complete","/whitelist add ").toString().contains("Dawn");
        server.players.op=false;
        auth.logout(two);
        auth.logout(third);
        reset(); assert feedback("/list","command").equals("在线玩家 3 · Alex, Bea, Cora（仅网页）");
        var last=PlayerSession.class.getDeclaredField("lastSeenMillis");
        last.setAccessible(true);
        last.setLong(one,System.currentTimeMillis()-21000);
        assert auth.sessionFromCookieHeader("unrelated="+one.id)==null;
        reset(); assert feedback("/list","command").equals("在线玩家 2 · Alex, Bea");
        String cookie=AuthService.SESSION_COOKIE+"="+one.id;
        assert auth.sessionFromCookieHeader(cookie)==one;
        reset(); assert feedback("/list","command").contains("Cora（仅网页）");
        var expires=PlayerSession.class.getDeclaredField("expiresAt");
        expires.setAccessible(true);
        expires.setLong(one,System.currentTimeMillis()-1);
        reset(); assert !feedback("/list","command").contains("Cora");
        assert auth.sessionFromCookieHeader(cookie)==null;
        server.players.playerEntityList.clear();
        invisible.net.finish();
        auth.logout(hidden); auth.logout(sameName); auth.logout(renamed);
        String[] visible=server.names;
        server.names=new String[0];
        reset(); assert feedback("/list","command").equals("在线玩家 2 · Alex（仅网页）, Bea（仅网页）");
        server.names=visible;
    }

    public static void main(String[] args) throws Exception {
        register(args[0]);
        reset();
        refused(" ",400); refused("/",400); refused("x".repeat(101),400);
        refused("§a",400); refused("a\nb",400); refused("\ud800",400);
        call("send","  hello  world  ");
        refused("repeat",429);
        assert server.players.sent.equals(List.of("<Alex> hello world")) : server.players.sent;
        assert poll(other,0).getAsJsonArray("messages").size()==1;
        assert poll(other,1).getAsJsonArray("messages").size()==0;
        assert !poll(other,0).toString().contains("forged");
        server.players.allowed=false; refused("go",403); server.players.allowed=true;
        reset(); refused("/fixture",409);
        reset(); refused("/GTWEB",403);
        reset(); refused("/msg @a surprise",400);
        queryPolicy();
        reset(); refused("/say hello",403);
        reset(); server.players.op=true;
        assert call("complete","/").toString().contains("/say");
        call("send","/list uuids");
        assert poll(user,0).toString().contains("Alex, Bea") && !poll(user,0).toString().contains("Vanished");
        assert poll(other,0).getAsJsonArray("messages").size()==0;
        reset(); broadcast("/say server notice","server notice");
        server.players.op=false;
        reset();
        JsonArray roots=call("complete","/").getAsJsonArray("options");
        for(String name:List.of("/help","/?","/list","/me","/msg","/w","/tell","/time","/gamerule","/scoreboard","/rwg_buginfo"))
            assert roots.toString().contains(new JsonPrimitive(name).toString()) : roots;
        assert !roots.toString().contains("fixture") && !roots.toString().contains("/say");
        call("send","/help");
        String first=poll(user,0).toString();
        assert first.contains("1/2") && first.contains("/list") && first.contains("/help") : first;
        assert !first.contains("fixture") && !first.contains("命令已处理");
        assert poll(other,0).getAsJsonArray("messages").size()==0;
        reset(); assert call("complete","/li").getAsJsonArray("options").toString().equals("[\"/list\"]");
        call("send","/HELP 1");
        assert poll(user,0).toString().contains("1/2");
        reset(); assert call("complete","/help ").toString().contains("2");
        call("send","/? 2");
        assert poll(user,0).toString().contains("2/2") && poll(user,0).toString().contains("/w");
        reset(); assert call("complete","/? m").toString().contains("msg");
        call("send","/help msg");
        assert poll(user,0).toString().contains("/msg") && poll(user,0).toString().contains("/tell");
        reset(); call("send","/help 99");
        assert poll(user,0).toString().contains("error");
        reset(); assert call("complete","/fixture ").getAsJsonArray("options").size()==0;
        reset();
        assert call("complete","/msg B").toString().contains("Bea");
        assert unsupported==0 : unsupported;
        reset(); broadcast("/me waves","Alex waves");
        reset(); EVENT_BUS.rewrite="new"; broadcast("/me old text","Alex new text");
        reset(); EVENT_BUS.cancel=true; call("send","/me cancelled");
        assert poll(user,0).toString().contains("取消") && poll(peer,0).getAsJsonArray("messages").size()==0;
        reset(); call("send","/me");
        assert poll(user,0).toString().contains("error") && poll(peer,0).getAsJsonArray("messages").size()==0;
        assert server.players.sent.size()==1;
        reset(); call("send","/w Bea private");
        assert poll(user,0).toString().contains("error") && poll(peer,0).getAsJsonArray("messages").size()==0;
        ICommand originalHelp=server.commands.getCommands().get("help");
        server.commands.registerCommand(new RankHelp());
        Ranks.INSTANCE.result=Event.Result.DENY;
        reset(); refused("/?",403);
        assert !call("complete","/").toString().contains("/help");
        Ranks.INSTANCE.result=Event.Result.DEFAULT;
        server.commands.registerCommand(originalHelp);
        assert unsupported==0 : unsupported;
        server.commands.registerCommand(new appeng.server.AECommand());
        server.commands.registerCommand(new serverutils.command.tp.CmdWarp());
        server.commands.registerCommand(new buildcraft.core.lib.commands.RootCommand());
        server.commands.registerCommand(forestry.core.commands.Forestry.command());
        server.commands.registerCommand(new serverutils.command.CmdMute());
        ae2();
        reset(); feedback("/buildcraft version","error");
        reset(); feedback("/forestry version","error");
        reset(); refused("/missingCommand",400);
        Map<String,String> notes=descriptions("/");
        assert notes.get("/tell").equals(notes.get("/msg")) && notes.get("/tell").equals(notes.get("/w"));
        assert notes.get("/help").equals(notes.get("/?"));
        assert notes.get("/trophy").equals("已注册奖杯目录") && notes.get("/warp").equals("传送点清单");
        assert notes.get("/time").equals("查询主世界时间") && notes.get("/list").contains("在线玩家");
        var types=WebCommand.class.getDeclaredField("types");
        types.setAccessible(true);
        for(WebCommand kind:WebCommand.values()) for(Object impl:(List<?>)types.get(kind)){
            String note=CommandDescriptions.web(kind,(String)impl);
            assert !note.equals("网页可用命令") && !note.isBlank() && note.length()<=24 : impl;
        }
        webPresence();
        reset();
        var target=server.players.live=new EntityPlayerMP();
        target.profile=new GameProfile(UUID.randomUUID(),"Bea");
        target.mcServer=server;
        call("send","/msg Bea private-note");
        flush();
        assert target.net.readOutbound() instanceof S02PacketChat;
        assert poll(user,0).toString().contains("private-note");
        assert poll(other,0).getAsJsonArray("messages").size()==0;
        target.net.finish();
        reset();
        var player=server.players.live=new EntityPlayerMP();
        player.profile=new GameProfile(user.uuid,user.name);
        player.mcServer=server;
        server.players.playerEntityList.add(player);
        ae2();
        reset(); feedback("/missingCommand","error");
        reset(); feedback("/forestry version","error");
        reset(); feedback("/buildcraft version","error");
        PlayerSession visitor=login("Visitor");
        reset();
        assert feedback("/list uuids","command").equals("在线玩家 3 · Alex, Bea, Visitor（仅网页）");
        reset(); EVENT_BUS.cancel=true; feedback("/list","error");
        reset(); player.denyList=true;
        assert !feedback("/list","error").contains("Visitor");
        player.denyList=false;
        auth.logout(visitor);
        reset();
        ForgeHooks.onServerChatEvent(player,"from game",new ChatComponentTranslation("chat.type.text","Alex","from game"));
        chat.flush();
        assert poll(other,0).toString().contains("from game");
        call("send","live");
        flush();
        assert poll(other,1).getAsJsonArray("messages").size()==1;
        assert server.players.sent.get(1).equals("<[Alex]> live");
        reset(); call("send","/help"); flush();
        assert poll(user,0).getAsJsonArray("messages").size()>1 : poll(user,0);
        assert poll(other,0).getAsJsonArray("messages").size()==0;
        reset(); ForgeHooks.cancel=true; refused("muted",403); flush();
        assert server.players.sent.size()==2 && poll(user,0).get("seq").getAsLong()==0;
        reset();
        assert call("complete","/fixture ").getAsJsonArray("options").size()==0 && completed==0;
        call("send","/fixture"); flush();
        assert invoked==0 && poll(user,0).toString().contains("error") : poll(user,0);
        reset(); player.op=true;
        assert CommandDescriptions.liveName("gamerule").contains("修改");
        assert CommandDescriptions.liveName("home").contains("返回");
        assert CommandDescriptions.liveName("salisarcana-list-research").contains("研究");
        ModCommand.usage="commands.fixture.usage";
        assert descriptions("/fi").get("/fixture").equals("查询 模组参数");
        for (String bad:Arrays.asList(null,"commands.unknown.usage","/fixture","C:\\private\\file","/tmp/token",
            "/fixture /somewhere/private","x".repeat(200))) {
            ModCommand.usage=bad;
            assert descriptions("/fi").get("/fixture").equals("游戏内命令") : bad;
        }
        ModCommand.usage="fixture sub";
        reset();
        assert call("complete","/fi").toString().contains("/fixture");
        reset(); assert call("complete","/fixture ").getAsJsonArray("options").size()==2 && completed==1;
        player.addChatMessage(new ChatComponentText("before"));
        call("send","/fixture sub");
        player.addChatMessage(new ChatComponentText("afterwards"));
        flush();
        String privateLog = poll(user,0).toString();
        assert invoked==1 && privateLog.contains("only me") && !privateLog.contains("§")
            && !privateLog.contains("private") && !privateLog.contains("before") && !privateLog.contains("afterwards") : privateLog;
        assert poll(other,0).getAsJsonArray("messages").size()==0;
        assert player.net.readOutbound() instanceof S02PacketChat;
        assert player.net.pipeline().context(CommandFeedback.class)==null;
        for (int i=0;i<300;i++) chat.presence(player,true);
        assert poll(user,1).get("gap").getAsBoolean();
        assert poll(user,0).getAsJsonArray("messages").size()==256;
        reset();
        assert poll(user,0).get("seq").getAsLong()==0;
        ServerTasks queue=new ServerTasks(true);
        queue.endTick(queue.status());
        var executor=Executors.newSingleThreadExecutor();
        try {
            Future<?> result=executor.submit(()->queue.submit(()->call("send","/fixture sub"),3000,queue.worldRunId+":0"));
            long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(queue.pending()==0 && System.nanoTime()<limit) Thread.yield();
            assert queue.pending()==1;
            queue.sample(true);
            try { result.get(); throw new AssertionError(); }
            catch(ExecutionException e){ assert ((ServerTasks.Refused)e.getCause()).code.equals("WORLD_PAUSED"); }
            queue.sample(false);queue.endTick(queue.status());queue.drain();queue.drain();
            assert invoked==1 && queue.pending()==0;
        } finally { executor.shutdownNow(); }
        player.net.finish();
        System.out.println("PASS chat, cancellation, rate, history, command permissions, completion, packet scope and pause");
    }
}

class Tags { static final String VERSION="fixture"; }
class Config {
    static int sessionHours=12;
    static String microsoftClientId="";
}
class WebTerminalRuntime {
    final ServerTasks tasks;
    WebTerminalRuntime(){this(false);}
    WebTerminalRuntime(boolean integrated){tasks=new ServerTasks(integrated);}
    MinecraftServer server(){return ChatRegression.server;}
    <T> T callOnServerThread(Callable<T> task,long timeout) throws TimeoutException,ExecutionException,InterruptedException {
        try {return task.call();} catch(Exception e){throw new ExecutionException(e);}
    }
}
class GtnhI18n {
    static String name(String key){return "commands.fixture.usage".equals(key)?"§b/fixture  查询\n 模组参数":key;}
}
class ServerActions {
    static class ActionProblem extends Exception {
        final int status;
        ActionProblem(int n,String text){super(text);status=n;}
    }
    static String requireString(JsonObject body,String key){return body.get(key).getAsString();}
}
class PlayerInventoryAccess {
    static EntityPlayerMP live(MinecraftServer server,UUID uuid) {
        EntityPlayerMP player=server.players.live;
        return player!=null && uuid.equals(player.getUniqueID()) ? player:null;
    }
}
abstract class CommandGtWeb extends CommandBase {}
class GtnhWebTerminal {
    static final GtnhWebTerminal LOG=new GtnhWebTerminal();
    boolean isDebugEnabled(){return false;}
    void debug(String message,Object data){}
    boolean printed;
    void error(String message,Throwable error) { throw new AssertionError(error); }
    void info(String message,String name,UUID uuid) {}
    void info(String format,int size,Object bindings){
        if (!printed) System.out.println("WT command bindings ("+size+" keys): "+bindings);
        printed=true;
    }
}
