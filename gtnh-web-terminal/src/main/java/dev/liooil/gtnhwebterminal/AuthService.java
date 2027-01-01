package dev.liooil.gtnhwebterminal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;

import net.minecraft.server.management.ServerConfigurationManager;

/**
 * Player identity and web sessions for the terminal.
 * <p>
 * There is no installation-wide API token. A visitor proves a Minecraft identity once and receives an
 * opaque, HttpOnly session cookie. Online-mode servers use the Microsoft device-code flow and the
 * Minecraft Services profile as the identity; offline-mode servers mirror Minecraft's name-based login.
 * Whitelist and OP checks are the same ServerConfigurationManager checks used by the game login path.
 */
public final class AuthService {

    public static final String SESSION_COOKIE = "gtw_session";
    static final String LOGIN_BUSY = "服务器正忙，请稍后重试。";
    static final String LOGIN_UNAVAILABLE = "游戏暂停或服务不可用，请恢复后重新登录。";
    private static final int PERMISSION_ATTEMPTS = 3;
    private static final long PERMISSION_WAIT_MS = 3500L;
    private static final long RETRY_DELAY_MS = 400L;
    // Reuse authenticated requests. A visible terminal normally polls every 1.5 seconds.
    private static final long ACTIVE_WINDOW_MS = 20_000L;

    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final String MS_DEVICE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String MS_TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String XBL_AUTH_URL = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XSTS_AUTH_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";
    private static final String MS_SCOPE = "XboxLive.signin offline_access";

    private final WebTerminalRuntime runtime;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, PlayerSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, MicrosoftFlow> flows = new ConcurrentHashMap<>();

    public AuthService(WebTerminalRuntime runtime) {
        this.runtime = runtime;
    }

    public static final class AuthProblem extends Exception {

        public final int status;

        public AuthProblem(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    public static final class PlayerSession {

        final ServerTasks.Actions actions = new ServerTasks.Actions();
        public final String id;
        public final UUID uuid;
        public final String name;
        public final boolean op;
        public final boolean offline;
        public final long issuedAt;
        public final long expiresAt;
        private volatile long lastSeenMillis;

        private PlayerSession(String id, UUID uuid, String name, boolean op, boolean offline, long issuedAt,
            long expiresAt) {
            this.id = id;
            this.uuid = uuid;
            this.name = name;
            this.op = op;
            this.offline = offline;
            this.issuedAt = issuedAt;
            this.lastSeenMillis = issuedAt;
            this.expiresAt = expiresAt;
        }
    }

    public static final class PollResult {

        public final String status;
        public final int intervalSeconds;
        public final PlayerSession session;
        public final String message;

        private PollResult(String status, int intervalSeconds, PlayerSession session, String message) {
            this.status = status;
            this.intervalSeconds = intervalSeconds;
            this.session = session;
            this.message = message;
        }
    }

    private static final class Permissions {

        private final boolean whitelisted;
        private final boolean op;

        private Permissions(boolean whitelisted, boolean op) {
            this.whitelisted = whitelisted;
            this.op = op;
        }
    }

    private static final class MicrosoftFlow {

        private final String deviceCode;
        private final String userCode;
        private final String verificationUri;
        private final String message;
        private final long expiresAt;
        private int intervalSeconds;
        private long nextPollAt;
        private PlayerSession session;

        private MicrosoftFlow(String deviceCode, String userCode, String verificationUri, String message, long expiresAt,
            int intervalSeconds) {
            this.deviceCode = deviceCode;
            this.userCode = userCode;
            this.verificationUri = verificationUri;
            this.message = message;
            this.expiresAt = expiresAt;
            this.intervalSeconds = intervalSeconds;
        }
    }

    void clear() {
        sessions.clear();
        flows.clear();
    }

    public JsonObject modeJson() {
        JsonObject json = new JsonObject();
        boolean online = runtime.server().isServerInOnlineMode();
        json.addProperty("onlineMode", online);
        json.addProperty("offlineLoginEnabled", !online);
        json.addProperty("microsoftConfigured", !Config.microsoftClientId.trim().isEmpty());
        return json;
    }

    public JsonObject playerJson(PlayerSession session) {
        JsonObject json = new JsonObject();
        json.addProperty("name", session.name);
        json.addProperty("uuid", session.uuid.toString());
        json.addProperty("op", session.op);
        json.addProperty("offline", session.offline);
        json.addProperty("expiresAt", session.expiresAt);
        return json;
    }

    public PlayerSession sessionFromCookieHeader(String cookieHeader) {
        if (cookieHeader == null || cookieHeader.isEmpty()) return null;
        String sessionId = null;
        for (String segment : cookieHeader.split(";")) {
            int equals = segment.indexOf('=');
            if (equals <= 0) continue;
            String name = segment.substring(0, equals).trim();
            if (!SESSION_COOKIE.equals(name)) continue;
            sessionId = segment.substring(equals + 1).trim();
            break;
        }
        if (sessionId == null || sessionId.isEmpty()) return null;
        PlayerSession session = sessions.get(sessionId);
        if (session == null) return null;
        long now = System.currentTimeMillis();
        if (session.expiresAt <= now) {
            sessions.remove(sessionId, session);
            return null;
        }
        session.lastSeenMillis = now;
        return session;
    }

    Map<UUID, String> activePlayers() {
        long now = System.currentTimeMillis();
        Map<UUID, String> active = new LinkedHashMap<>();
        for (PlayerSession session : sessions.values()) {
            if (session.expiresAt <= now) sessions.remove(session.id, session);
            else if (now - session.lastSeenMillis < ACTIVE_WINDOW_MS) active.put(session.uuid, session.name);
        }
        return active;
    }

    public void logout(PlayerSession session) {
        if (session != null) sessions.remove(session.id);
    }

    /**
     * Mirrors Minecraft's offline-mode login: the player name defines the offline UUID. This is only allowed
     * when the Minecraft server itself is in offline mode; it is not a password or a cryptographic identity.
     */
    public PlayerSession offlineLogin(String rawName) throws AuthProblem {
        if (runtime.server().isServerInOnlineMode()) {
            throw new AuthProblem(
                403,
                "This server is online-mode. Sign in with the Microsoft account that owns your Minecraft profile.");
        }
        String name = rawName == null ? "" : rawName.trim();
        if (!PLAYER_NAME.matcher(name).matches()) {
            throw new AuthProblem(400, "Minecraft player names must be 3-16 characters of A-Z, a-z, 0-9 or _.");
        }
        GameProfile profile = new GameProfile(offlineUuid(name), name);
        Permissions permissions = checkPermissions(profile);
        if (!permissions.whitelisted) {
            throw new AuthProblem(403, "You are not white-listed on this server!");
        }
        PlayerSession session = newSession(profile, permissions.op, true);
        GtnhWebTerminal.LOG.info("Web login: {} ({}) via offline-mode player name", session.name, session.uuid);
        return session;
    }

    /**
     * Starts an OAuth 2.0 device-code flow. The browser never sees a Microsoft password; the server polls
     * Microsoft directly and finally reads the Minecraft profile before creating a session.
     */
    public JsonObject startMicrosoftFlow() throws AuthProblem {
        String clientId = Config.microsoftClientId == null ? "" : Config.microsoftClientId.trim();
        if (clientId.isEmpty()) {
            throw new AuthProblem(
                503,
                "Online-mode sign-in is not configured. Set microsoftClientId to a Microsoft Entra public client ID that is allowed to sign in to Minecraft Services.");
        }
        prune();
        if (flows.size() >= 32) throw new AuthProblem(429, "Too many pending sign-in attempts; try again shortly.");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", clientId);
        form.put("scope", MS_SCOPE);
        HttpResult result = postForm(MS_DEVICE_URL, form);
        JsonObject json = parseObject(result.body);
        if (result.status != 200) throw oauthProblem("Could not start Microsoft sign-in", result.status, json);
        String deviceCode = optString(json, "device_code");
        String userCode = optString(json, "user_code");
        String verificationUri = optString(json, "verification_uri");
        if (deviceCode == null || userCode == null || verificationUri == null) {
            throw new AuthProblem(502, "Microsoft sign-in response is missing device-code fields.");
        }
        int expiresIn = optInt(json, "expires_in", 900);
        int interval = Math.max(5, optInt(json, "interval", 5));
        String message = optString(json, "message");
        if (message == null) message = "Open " + verificationUri + " and enter code " + userCode;
        long now = System.currentTimeMillis();
        MicrosoftFlow flow = new MicrosoftFlow(
            deviceCode,
            userCode,
            verificationUri,
            message,
            now + expiresIn * 1000L,
            interval);
        String flowId = randomHex(24);
        flows.put(flowId, flow);
        JsonObject response = new JsonObject();
        response.addProperty("flowId", flowId);
        response.addProperty("userCode", userCode);
        response.addProperty("verificationUri", verificationUri);
        response.addProperty("expiresIn", expiresIn);
        response.addProperty("interval", interval);
        response.addProperty("message", message);
        return response;
    }

    public PollResult pollMicrosoftFlow(String flowId) throws AuthProblem {
        if (flowId == null || !flowId.matches("[0-9a-f]{48}")) {
            throw new AuthProblem(400, "Invalid sign-in flow id.");
        }
        MicrosoftFlow flow = flows.get(flowId);
        if (flow == null) throw new AuthProblem(410, "Sign-in flow is no longer available; start again.");
        synchronized (flow) {
            if (flow.session != null) return new PollResult("success", flow.intervalSeconds, flow.session, null);
            long now = System.currentTimeMillis();
            if (now >= flow.expiresAt) {
                flows.remove(flowId);
                return new PollResult("expired", flow.intervalSeconds, null, "The Microsoft device code expired.");
            }
            if (now < flow.nextPollAt) return new PollResult("pending", flow.intervalSeconds, null, null);
            flow.nextPollAt = now + flow.intervalSeconds * 1000L;

            Map<String, String> form = new LinkedHashMap<>();
            form.put("client_id", Config.microsoftClientId.trim());
            form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
            form.put("device_code", flow.deviceCode);
            HttpResult result = postForm(MS_TOKEN_URL, form);
            JsonObject json = parseObject(result.body);
            String accessToken = optString(json, "access_token");
            if (result.status == 200 && accessToken != null) {
                GameProfile profile = completeMicrosoftLogin(accessToken);
                Permissions permissions;
                try {
                    permissions = checkPermissions(profile);
                } catch (AuthProblem unavailable) {
                    flows.remove(flowId); // A redeemed code cannot restart the permission check.
                    throw unavailable;
                }
                if (!permissions.whitelisted) {
                    flows.remove(flowId);
                    throw new AuthProblem(403, "You are not white-listed on this server!");
                }
                flow.session = newSession(profile, permissions.op, false);
                GtnhWebTerminal.LOG
                    .info("Web login: {} ({}) via Microsoft account", flow.session.name, flow.session.uuid);
                return new PollResult("success", flow.intervalSeconds, flow.session, null);
            }

            String error = optString(json, "error");
            if (error == null) {
                throw new AuthProblem(502, "Microsoft sign-in token endpoint returned HTTP " + result.status + ".");
            }
            if ("authorization_pending".equals(error)) return new PollResult("pending", flow.intervalSeconds, null, null);
            if ("slow_down".equals(error)) {
                flow.intervalSeconds = Math.min(30, flow.intervalSeconds + 5);
                return new PollResult("pending", flow.intervalSeconds, null, null);
            }
            if ("expired_token".equals(error)) {
                flows.remove(flowId);
                return new PollResult("expired", flow.intervalSeconds, null, "The Microsoft device code expired.");
            }
            flows.remove(flowId);
            throw new AuthProblem(403, "Microsoft sign-in was not completed: " + oauthDescription(json));
        }
    }

    private GameProfile completeMicrosoftLogin(String microsoftAccessToken) throws AuthProblem {
        XblToken xbl = xboxAuthenticate(microsoftAccessToken);
        XblToken xsts = xstsAuthorize(xbl.token);
        String minecraftAccessToken = minecraftLogin(xsts.uhs, xsts.token);
        JsonObject profile = getJson(MC_PROFILE_URL, minecraftAccessToken);
        String id = optString(profile, "id");
        String name = optString(profile, "name");
        if (id == null || !id.matches("[0-9a-fA-F]{32}") || name == null) {
            throw new AuthProblem(403, "That Microsoft account does not have a Minecraft Java profile.");
        }
        UUID uuid = UUID.fromString(
            id.substring(0, 8) + "-" + id.substring(8, 12) + "-" + id.substring(12, 16) + "-" + id.substring(16, 20)
                + "-" + id.substring(20, 32));
        return new GameProfile(uuid, name);
    }

    private XblToken xboxAuthenticate(String microsoftAccessToken) throws AuthProblem {
        JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", "d=" + microsoftAccessToken);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "http://auth.xboxlive.com");
        body.addProperty("TokenType", "JWT");
        HttpResult result = postJson(XBL_AUTH_URL, body, null);
        JsonObject json = parseObject(result.body);
        if (result.status != 200) throw new AuthProblem(403, "Xbox Live sign-in failed (" + result.status + ").");
        String token = optString(json, "Token");
        String uhs = displayClaimUhs(json);
        if (token == null || uhs == null) throw new AuthProblem(502, "Xbox Live response did not contain a user token.");
        return new XblToken(token, uhs);
    }

    private XblToken xstsAuthorize(String xblToken) throws AuthProblem {
        JsonObject properties = new JsonObject();
        properties.addProperty("SandboxId", "RETAIL");
        JsonArray userTokens = new JsonArray();
        userTokens.add(new com.google.gson.JsonPrimitive(xblToken));
        properties.add("UserTokens", userTokens);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        body.addProperty("TokenType", "JWT");
        HttpResult result = postJson(XSTS_AUTH_URL, body, null);
        JsonObject json = parseObject(result.body);
        if (result.status != 200) {
            long xerr = optLong(json, "XErr", 0L);
            if (xerr == 2148916233L) {
                throw new AuthProblem(403, "This Microsoft account has no Xbox profile. Sign in at minecraft.net first.");
            }
            if (xerr == 2148916238L) {
                throw new AuthProblem(403, "This is a child account; ask a Microsoft family organizer to enable Xbox Live sign-in.");
            }
            throw new AuthProblem(403, "Xbox Live authorization failed (" + result.status + (xerr != 0 ? ", XErr " + xerr : "") + ").");
        }
        String token = optString(json, "Token");
        String uhs = displayClaimUhs(json);
        if (token == null || uhs == null) throw new AuthProblem(502, "XSTS response did not contain a token.");
        return new XblToken(token, uhs);
    }

    private String minecraftLogin(String uhs, String xstsToken) throws AuthProblem {
        JsonObject body = new JsonObject();
        body.addProperty("identityToken", "XBL3.0 x=" + uhs + ";" + xstsToken);
        HttpResult result = postJson(MC_LOGIN_URL, body, null);
        JsonObject json = parseObject(result.body);
        if (result.status != 200) {
            throw new AuthProblem(
                403,
                "Minecraft Services rejected the sign-in. This application may need Microsoft/Mojang approval for Minecraft Services.");
        }
        String token = optString(json, "access_token");
        if (token == null) throw new AuthProblem(502, "Minecraft Services did not return an access token.");
        return token;
    }

    private static String displayClaimUhs(JsonObject json) {
        JsonElement claims = json.get("DisplayClaims");
        if (claims == null || !claims.isJsonObject()) return null;
        JsonElement xui = claims.getAsJsonObject().get("xui");
        if (xui == null || !xui.isJsonArray() || xui.getAsJsonArray().size() == 0) return null;
        JsonElement first = xui.getAsJsonArray().get(0);
        if (first == null || !first.isJsonObject()) return null;
        return optString(first.getAsJsonObject(), "uhs");
    }

    private void checkLoginWindow(ServerTasks.Status initial) throws AuthProblem {
        // Even a pause followed by a quick resume replaces the status. Never carry a login across it.
        if (initial.phase != ServerTasks.Phase.READY || runtime.tasks.status() != initial)
            throw new AuthProblem(503, LOGIN_UNAVAILABLE);
    }

    private Permissions checkPermissions(GameProfile profile) throws AuthProblem {
        ServerTasks.Status initial = runtime.tasks.status();
        long budget = PERMISSION_ATTEMPTS * PERMISSION_WAIT_MS + (PERMISSION_ATTEMPTS - 1) * RETRY_DELAY_MS;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budget);
        try {
            for (int attempt = 0; attempt < PERMISSION_ATTEMPTS; attempt++) {
                checkLoginWindow(initial);
                long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) break;
                try {
                    // Only the two read-only lookups may run again. Token exchange and session creation
                    // stay outside this loop, even when a timed-out lookup had already started.
                    Permissions result = runtime.callOnServerThread(() -> {
                        ServerConfigurationManager manager = runtime.server().getConfigurationManager();
                        return new Permissions(manager.func_152607_e(profile), manager.func_152596_g(profile));
                    }, Math.min(PERMISSION_WAIT_MS, remaining));
                    checkLoginWindow(initial);
                    return result;
                } catch (ServerTasks.Refused refused) {
                    if (!"EXPIRED".equals(refused.code) && !"BUSY".equals(refused.code)) throw refused;
                } catch (TimeoutException timeout) {
                    // The lookup started but its result missed this attempt's deadline.
                }
                checkLoginWindow(initial);
                if (attempt + 1 == PERMISSION_ATTEMPTS
                    || deadline - System.nanoTime() <= TimeUnit.MILLISECONDS.toNanos(RETRY_DELAY_MS)) break;
                Thread.sleep(RETRY_DELAY_MS); // HTTP worker only, outside the tick and queue lock.
            }
            throw new AuthProblem(503, LOGIN_BUSY);
        } catch (RejectedExecutionException e) {
            throw new AuthProblem(503, LOGIN_UNAVAILABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthProblem(503, "权限检查已中断，请重新登录。");
        } catch (ExecutionException e) {
            GtnhWebTerminal.LOG.error("Could not check Minecraft player permissions", e.getCause());
            throw new AuthProblem(500, "无法检查玩家权限，请稍后重试。");
        }
    }

    private PlayerSession newSession(GameProfile profile, boolean op, boolean offline) {
        long now = System.currentTimeMillis();
        long expiresAt = now + Config.sessionHours * 3600_000L;
        PlayerSession session = new PlayerSession(randomHex(32), profile.getId(), profile.getName(), op, offline, now, expiresAt);
        sessions.put(session.id, session);
        return session;
    }

    private void prune() {
        long now = System.currentTimeMillis();
        sessions.values().removeIf(session -> session.expiresAt <= now);
        flows.values().removeIf(flow -> flow.session == null && flow.expiresAt <= now);
    }

    private String randomHex(int bytes) {
        byte[] data = new byte[bytes];
        random.nextBytes(data);
        char[] out = new char[bytes * 2];
        for (int i = 0; i < bytes; i++) {
            out[i * 2] = Character.forDigit((data[i] >>> 4) & 0xF, 16);
            out[i * 2 + 1] = Character.forDigit(data[i] & 0xF, 16);
        }
        return new String(out);
    }

    private static UUID offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private static final class XblToken {

        private final String token;
        private final String uhs;

        private XblToken(String token, String uhs) {
            this.token = token;
            this.uhs = uhs;
        }
    }

    private static final class HttpResult {

        private final int status;
        private final String body;

        private HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private static HttpResult postForm(String url, Map<String, String> form) throws AuthProblem {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> entry : form.entrySet()) {
            if (body.length() > 0) body.append('&');
            body.append(urlEncode(entry.getKey()));
            body.append('=');
            body.append(urlEncode(entry.getValue()));
        }
        return send("POST", url, "application/x-www-form-urlencoded", body.toString(), null);
    }

    private static String urlEncode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpResult postJson(String url, JsonObject body, String bearer) throws AuthProblem {
        return send("POST", url, "application/json", body.toString(), bearer);
    }

    private static JsonObject getJson(String url, String bearer) throws AuthProblem {
        HttpResult result = send("GET", url, null, null, bearer);
        JsonObject json = parseObject(result.body);
        if (result.status != 200) throw new AuthProblem(403, "Minecraft Services profile request failed (" + result.status + ").");
        return json;
    }

    private static HttpResult send(String method, String url, String contentType, String body, String bearer)
        throws AuthProblem {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "GTNHWebTerminal/" + Tags.VERSION);
            if (contentType != null) connection.setRequestProperty("Content-Type", contentType + "; charset=utf-8");
            if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
            if (body != null) {
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String responseBody = stream == null ? "" : readLimited(stream, 1024 * 1024);
            return new HttpResult(status, responseBody);
        } catch (IOException e) {
            throw new AuthProblem(502, "Microsoft sign-in service is unavailable or timed out.");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readLimited(InputStream stream, int limit) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) >= 0) {
                total += read;
                if (total > limit) throw new IOException("Identity response too large");
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static JsonObject parseObject(String text) throws AuthProblem {
        try {
            JsonElement element = new JsonParser().parse(text == null ? "" : text);
            if (element == null || !element.isJsonObject()) throw new IllegalArgumentException("not an object");
            return element.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new AuthProblem(502, "Microsoft sign-in returned an unreadable response.");
        }
    }

    private static String optString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return null;
        return element.getAsString();
    }

    private static long optLong(JsonObject json, String key, long fallback) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try {
            return element.getAsLong();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int optInt(JsonObject json, String key, int fallback) {
        JsonElement element = json.get(key);
        if (element == null || !element.isJsonPrimitive()) return fallback;
        try {
            return element.getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static AuthProblem oauthProblem(String prefix, int status, JsonObject json) {
        String error = optString(json, "error");
        if (error == null) return new AuthProblem(502, prefix + " (HTTP " + status + ").");
        return new AuthProblem(502, prefix + ": " + error + " (" + oauthDescription(json) + ").");
    }

    private static String oauthDescription(JsonObject json) {
        String description = optString(json, "error_description");
        if (description == null || description.isEmpty()) description = optString(json, "error");
        if (description == null) return "unknown error";
        return description.length() > 180 ? description.substring(0, 180) : description;
    }
}
