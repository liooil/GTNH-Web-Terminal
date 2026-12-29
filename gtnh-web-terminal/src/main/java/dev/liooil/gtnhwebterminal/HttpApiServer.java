package dev.liooil.gtnhwebterminal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import dev.liooil.gtnhwebterminal.AuthService.AuthProblem;
import dev.liooil.gtnhwebterminal.AuthService.PlayerSession;
import dev.liooil.gtnhwebterminal.AuthService.PollResult;

/**
 * Tiny embedded HTTP surface. The bundled page is static; all data comes from the tick-safe runtime.
 * Authentication is a per-player HttpOnly session cookie, never an installation-wide bearer token.
 */
public final class HttpApiServer {

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final String PAGE_RESOURCE = "/assets/gtnhwebterminal/web/index.html";
    private static final String MICROSOFT_POLL_PREFIX = "/api/v1/auth/microsoft/poll/";

    private final WebTerminalRuntime runtime;
    private final Gson gson = new Gson();
    private HttpServer server;
    private ExecutorService executor;
    private String listenUrl = "";

    public HttpApiServer(WebTerminalRuntime runtime) {
        this.runtime = runtime;
    }

    public void start() throws IOException {
        String host = Config.bindAddress == null || Config.bindAddress.trim().isEmpty() ? "127.0.0.1"
            : Config.bindAddress.trim();
        InetAddress address = InetAddress.getByName(host);
        server = HttpServer.create(new InetSocketAddress(address, Config.httpPort), 0);
        server.createContext("/health", this::handleHealth);
        server.createContext("/favicon.ico", this::handleFavicon);
        server.createContext("/api/v1/auth/mode", this::handleAuthMode);
        server.createContext("/api/v1/auth/offline", this::handleOfflineLogin);
        server.createContext("/api/v1/auth/microsoft/start", this::handleMicrosoftStart);
        server.createContext(MICROSOFT_POLL_PREFIX, this::handleMicrosoftPoll);
        server.createContext("/api/v1/auth/logout", this::handleLogout);
        server.createContext("/api/v1/me", this::handleMe);
        server.createContext("/api/v1/player/inventory", this::handlePlayerInventory);
        server.createContext("/api/v1/player/inventory/init", this::handlePlayerInventoryInit);
        server.createContext("/api/v1/snapshot", this::handleSnapshot);
        server.createContext("/api/v1/artwork/texture", e -> handleArtworkAsset(e, false));
        server.createContext("/api/v1/artwork/sound", e -> handleArtworkAsset(e, true));
        server.createContext("/api/v1/artwork/meta", this::handleArtworkMeta);
        server.createContext("/api/v1/actions", e -> handleRequest(e, false));
        server.createContext("/api/v1/recipes", e -> handleRequest(e, true));
        server.createContext("/items.js", e -> serveStaticAsset(e, "/items.js",
            "/assets/gtnhwebterminal/web/items.js", "text/javascript; charset=utf-8"));
        for (String asset : new String[] { "guide.js", "quests.js", "quests.css", "craft.js", "craft.css", "mining.js", "hunt.js", "animals.js", "animals.css", "garden.js", "garden.css", "building.js", "building.css", "furnace.js", "foundry.js" }) {
            String path = "/" + asset;
            server.createContext(path, e -> serveStaticAsset(e, path, "/assets/gtnhwebterminal/web" + path,
                asset.endsWith(".css") ? "text/css; charset=utf-8" : "text/javascript; charset=utf-8"));
        }
        server.createContext("/terminal3d.js", this::handleTerminal3dJs);
        server.createContext("/terminal.js", e -> serveStaticAsset(e, "/terminal.js",
            "/assets/gtnhwebterminal/web/terminal.js", "text/javascript; charset=utf-8"));
        server.createContext("/terminal.css", e -> serveStaticAsset(e, "/terminal.css",
            "/assets/gtnhwebterminal/web/terminal.css", "text/css; charset=utf-8"));
        server.createContext("/", this::handleRoot);
        AtomicInteger threadNumber = new AtomicInteger(1);
        executor = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "gtnh-web-http-" + threadNumber.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.start();
        listenUrl = "http://" + (host.contains(":") ? "[" + host + "]" : host) + ":"
            + server.getAddress().getPort() + "/";
        GtnhWebTerminal.LOG.info("GTNH Web Terminal listening at {}", listenUrl);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        listenUrl = "";
    }

    public String listenUrl() {
        return listenUrl;
    }

    public int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        try {
            if (!"/health".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            JsonObject payload = new JsonObject();
            payload.addProperty("ok", true);
            payload.addProperty("mod", GtnhWebTerminal.NAME);
            payload.addProperty("version", Tags.VERSION);
            payload.addProperty("authRequired", true);
            payload.addProperty("playerSessionLogin", true);
            payload.addProperty("snapshotRevision", runtime.revision());
            payload.addProperty("indexedTextures", GtnhArtwork.textureCount());
            payload.addProperty("languageKeys", GtnhI18n.size());
            sendJson(exchange, 200, payload);
        } finally {
            exchange.close();
        }
    }

    private void handleAuthMode(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/auth/mode".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            JsonObject payload = runtime.auth().modeJson();
            payload.addProperty("ok", true);
            sendJson(exchange, 200, payload);
        } finally {
            exchange.close();
        }
    }

    private void handleOfflineLogin(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/auth/offline".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "POST");
                return;
            }
            try {
                JsonObject body = readJsonBody(exchange, MAX_BODY_BYTES);
                JsonElement name = body.get("name");
                if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString()) {
                    throw new AuthProblem(400, "Missing string field: name");
                }
                PlayerSession session = runtime.auth().offlineLogin(name.getAsString());
                attachSessionCookie(exchange, session);
                sendPlayerResponse(exchange, session);
            } catch (AuthProblem e) {
                sendError(exchange, e.status, e.getMessage());
            }
        } finally {
            exchange.close();
        }
    }

    private void handleMicrosoftStart(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/auth/microsoft/start".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "POST");
                return;
            }
            try {
                readJsonBody(exchange, MAX_BODY_BYTES);
                JsonObject flow = runtime.auth().startMicrosoftFlow();
                JsonObject response = new JsonObject();
                response.addProperty("ok", true);
                for (java.util.Map.Entry<String, JsonElement> entry : flow.entrySet()) {
                    response.add(entry.getKey(), entry.getValue());
                }
                sendJson(exchange, 200, response);
            } catch (AuthProblem e) {
                sendError(exchange, e.status, e.getMessage());
            }
        } finally {
            exchange.close();
        }
    }

    private void handleMicrosoftPoll(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            if (!path.startsWith(MICROSOFT_POLL_PREFIX)) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            String flowId = path.substring(MICROSOFT_POLL_PREFIX.length());
            if (flowId.isEmpty() || flowId.indexOf('/') >= 0) {
                sendError(exchange, 404, "Not found");
                return;
            }
            try {
                PollResult poll = runtime.auth().pollMicrosoftFlow(flowId);
                JsonObject response = new JsonObject();
                response.addProperty("ok", true);
                response.addProperty("status", poll.status);
                response.addProperty("interval", poll.intervalSeconds);
                if (poll.message != null) response.addProperty("message", poll.message);
                if (poll.session != null) {
                    attachSessionCookie(exchange, poll.session);
                    response.add("player", runtime.auth().playerJson(poll.session));
                }
                sendJson(exchange, 200, response);
            } catch (AuthProblem e) {
                sendError(exchange, e.status, e.getMessage());
            }
        } finally {
            exchange.close();
        }
    }

    private void handleLogout(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/auth/logout".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "POST");
                return;
            }
            PlayerSession session = sessionFromExchange(exchange);
            if (session != null) {
                runtime.auth().logout(session);
                if (Config.allowProgression) HandMining.cancel(session.uuid);
            }
            clearSessionCookie(exchange);
            JsonObject response = new JsonObject();
            response.addProperty("ok", true);
            sendJson(exchange, 200, response);
        } finally {
            exchange.close();
        }
    }

    private void handleMe(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/me".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            PlayerSession session = sessionFromExchange(exchange);
            JsonObject response = new JsonObject();
            response.addProperty("ok", true);
            response.addProperty("authenticated", session != null);
            if (session != null) response.add("player", runtime.auth().playerJson(session));
            // This is a session probe used by the page on startup, so a missing cookie is a normal 200 state.
            sendJson(exchange, 200, response);
        } finally {
            exchange.close();
        }
    }

    private void handlePlayerInventory(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/player/inventory".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            PlayerSession session = requireSession(exchange);
            if (session == null) return;
            try {
                JsonObject inventory = runtime.callOnServerThread(
                    () -> PlayerInventoryAccess.describe(runtime.server(), session.uuid, session.name),
                    2500L);
                JsonObject response = new JsonObject();
                response.addProperty("ok", true);
                response.add("inventory", inventory);
                sendJson(exchange, 200, response);
            } catch (TimeoutException e) {
                sendError(exchange, 504, "Timed out reading the player's backpack on the server thread");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ServerActions.ActionProblem) {
                    sendError(exchange, ((ServerActions.ActionProblem) cause).status, cause.getMessage());
                } else {
                    GtnhWebTerminal.LOG.error("Could not read the player backpack", cause);
                    sendError(exchange, 500, "Could not read the player's backpack");
                }
            } catch (RejectedExecutionException e) {
                sendError(exchange, 503, "Server task queue is unavailable or full");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sendError(exchange, 503, "HTTP worker was interrupted");
            }
        } finally {
            exchange.close();
        }
    }

    private void handlePlayerInventoryInit(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/player/inventory/init".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "POST");
                return;
            }
            PlayerSession session = requireSession(exchange);
            if (session == null) return;
            try {
                final String cookie = exchange.getRequestHeaders().getFirst("Cookie");
                final String expectedActor = exchange.getRequestHeaders().getFirst("X-GTWeb-Player");
                JsonObject inventory = runtime.callOnServerThread(() -> {
                    if (!session.uuid.toString().equals(expectedActor) || runtime.auth().sessionFromCookieHeader(cookie) != session)
                        throw new ServerActions.ActionProblem(409, "请求身份已变化");
                    return PlayerInventoryAccess.initialize(runtime.server(), session.uuid, session.name);
                },
                    5000L);
                JsonObject response = new JsonObject();
                response.addProperty("ok", true);
                response.add("inventory", inventory);
                sendJson(exchange, 200, response);
            } catch (TimeoutException e) {
                sendError(exchange, 504, "Timed out creating the playerdata on the server thread");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ServerActions.ActionProblem) {
                    sendError(exchange, ((ServerActions.ActionProblem) cause).status, cause.getMessage());
                } else {
                    GtnhWebTerminal.LOG.error("Could not initialize the player backpack", cause);
                    sendError(exchange, 500, "Could not initialize the player backpack");
                }
            } catch (RejectedExecutionException e) {
                sendError(exchange, 503, "Server task queue is unavailable or full");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sendError(exchange, 503, "HTTP worker was interrupted");
            }
        } finally {
            exchange.close();
        }
    }

    private void handleSnapshot(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/snapshot".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            PlayerSession session = requireSession(exchange);
            if (session == null) return;
            final String cookie = exchange.getRequestHeaders().getFirst("Cookie");
            String json;
            try {
                json = runtime.callOnServerThread(() -> {
                    if (runtime.auth().sessionFromCookieHeader(cookie) != session) return null;
                    return runtime.snapshotJson(session.uuid);
                }, 2500L);
                if (json == null) { sendError(exchange, 401, "登录已过期"); return; }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sendError(exchange, 503, "快照请求中断");
                return;
            } catch (TimeoutException | ExecutionException | RejectedExecutionException e) {
                sendError(exchange, 503, "个人工厂暂时无法同步");
                return;
            }
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.getResponseHeaders().set("X-GTWeb-Revision", Long.toString(runtime.revision()));
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        } finally {
            exchange.close();
        }
    }

    private void handleRequest(HttpExchange exchange, boolean recipes) throws IOException {
        try {
            String path = recipes ? "/api/v1/recipes" : "/api/v1/actions";
            if (!path.equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "POST");
                return;
            }
            PlayerSession session = requireSession(exchange);
            if (session == null) return;

            JsonObject request;
            try {
                request = readJsonBody(exchange, MAX_BODY_BYTES);
            } catch (AuthProblem e) {
                sendError(exchange, e.status, e.getMessage());
                return;
            }

            final String cookie = exchange.getRequestHeaders().getFirst("Cookie");
            final String expectedActor = exchange.getRequestHeaders().getFirst("X-GTWeb-Player");
            try {
                JsonObject result = runtime.callOnServerThread(() -> {
                    if (runtime.auth().sessionFromCookieHeader(cookie) != session)
                        throw new ServerActions.ActionProblem(401, "登录已过期");
                    if (!session.uuid.toString().equals(expectedActor))
                        throw new ServerActions.ActionProblem(409, "请求身份已变化");
                    if (recipes) return ServerActions.recipes(runtime.server(), request, session.uuid, session.name);
                    JsonObject actionResult = ServerActions.execute(runtime.server(), request, session.uuid, session.name);
                    String type = request.get("type").getAsString();
                    if (type.startsWith("quest.") || type.endsWith(".quote") || "craft.menu".equals(type) || "craft.search".equals(type) || "craft.plan".equals(type)
                        || "ranch.status".equals(type) || "foundry.status".equals(type) || type.startsWith("hunt.") || type.startsWith("mine.")) return actionResult;
                    actionResult.addProperty("minRevision", runtime.revision() + 1);
                    runtime.requestRefresh();
                    return actionResult;
                }, 2500L);
                JsonObject response = new JsonObject();
                response.addProperty("ok", true);
                response.add("result", result);
                JsonObject actor = new JsonObject();
                actor.addProperty("name", session.name);
                actor.addProperty("uuid", session.uuid.toString());
                response.add("actor", actor);
                sendJson(exchange, 200, response);
                if (!recipes && result.has("minRevision")) GtnhWebTerminal.LOG.info("Web action by {}: {}", session.name, request.get("type"));
            } catch (TimeoutException e) {
                sendError(exchange, 504, recipes ? "Recipe query timed out" : "Server action not confirmed");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ServerActions.ActionProblem) {
                    int status = ((ServerActions.ActionProblem) cause).status;
                    if (!recipes && new JsonPrimitive("build.quote").equals(request.get("type"))
                        && new JsonPrimitive("smeltery").equals(request.get("blueprint"))) {
                        JsonObject error = errorPayload(cause.getMessage());
                        error.add("fuelCheck", SmelteryFuelCheck.UNAVAILABLE.describe());
                        sendJson(exchange, status, error);
                    } else sendError(exchange, status, cause.getMessage());
                } else {
                    GtnhWebTerminal.LOG.error("Action failed on the server thread", cause);
                    sendError(exchange, 500, "Server action failed");
                }
            } catch (RejectedExecutionException e) {
                sendError(exchange, 503, "Server action queue is unavailable or full");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sendError(exchange, 503, "HTTP worker was interrupted");
            }
        } finally {
            exchange.close();
        }
    }

    private void handleFavicon(HttpExchange exchange) throws IOException {
        try {
            exchange.getResponseHeaders().set("Cache-Control", "public, max-age=86400");
            exchange.sendResponseHeaders(204, -1);
        } finally {
            exchange.close();
        }
    }

    private void handleTerminal3dJs(HttpExchange exchange) throws IOException {
        serveStaticAsset(
            exchange,
            "/terminal3d.js",
            "/assets/gtnhwebterminal/web/terminal3d.js",
            "text/javascript; charset=utf-8");
    }

    private void handleArtworkAsset(HttpExchange exchange, boolean sound) throws IOException {
        try {
            if (!(sound ? "/api/v1/artwork/sound" : "/api/v1/artwork/texture").equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            PlayerSession session = requireSession(exchange);
            if (session == null) return;
            String path = queryParam(exchange, "path");
            byte[] bytes = sound ? MiningSounds.read(path) : GtnhArtwork.texture(path);
            if (bytes == null) {
                sendError(exchange, 404, sound ? "No local sound" : "No such GTNH texture");
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", sound ? "audio/ogg" : "image/png");
            exchange.getResponseHeaders().set("Cache-Control", "private, no-cache");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } finally {
            exchange.close();
        }
    }

    private void handleArtworkMeta(HttpExchange exchange) throws IOException {
        try {
            if (!"/api/v1/artwork/meta".equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            if (requireSession(exchange) == null) return;
            JsonObject response = new JsonObject();
            response.addProperty("ok", true);
            JsonObject pack = new JsonObject();
            pack.addProperty("set", "local");
            pack.addProperty("cacheBytes", GtnhArtwork.cachedBytes());
            pack.addProperty("textures", GtnhArtwork.textureCount());
            pack.addProperty("bytes", GtnhArtwork.textureBytes());
            response.add("artwork", pack);
            sendJson(exchange, 200, response);
        } finally {
            exchange.close();
        }
    }

    private static String queryParam(HttpExchange exchange, String name) {
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null) return null;
        try {
            for (String part : raw.split("&")) {
                int eq = part.indexOf('=');
                String key = URLDecoder.decode(eq < 0 ? part : part.substring(0, eq), "UTF-8");
                if (!name.equals(key)) continue;
                return eq < 0 ? "" : URLDecoder.decode(part.substring(eq + 1), "UTF-8");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void serveStaticAsset(HttpExchange exchange, String expectedPath, String resourcePath, String contentType)
        throws IOException {
        try {
            if (!expectedPath.equals(exchange.getRequestURI().getPath())) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            byte[] bytes;
            try (InputStream in = HttpApiServer.class.getResourceAsStream(resourcePath)) {
                if (in == null) {
                    sendError(exchange, 500, "Bundled asset is missing: " + expectedPath);
                    return;
                }
                bytes = readAll(in);
            }
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } finally {
            exchange.close();
        }
    }

    private void handleRoot(HttpExchange exchange) throws IOException {
        try {
            String path = exchange.getRequestURI().getPath();
            if (!"/".equals(path) && !"/index.html".equals(path)) {
                sendError(exchange, 404, "Not found");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendMethodNotAllowed(exchange, "GET");
                return;
            }
            byte[] page;
            try (InputStream in = HttpApiServer.class.getResourceAsStream(PAGE_RESOURCE)) {
                if (in == null) {
                    sendError(exchange, 500, "Bundled page is missing");
                    return;
                }
                page = readAll(in);
            }
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            exchange.getResponseHeaders().set(
                "Content-Security-Policy",
                "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; "
                    + "img-src 'self' data:; base-uri 'none'; frame-ancestors 'none'");
            exchange.sendResponseHeaders(200, page.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(page);
            }
        } finally {
            exchange.close();
        }
    }

    private PlayerSession sessionFromExchange(HttpExchange exchange) {
        return runtime.auth().sessionFromCookieHeader(exchange.getRequestHeaders().getFirst("Cookie"));
    }

    private PlayerSession requireSession(HttpExchange exchange) throws IOException {
        PlayerSession session = sessionFromExchange(exchange);
        String expected = exchange.getRequestHeaders().getFirst("X-GTWeb-Player");
        if (session != null && expected != null && !session.uuid.toString().equals(expected)) {
            sendError(exchange, 409, "Player changed; reload the page");
            return null;
        }
        if (session == null) {
            sendError(exchange, 401, "Sign in with your Minecraft player identity first");
            return null;
        }
        return session;
    }

    private void sendPlayerResponse(HttpExchange exchange, PlayerSession session) throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("ok", true);
        response.add("player", runtime.auth().playerJson(session));
        sendJson(exchange, 200, response);
    }

    private void attachSessionCookie(HttpExchange exchange, PlayerSession session) {
        long maxAge = Math.max(0L, (session.expiresAt - System.currentTimeMillis()) / 1000L);
        StringBuilder cookie = new StringBuilder();
        cookie.append(AuthService.SESSION_COOKIE).append('=').append(session.id);
        cookie.append("; Path=/; HttpOnly; SameSite=Strict; Max-Age=").append(maxAge);
        if (Config.secureCookies) cookie.append("; Secure");
        exchange.getResponseHeaders().add("Set-Cookie", cookie.toString());
    }

    private void clearSessionCookie(HttpExchange exchange) {
        StringBuilder cookie = new StringBuilder();
        cookie.append(AuthService.SESSION_COOKIE).append("=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        if (Config.secureCookies) cookie.append("; Secure");
        exchange.getResponseHeaders().add("Set-Cookie", cookie.toString());
    }

    private JsonObject readJsonBody(HttpExchange exchange, int maxBytes) throws IOException, AuthProblem {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            throw new AuthProblem(415, "Content-Type must be application/json");
        }
        byte[] bytes = readBody(exchange, maxBytes);
        try {
            JsonElement parsed = new JsonParser().parse(new String(bytes, StandardCharsets.UTF_8));
            if (parsed == null || !parsed.isJsonObject()) throw new IllegalArgumentException("JSON object expected");
            return parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new AuthProblem(400, "Invalid JSON body");
        }
    }

    private byte[] readBody(HttpExchange exchange, int maxBytes) throws IOException, AuthProblem {
        String contentLength = exchange.getRequestHeaders().getFirst("Content-Length");
        if (contentLength != null) {
            try {
                if (Long.parseLong(contentLength) > maxBytes) throw new AuthProblem(413, "Request body too large");
            } catch (NumberFormatException ignored) {}
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        try (InputStream in = exchange.getRequestBody()) {
            int read;
            while ((read = in.read(buffer)) >= 0) {
                total += read;
                if (total > maxBytes) throw new AuthProblem(413, "Request body too large");
                out.write(buffer, 0, read);
            }
        }
        return out.toByteArray();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
        return out.toByteArray();
    }

    private void sendJson(HttpExchange exchange, int status, JsonElement payload) throws IOException {
        byte[] bytes = gson.toJson(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        sendJson(exchange, status, errorPayload(message));
    }

    private static JsonObject errorPayload(String message) {
        JsonObject payload = new JsonObject();
        payload.addProperty("ok", false);
        payload.addProperty("error", message == null ? "Request failed" : message);
        return payload;
    }

    private void sendMethodNotAllowed(HttpExchange exchange, String allow) throws IOException {
        exchange.getResponseHeaders().set("Allow", allow);
        sendError(exchange, 405, "Method not allowed");
    }
}
