package dev.liooil.gtnhwebterminal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

/**
 * Read-only views for commands whose vanilla handlers combine reads and writes, require an entity,
 * or expose hidden state to non-players. Never grant a higher permission level to the sender.
 */
final class WebQueries {
    private final MinecraftServer server;
    private final String self;

    WebQueries(MinecraftServer server, String self) {
        this.server = server;
        this.self = self;
    }

    List<String> visibleNames() {
        // ServerUtilities masks vanished players as empty strings in getAllUsernames.
        List<String> names = new ArrayList<>();
        for (String name : server.getAllUsernames()) if (name != null && !name.trim().isEmpty()) names.add(name);
        return names;
    }

    // Presence is display-only. Never feed these names to selectors, tell, moderation or completion.
    List<String> roster(AuthService auth) {
        Set<String> taken = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        List<String> names = new ArrayList<>();
        for (String name : visibleNames()) if (taken.add(name)) names.add(name);
        Set<UUID> inGame = new HashSet<>();
        for (EntityPlayerMP player : server.getConfigurationManager().playerEntityList) {
            if (player == null) continue;
            inGame.add(player.getUniqueID());
            taken.add(player.getCommandSenderName());
            taken.add(player.getGameProfile().getName());
        }
        List<String> online = new ArrayList<>();
        for (Map.Entry<UUID, String> entry : auth.activePlayers().entrySet())
            if (!inGame.contains(entry.getKey()) && !taken.contains(entry.getValue())) online.add(entry.getValue());
        Collections.sort(online);
        for (String name : online) if (taken.add(name)) names.add(name + "（仅网页）");
        return names;
    }

    private List<String> subjects() {
        List<String> names = visibleNames();
        if (!names.contains(self)) names.add(self);
        return names;
    }

    private World world() { return server.worldServers[0]; }

    private List<String> objectives() {
        Scoreboard board = world().getScoreboard();
        List<String> names = new ArrayList<>();
        // Only the tab list, sidebar and below-name objectives are sent to ordinary clients.
        for (int slot = 0; slot < 3; slot++) {
            ScoreObjective objective = board.func_96539_a(slot);
            if (objective != null && !names.contains(objective.getName())) names.add(objective.getName());
        }
        return names;
    }

    private List<String> rules() {
        // Do not disclose arbitrary strings placed in mod-defined rules.
        GameRules rules = world().getGameRules();
        List<String> keys = new ArrayList<>();
        for (String key : new GameRules().getRules())
            if (rules.hasRule(key) && rules.getGameRuleStringValue(key).matches("true|false")) keys.add(key);
        return keys;
    }

    List<String> options(WebCommand kind, String[] args) {
        if (kind == WebCommand.ENTITY_IDS && args.length == 1)
            return new ArrayList<>(EntityList.classToStringMapping.values());
        if (kind == WebCommand.RULE && args.length == 1) return rules();
        if (kind == WebCommand.SCORE_INFO) {
            if (args.length == 1) return objectives();
            if (args.length == 2 && objectives().contains(args[0])) return subjects();
        }
        if (kind == WebCommand.SCORE) {
            List<String> categories = Arrays.asList("objectives", "players", "teams");
            if (args.length == 1) return categories;
            if (args.length == 2 && categories.contains(args[0])) return Collections.singletonList("list");
            if (args.length == 3 && "list".equals(args[1])) {
                if ("players".equals(args[0])) return subjects();
                if ("teams".equals(args[0])) return new ArrayList<>(world().getScoreboard().getTeamNames());
            }
        }
        return Collections.emptyList();
    }

    private static String join(List<String> values) {
        return values.isEmpty() ? "暂无公开记录" : String.join(", ", values);
    }

    private String scores(String player, List<String> objectives) {
        if (!subjects().contains(player)) return "没有该玩家的公开记录";
        List<String> values = new ArrayList<>();
        for (Score score : world().getScoreboard().func_96510_d(player).values()) {
            String key = score.func_96645_d().getName();
            if (objectives.contains(key)) values.add(key + " = " + score.getScorePoints());
        }
        return join(values);
    }

    private String scoreboard(String[] args) {
        if (args.length < 2 || args.length > 3 || !"list".equals(args[1])) return null;
        Scoreboard board = world().getScoreboard();
        if ("objectives".equals(args[0]) && args.length == 2) return join(objectives());
        if ("players".equals(args[0])) {
            List<String> keys = objectives();
            if (args.length == 3) return scores(args[2], keys);
            List<String> players = new ArrayList<>();
            for (String name : subjects()) {
                for (Score score : board.func_96510_d(name).values())
                    if (keys.contains(score.func_96645_d().getName())) { players.add(name); break; }
            }
            return join(players);
        }
        if ("teams".equals(args[0])) {
            if (args.length == 2) return join(new ArrayList<>(board.getTeamNames()));
            if (board.getTeam(args[2]) == null) return "暂无公开记录";
            List<String> names = subjects();
            names.retainAll(board.getTeam(args[2]).getMembershipCollection());
            return join(names);
        }
        return null;
    }

    // A null result means invalid arguments. No query falls through to a writable command handler.
    String query(WebCommand kind, String[] args) {
        switch (kind) {
            case ENTITY_IDS:
                // Infernal Mobs only writes the result to the server log. Return registered IDs,
                // never class names, positions, entity data or the contents of the log.
                if (args.length == 0) return null;
                String filter = String.join(" ", args).toLowerCase(Locale.ROOT);
                List<String> ids = new ArrayList<>();
                for (String id : EntityList.classToStringMapping.values())
                    if (id != null && id.toLowerCase(Locale.ROOT).contains(filter)) ids.add(id);
                Collections.sort(ids);
                return join(ids);
            case TIME:
                if (args.length != 2 || !"query".equals(args[0])) return null;
                if ("day".equals(args[1])) return "主世界天数 " + world().getWorldTime() / 24000L;
                if ("daytime".equals(args[1])) return "主世界日内刻 " + world().getWorldTime() % 24000L;
                if ("gametime".equals(args[1])) return "主世界总刻 " + world().getTotalWorldTime();
                return null;
            case RULE:
                if (args.length == 0) return join(rules());
                if (args.length != 1 || !rules().contains(args[0])) return null;
                return args[0] + " = " + world().getGameRules().getGameRuleStringValue(args[0]);
            case SCORE: return scoreboard(args);
            case SCORE_INFO:
                if (args.length != 2 || !objectives().contains(args[0])) return null;
                return scores(args[1], Collections.singletonList(args[0]));
            case FORGE: case TPS:
                if (kind == WebCommand.FORGE ? args.length != 1 || !"tps".equals(args[0]) : args.length != 0)
                    return null;
                double ms = Arrays.stream(server.tickTimeArray).average().orElse(0) / 1_000_000.0;
                if (ms <= 0) return "服务器尚无计时样本";
                return String.format(Locale.ROOT, "全服 %.2f TPS · %.2f ms/tick", Math.min(20, 1000 / ms), ms);
            default: return null;
        }
    }
}
