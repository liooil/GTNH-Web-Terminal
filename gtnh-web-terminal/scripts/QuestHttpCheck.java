package dev.liooil.gtnhwebterminal;

import betterquesting.api.utils.BigItemStack;
import betterquesting.questing.QuestInstance;
import bq_standard.rewards.RewardItem;
import bq_standard.tasks.TaskCheckbox;
import bq_standard.tasks.TaskRetrieval;
import com.google.gson.*;
import com.mojang.authlib.GameProfile;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;
import net.minecraft.item.*;
import net.minecraft.nbt.*;
import net.minecraftforge.oredict.OreDictionary;

/** In-memory exchange through the real handler and runtime's server-thread fast path. No listener. */
final class QuestHttpCheck {
    private final WebTerminalRuntime runtime;
    private final AuthService.PlayerSession session;

    private QuestHttpCheck(UUID player) throws Exception { this(player,false); }

    private QuestHttpCheck(UUID player, boolean integrated) throws Exception {
        var server = new net.minecraft.server.MinecraftServer();
        server.integrated = integrated;
        runtime = new WebTerminalRuntime(server);
        var thread = WebTerminalRuntime.class.getDeclaredField("serverThread");
        thread.setAccessible(true);
        thread.set(runtime, Thread.currentThread());
        var create = AuthService.class.getDeclaredMethod("newSession", GameProfile.class, boolean.class, boolean.class);
        create.setAccessible(true);
        session = (AuthService.PlayerSession)create.invoke(runtime.auth(), new GameProfile(player,"fixture"), false, true);
    }

    private static final class Exchange extends HttpExchange {
        final Headers request = new Headers(), response = new Headers();
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final InputStream body;
        int code;
        Exchange(JsonObject in) { body = new ByteArrayInputStream(in.toString().getBytes(StandardCharsets.UTF_8)); }
        public Headers getRequestHeaders() { return request; }
        public Headers getResponseHeaders() { return response; }
        String asset, endpoint="/api/v1/actions";
        public URI getRequestURI() { return URI.create(asset == null ? endpoint : asset); }
        public String getRequestMethod() { return asset == null ? "POST" : "GET"; }
        public InputStream getRequestBody() { return body; }
        public OutputStream getResponseBody() { return output; }
        public void sendResponseHeaders(int status, long length) { assert code==0; code=status; }
        public int getResponseCode() { return code; }
        public void close() {}
        public HttpContext getHttpContext() { return null; }
        public InetSocketAddress getRemoteAddress() { return null; }
        public InetSocketAddress getLocalAddress() { return null; }
        public String getProtocol() { return "HTTP/1.1"; }
        public Object getAttribute(String key) { return null; }
        public void setAttribute(String key, Object value) {}
        public void setStreams(InputStream in, OutputStream out) {}
        public HttpPrincipal getPrincipal() { return null; }
    }

    private JsonObject post(JsonObject in, UUID actor, int expected) throws Exception {
        return post(in, actor, expected, null, null);
    }

    private JsonObject post(JsonObject in, UUID actor, int expected, String stamp, String action) throws Exception {
        return post(in,actor,expected,stamp,action,false,true);
    }

    private JsonObject post(JsonObject in, UUID actor, int expected, String stamp, String action,
                            boolean chat, boolean authenticated) throws Exception {
        Exchange exchange = new Exchange(in);
        if (chat) exchange.endpoint = "/api/v1/chat";
        if (stamp!=null) exchange.request.set("X-GTWeb-Run",stamp);
        if (action!=null) exchange.request.set("X-GTWeb-Action",action);
        exchange.request.set("Content-Type","application/json");
        if (authenticated) exchange.request.set("Cookie", AuthService.SESSION_COOKIE+"="+session.id);
        if (actor!=null) exchange.request.set("X-GTWeb-Player",actor.toString());
        var handler = HttpApiServer.class.getDeclaredMethod("handleRequest",HttpExchange.class,boolean.class);
        handler.setAccessible(true);
        handler.invoke(runtime.http(),exchange,false);
        String json = exchange.output.toString(StandardCharsets.UTF_8);
        assert exchange.code==expected : exchange.code+" "+json;
        JsonObject response = new JsonParser().parse(json).getAsJsonObject();
        if (expected!=200) return response;
        assert response.get("ok").getAsBoolean();
        assert response.getAsJsonObject("actor").get("uuid").getAsString().equals(actor.toString());
        return response.getAsJsonObject("result");
    }

    private JsonObject action(String type, UUID id) throws Exception {
        JsonObject in = new JsonObject();
        in.addProperty("type","quest."+type);
        in.addProperty("id",id.toString());
        in.addProperty("index",0);
        in.addProperty("stamp",type.equals("submit") ? QuestEngine.request(runtime.server(),session.uuid,"fixture",in,"quest.detail")
            .get("stamp").getAsString() : QuestView.stamp(QuestEngine.DB.get(id),session.uuid));
        return in;
    }

    private static void ready(QuestInstance q, UUID player, RewardItem reward) {
        NBTTagCompound info = new NBTTagCompound();
        info.setLong("timestamp",123L);
        q.setCompletionInfo(player,info);
        q.getRewards().add(0,reward);
    }

    static void check(UUID player, Item item) throws Exception {
        OreDictionary.getOres("fixtureApple").add(new ItemStack(item,1,32767));
        BigItemStack ore = new BigItemStack(item,1,41).setOreDict("fixtureApple");
        // Negative control: the installed BQ jar must still reproduce the dedicated-server error.
        try { ore.hasOreDict(); throw new AssertionError("fixture hid the missing SRG method"); }
        catch (NoSuchMethodError expected) { assert expected.getMessage().contains("func_150895_a") : expected; }
        ItemStack actual = new ItemStack(item,1,0);
        assert QuestEngine.match(ore,actual,false,false);
        assert !QuestEngine.match(new BigItemStack(item,1,41).setOreDict("fixtureEmpty"),actual,true,false);
        assert !QuestEngine.match(ore,new ItemStack(new Item(),1),true,false);
        BigItemStack tagged = new BigItemStack(item,1,41).setOreDict("fixtureApple");
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("tier",2);
        tagged.SetTagCompound(tag);
        assert !QuestEngine.match(tagged,actual,false,false) && QuestEngine.match(tagged,actual,true,false);
        actual.setTagCompound((NBTTagCompound)tag.copy());
        assert QuestEngine.match(tagged,actual,false,false);
        actual.getTagCompound().setInteger("tier",3);
        assert !QuestEngine.match(tagged,actual,false,true);
        System.out.println("PASS missing func_150895_a reproduced, wildcard OreDict and NBT checks");

        QuestHttpCheck host = new QuestHttpCheck(player,true);
        ServerTasks queue = host.runtime.tasks;
        assert host.runtime.auth().modeJson().get("onlineMode").getAsBoolean();
        try { host.runtime.auth().offlineLogin("fixture"); throw new AssertionError(); }
        catch (AuthService.AuthProblem denied) { assert denied.status == 403; }
        var invalid = new JsonObject(); // Missing action type reaches normal validation exactly once.
        String stamp=queue.worldRunId+":0", operation="0123456789abcdef0123456789abcdef:1";
        queue.endTick(queue.status());
        host.post(invalid,player,409);
        host.post(invalid,player,400,stamp,operation);
        assert host.post(invalid,player,409,stamp,operation).get("code").getAsString().equals("DUPLICATE_ACTION");
        var chat = new JsonObject();
        chat.addProperty("type","send");
        chat.addProperty("text","/help");
        host.post(chat,player,401,stamp,operation,true,false);
        host.post(chat,UUID.randomUUID(),409,stamp,operation,true,true);
        assert host.post(chat,player,409,stamp,operation,true,true).get("code").getAsString().equals("DUPLICATE_ACTION");
        queue.sample(true);
        var login = new JsonObject();
        login.addProperty("name","fixture");
        var pausedLogin = new Exchange(login);
        pausedLogin.endpoint = "/api/v1/auth/offline";
        pausedLogin.request.set("Content-Type","application/json");
        var loginHandler = HttpApiServer.class.getDeclaredMethod("handleOfflineLogin",HttpExchange.class);
        loginHandler.setAccessible(true);
        loginHandler.invoke(host.runtime.http(),pausedLogin);
        var loginError = new JsonParser().parse(pausedLogin.output.toString(StandardCharsets.UTF_8)).getAsJsonObject();
        assert pausedLogin.code == 503 && loginError.get("code").getAsString().equals("WORLD_PAUSED");
        assert loginError.get("error").getAsString().equals("游戏暂停或服务不可用，请恢复后重新登录。");
        assert !pausedLogin.response.containsKey("Set-Cookie") && queue.pending()==0;
        assert host.post(chat,player,503,stamp,operation+"3",true,true).get("code").getAsString().equals("WORLD_PAUSED");
        var paused=host.post(invalid,player,503,stamp,operation);
        assert paused.get("code").getAsString().equals("WORLD_PAUSED");
        var health = new Exchange(new JsonObject());
        health.asset = "/health";
        var probe = HttpApiServer.class.getDeclaredMethod("handleHealth",HttpExchange.class);
        probe.setAccessible(true);
        probe.invoke(host.runtime.http(),health);
        assert health.code==200 && health.output.toString(StandardCharsets.UTF_8).contains("PAUSED");
        queue.sample(false);
        host.post(invalid,player,503,stamp,operation);
        queue.endTick(queue.status());
        assert host.post(invalid,player,409,stamp,operation).get("code").getAsString().equals("STALE_ACTION");
        assert host.post(chat,player,409,stamp,operation+"3",true,true).get("code").getAsString().equals("STALE_ACTION");
        host.post(invalid,player,400,queue.worldRunId+":1",operation+"2");
        assert new QuestHttpCheck(player,true).runtime.auth().sessionFromCookieHeader(AuthService.SESSION_COOKIE+"="+host.session.id)==null;
        System.out.println("PASS integrated authentication, health, pause, duplicate and stale HTTP actions, session isolation");

        QuestHttpCheck http = new QuestHttpCheck(player);
        JsonObject retired = new JsonObject();
        retired.addProperty("type", "guide.save");
        retired.addProperty("choice", "home:1");
        assert http.post(retired, player, 400, null, null).get("error").getAsString().contains("Unknown action type");
        System.out.println("PASS retired guide preference rejected as unknown action");
        http.post(chat,player,409,null,null,true,true);
        http.post(chat,null,409,null,operation,true,true);
        assert http.post(chat,player,409,null,operation,true,true).get("code").getAsString().equals("DUPLICATE_ACTION");
        System.out.println("PASS chat HTTP authentication, actor, duplicate send, pause and stale stamp");
        var assets = new AssetIndex();
        var temp = Path.of("textures-test").toAbsolutePath();
        var sample = temp.resolve("assets/fixture/textures/items/test.png");
        Files.createDirectories(sample.getParent());
        var png = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16,16,2), "PNG",png);
        Files.write(sample,png.toByteArray());
        assert assets.add(temp,AssetIndex.Kind.MOD,"2");
        GtnhArtwork.install(new TextureStore(assets,1));
        for (String asset : new String[]{"meta", "texture?path=x", "sound?path=x", "texture?path=fixture%2Ftextures%2Fitems%2Ftest.png",
                "texture?path=fixture%252Ftextures%252Fitems%252Ftest.png"}) {
            boolean meta = asset.equals("meta");
            var method = meta ? HttpApiServer.class.getDeclaredMethod("handleArtworkMeta", HttpExchange.class)
                : HttpApiServer.class.getDeclaredMethod("handleArtworkAsset", HttpExchange.class, boolean.class);
            method.setAccessible(true);
            for (boolean signedIn : new boolean[]{false,true}) {
                var exchange = new Exchange(new JsonObject());
                exchange.asset = "/api/v1/artwork/"+asset;
                if (signedIn) exchange.request.set("Cookie",AuthService.SESSION_COOKIE+"="+http.session.id);
                if (meta) method.invoke(http.runtime.http(),exchange);
                else method.invoke(http.runtime.http(),exchange,asset.startsWith("sound"));
                boolean valid = asset.contains("fixture%2F");
                assert exchange.code == (signedIn ? (meta || valid ? 200 : 404) : 401) : exchange.code;
                if (valid && signedIn) {
                    assert exchange.response.getFirst("Cache-Control").contains("private");
                    assert exchange.response.getFirst("X-Content-Type-Options").equals("nosniff");
                    assert java.util.Arrays.equals(png.toByteArray(),exchange.output.toByteArray());
                }
            }
        }
        RuntimeAssets.stop();
        System.out.println("PASS local artwork, metadata and sound require a session");
        Path file = Files.createDirectories(Paths.get("playerdata")).resolve(player+".dat");
        var root = new NBTTagCompound();
        root.setTag("Inventory",new NBTTagList());
        try (var out = Files.newOutputStream(file)) { CompressedStreamTools.writeCompressed(root,out); }
        UUID first=new UUID(8,1), second=new UUID(8,2), broken=new UUID(8,3), uncertain=new UUID(8,4);
        var q = new QuestInstance();
        q.getTasks().add(0,new TaskCheckbox());
        RewardItem apple = new RewardItem();
        apple.items.add(new BigItemStack(item,1).setOreDict("fixtureApple"));
        q.getRewards().add(0,apple);
        QuestEngine.DB.put(first,q);
        var next = new QuestInstance();
        TaskRetrieval retrieval = new TaskRetrieval();
        retrieval.requiredItems.add(ore);
        next.getTasks().add(0,retrieval);
        next.setRequirements(java.util.List.of(first));
        next.getRewards().add(0,apple);
        QuestEngine.DB.put(second,next);
        JsonObject check = http.action("check",first);
        http.post(check,null,409);
        http.post(check,UUID.randomUUID(),409);
        JsonObject checked = http.post(check,player,200);
        assert checked.get("committed").getAsBoolean() && !checked.has("questWarning") : checked;
        JsonObject claim = http.action("claim",first);
        JsonObject receipt = http.post(claim,player,200);
        assert receipt.get("committed").getAsBoolean() && receipt.get("claimed").getAsBoolean() : receipt;
        assert !receipt.has("questWarning") && receipt.toString().contains("fixtureApple ×1") : receipt;
        assert next.isComplete(player);
        var detail = http.post(http.action("detail",second),player,200);
        assert detail.toString().contains("fixtureApple · 1/1") : detail;
        http.post(claim,player,409);
        UUID deliveryId = new UUID(8,5);
        var delivery = new QuestInstance();
        TaskRetrieval observe = new TaskRetrieval(), consume = new TaskRetrieval();
        observe.requiredItems.add(ore);
        consume.requiredItems.add(ore);
        consume.consume=true;
        consume.autoConsume=false;
        delivery.getTasks().add(0,consume);
        delivery.getTasks().add(1,observe);
        QuestEngine.DB.put(deliveryId,delivery);
        JsonObject heartbeat = new JsonObject();
        QuestEvents events = new QuestEvents();
        events.harvested=true;
        events.publish(http.runtime.server(),player,"fixture","mine.heartbeat",heartbeat);
        assert !heartbeat.has("questWarning") : heartbeat;
        assert observe.isComplete(player) && !consume.isComplete(player);
        var submit = http.action("submit",deliveryId);
        NBTTagCompound before;
        try (var stream=Files.newInputStream(file)) { before=CompressedStreamTools.readCompressed(stream); }
        var edited=(NBTTagCompound)before.copy();
        edited.getTagList("Inventory",10).getCompoundTagAt(0).setByte("Count",(byte)2);
        try (var stream=Files.newOutputStream(file)) { CompressedStreamTools.writeCompressed(edited,stream); }
        http.post(submit,player,409);
        assert !consume.isComplete(player);
        try (var stream=Files.newOutputStream(file)) { CompressedStreamTools.writeCompressed(before,stream); }
        var delivered = http.post(submit,player,200);
        assert delivered.get("committed").getAsBoolean() && !delivered.has("questWarning") : delivered;
        assert consume.isComplete(player) && delivery.isComplete(player);
        http.post(submit,player,409);
        System.out.println("PASS HTTP 200 quest.check/claim/detail/submit, wildcard requirement and reward labels, mine.heartbeat, no questWarning, identity + replay 409");

        // A later objective breaks after the payout. Its failure must not turn into a 500 or a second item.
        var obstacle = new QuestInstance();
        TaskRetrieval fault = new TaskRetrieval();
        fault.requiredItems.add(new BigItemStack(item,1,41) {
            @Override public String getOreDict() { throw new NoSuchMethodError("injected post-commit scan"); }
        });
        obstacle.getTasks().add(0,fault);
        QuestEngine.DB.put(broken,obstacle);
        var retry = http.action("claim",second);
        var warning = http.post(retry,player,200);
        assert warning.get("committed").getAsBoolean() && !warning.get("pending").getAsBoolean()
            && warning.has("questWarning") && !warning.toString().contains("injected") : warning;
        http.post(retry,player,409);
        try (var in=Files.newInputStream(file)) {
            var saved = CompressedStreamTools.readCompressed(in);
            assert !saved.hasKey("GTWebQuestPending");
            assert saved.getTagList("Inventory",10).getCompoundTagAt(0).getByte("Count")==1;
        }
        QuestEngine.DB.remove(broken);
        var projection = new QuestInstance();
        var badLabel = new RewardItem();
        badLabel.items.add(new BigItemStack(item,1) {
            @Override public String getOreDict() { throw new IllegalStateException("injected label failure"); }
        });
        QuestEngine.DB.put(broken,projection);
        ready(projection,player,badLabel);
        var labelReceipt = http.post(http.action("claim",broken),player,200);
        assert projection.hasClaimed(player) && labelReceipt.get("committed").getAsBoolean()
            && labelReceipt.has("questWarning") && !labelReceipt.has("status") : labelReceipt;
        QuestEngine.DB.remove(broken);
        var interrupted = new QuestInstance() {
            @Override public void setClaimed(UUID user,long now) { throw new NoSuchMethodError("injected before BQ save"); }
        };
        QuestEngine.DB.put(uncertain,interrupted);
        ready(interrupted,player,apple);
        var pending = http.post(http.action("claim",uncertain),player,200);
        assert !pending.get("committed").getAsBoolean() && pending.get("pending").getAsBoolean()
            && pending.has("questWarning") : pending;
        http.post(http.action("claim",uncertain),player,409);
        try (var in=Files.newInputStream(file)) {
            var saved = CompressedStreamTools.readCompressed(in);
            assert saved.getCompoundTag("ForgeData").getCompoundTag("PlayerPersisted").hasKey("GTWebQuestPending");
            assert saved.getTagList("Inventory",10).getCompoundTagAt(0).getByte("Count")==2;
        }
        for (UUID id : java.util.List.of(first,second,uncertain,deliveryId)) QuestEngine.DB.remove(id);
        System.out.println("PASS HTTP 200 after injected scan and detail failures, separate pending trade receipt and replay barrier");
    }
}
