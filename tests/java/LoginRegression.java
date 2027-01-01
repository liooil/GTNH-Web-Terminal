package dev.liooil.gtnhwebterminal;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

import dev.liooil.gtnhwebterminal.AuthService.AuthProblem;
import dev.liooil.gtnhwebterminal.AuthService.PlayerSession;

/** Isolated JVM with the chat fixture's server doubles, the real AuthService and the real tick queue. */
public class LoginRegression {
    static final String PAUSED = "游戏暂停或服务不可用，请恢复后重新登录。";
    static final String BUSY = "服务器正忙，请稍后重试。";

    static class Script extends WebTerminalRuntime {
        final AuthService auth = new AuthService(this);
        final Queue<String> steps = new ArrayDeque<>();
        int calls;

        Script(String... steps) { Collections.addAll(this.steps, steps); }

        @Override <T> T callOnServerThread(Callable<T> task, long ms)
            throws TimeoutException, ExecutionException, InterruptedException {
            assert ms > 0 && ms <= 3500;
            assert auth.activePlayers().isEmpty() : "session issued before permission check";
            calls++;
            String step = steps.poll();
            if (step == null) return super.callOnServerThread(task, ms);
            if ("TIMEOUT".equals(step)) {
                super.callOnServerThread(task, ms); // Result missed the deadline after the task started.
                throw new TimeoutException();
            }
            if ("INTERRUPT".equals(step)) throw new InterruptedException();
            throw new ServerTasks.Refused(step);
        }
    }

    static int sessions(AuthService auth) throws Exception {
        var field = AuthService.class.getDeclaredField("sessions");
        field.setAccessible(true);
        return ((Map<?,?>)field.get(auth)).size();
    }

    static void rejected(AuthService auth, int status, String message) throws Exception {
        try { auth.offlineLogin("Tester"); throw new AssertionError("unexpected login"); }
        catch (AuthProblem problem) {
            assert problem.status == status && problem.getMessage().equals(message) : problem;
        }
        assert sessions(auth) == 0;
    }

    static void scriptedChecks() throws Exception {
        var players = ChatRegression.server.players;
        players.op = true;
        var delayed = new Script("BUSY", "EXPIRED");
        PlayerSession session = delayed.auth.offlineLogin("Tester");
        assert session.op && session.offline && session.name.equals("Tester") && delayed.calls == 3;
        assert session.expiresAt - session.issuedAt == Config.sessionHours * 3600_000L;
        assert sessions(delayed.auth) == 1;
        players.op = false;
        var late = new Script("TIMEOUT");
        assert !late.auth.offlineLogin("Tester").op && late.calls == 2 && sessions(late.auth) == 1;
        for (String code : List.of("EXPIRED","BUSY","TIMEOUT")) {
            var stalled = new Script(code,code,code);
            rejected(stalled.auth,503,BUSY);
            assert stalled.calls == 3;
        }
        for (String code : List.of("WORLD_PAUSED","STOPPING","RESYNC")) {
            var blocked = new Script(code);
            rejected(blocked.auth,503,PAUSED);
            assert blocked.calls == 1;
        }
        var interrupted = new Script("INTERRUPT");
        rejected(interrupted.auth,503,"权限检查已中断，请重新登录。");
        assert Thread.interrupted() && interrupted.calls == 1;
        players.allowed = false;
        var denied = new Script();
        rejected(denied.auth,403,"You are not white-listed on this server!");
        assert denied.calls == 1;
        players.allowed = true;
        System.out.println("PASS EXPIRED/BUSY/started timeout, exhaustion, pause/stop, interruption, whitelist and OP");
    }

    static class Queued extends WebTerminalRuntime {
        final AuthService auth = new AuthService(this);
        volatile int calls;
        Queued(boolean integrated) {
            super(integrated);
            tasks.endTick(tasks.status());
        }

        @Override <T> T callOnServerThread(Callable<T> task, long ms)
            throws TimeoutException, ExecutionException, InterruptedException {
            calls++;
            return tasks.submit(task, ms, null);
        }

        void awaitPending() throws InterruptedException {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (tasks.pending() == 0 && System.nanoTime() < end) Thread.sleep(1);
            assert tasks.pending() == 1;
        }
    }

    static void queueChecks(ExecutorService workers) throws Exception {
        for (boolean stop : List.of(false,true)) {
            var host = new Queued(!stop);
            Future<?> request = workers.submit(() -> { rejected(host.auth,503,PAUSED); return null; });
            host.awaitPending();
            if (stop) host.tasks.close();
            else {
                host.tasks.sample(true);
                host.tasks.sample(false);
                host.tasks.endTick(host.tasks.status());
            }
            request.get(1,TimeUnit.SECONDS);
            host.tasks.drain();
            assert host.tasks.pending() == 0 && host.calls == 1 && sessions(host.auth) == 0;
        }
        var changed = new Queued(true) {
            @Override <T> T callOnServerThread(Callable<T> task, long ms) {
                calls++;
                tasks.sample(true);
                tasks.sample(false);
                tasks.endTick(tasks.status());
                throw new ServerTasks.Refused("BUSY");
            }
        };
        rejected(changed.auth,503,PAUSED);
        assert changed.calls == 1;
        System.out.println("PASS queued login cancelled on pause/stop, no replay across a pause and resume");

        // Optional full-duration check. Both waits use the actual production timeouts and no MC server.
        if (!"1".equals(System.getenv("GTWEB_LOGIN_STALL_TEST"))) return;
        var saves = new Queued(false);
        var offline = new Queued(false);
        long start = System.nanoTime();
        Future<PlayerSession> login = workers.submit(() -> saves.auth.offlineLogin("Tester"));
        Future<?> blocked = workers.submit(() -> { rejected(offline.auth,503,BUSY); return null; });
        saves.awaitPending();
        offline.awaitPending();
        Thread.sleep(10_000L);
        assert !login.isDone() && sessions(saves.auth) == 0;
        saves.tasks.drain();
        assert login.get(1,TimeUnit.SECONDS).offline && sessions(saves.auth) == 1 && saves.calls == 3;
        long completed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        blocked.get(3,TimeUnit.SECONDS);
        long exhausted = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        offline.tasks.drain();
        assert offline.calls == 3 && offline.tasks.pending() == 0 && sessions(offline.auth) == 0;
        assert exhausted <= 12_000 : exhausted;
        System.out.println("PASS actual tick stall: recovered in "+completed+" ms, busy 503 in "+exhausted+" ms");
    }

    static void microsoftChecks() throws Exception {
        // Only this fixture process gets the protocol handler. No sockets, real accounts or credentials.
        Map<String,Integer> requests = new HashMap<>();
        URL.setURLStreamHandlerFactory(protocol -> !"https".equals(protocol) ? null : new URLStreamHandler() {
            protected URLConnection openConnection(URL url) {
                return new HttpURLConnection(url) {
                    public void connect() {}
                    public void disconnect() {}
                    public boolean usingProxy() { return false; }
                    public int getResponseCode() { return 200; }
                    public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
                    public InputStream getInputStream() {
                        String path = url.getPath();
                        requests.merge(path,1,Integer::sum);
                        String reply = switch (path) {
                            case "/consumers/oauth2/v2.0/devicecode" ->
                                "{\"device_code\":\"fixture\",\"user_code\":\"demo\",\"verification_uri\":\"https://example.invalid\"}";
                            case "/consumers/oauth2/v2.0/token", "/authentication/login_with_xbox" ->
                                "{\"access_token\":\"fixture\"}";
                            case "/user/authenticate", "/xsts/authorize" ->
                                "{\"Token\":\"fixture\",\"DisplayClaims\":{\"xui\":[{\"uhs\":\"fixture\"}]}}";
                            case "/minecraft/profile" ->
                                "{\"id\":\"11111111111111111111111111111111\",\"name\":\"OnlineTester\"}";
                            default -> throw new AssertionError(path);
                        };
                        return new ByteArrayInputStream(reply.getBytes(StandardCharsets.UTF_8));
                    }
                };
            }
        });
        Config.microsoftClientId = "fixture";
        var login = new Script("EXPIRED","BUSY");
        String id = login.auth.startMicrosoftFlow().get("flowId").getAsString();
        PlayerSession session = login.auth.pollMicrosoftFlow(id).session;
        assert !session.offline && session.name.equals("OnlineTester") && login.calls == 3;
        assert session == login.auth.pollMicrosoftFlow(id).session && sessions(login.auth) == 1;
        assert requests.size() == 6 && requests.values().stream().allMatch(n -> n == 1) : requests;
        var failed = new Script("TIMEOUT","EXPIRED","BUSY");
        String other = failed.auth.startMicrosoftFlow().get("flowId").getAsString();
        try { failed.auth.pollMicrosoftFlow(other); throw new AssertionError(); }
        catch (AuthProblem error) { assert error.status == 503 && error.getMessage().equals(BUSY); }
        try { failed.auth.pollMicrosoftFlow(other); throw new AssertionError(); }
        catch (AuthProblem error) { assert error.status == 410; }
        assert sessions(failed.auth) == 0 && requests.values().stream().allMatch(n -> n == 2);
        System.out.println("PASS Microsoft flow, one exchange per stage, no code replay or duplicate session");
    }

    public static void main(String[] args) throws Exception {
        scriptedChecks();
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try { queueChecks(workers); } finally { workers.shutdownNow(); }
        microsoftChecks();
    }
}
