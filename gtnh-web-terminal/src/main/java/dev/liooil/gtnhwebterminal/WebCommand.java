package dev.liooil.gtnhwebterminal;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.command.CommandGameRule;
import net.minecraft.command.CommandHelp;
import net.minecraft.command.CommandServerKick;
import net.minecraft.command.CommandShowSeed;
import net.minecraft.command.CommandTime;
import net.minecraft.command.ICommand;
import net.minecraft.command.server.CommandBanPlayer;
import net.minecraft.command.server.CommandBroadcast;
import net.minecraft.command.server.CommandEmote;
import net.minecraft.command.server.CommandListBans;
import net.minecraft.command.server.CommandListPlayers;
import net.minecraft.command.server.CommandMessage;
import net.minecraft.command.server.CommandPardonPlayer;
import net.minecraft.command.server.CommandSaveAll;
import net.minecraft.command.server.CommandSaveOn;
import net.minecraft.command.server.CommandScoreboard;
import net.minecraft.command.server.CommandWhitelist;

/**
 * Only for a sender without a player entity. Bind to the implementation in the server's map,
 * never to an untrusted command spelling. Optional mods are never loaded by this class.
 */
enum WebCommand {
    HELP("[页码 | 命令名]", CommandHelp.class),
    LIST("", CommandListPlayers.class),
    TIME("query <daytime | gametime | day>", CommandTime.class),
    RULE("[规则名]", CommandGameRule.class),
    SCORE("<objectives | players | teams> list", CommandScoreboard.class),
    SEED("", CommandShowSeed.class),
    ME("<动作>", CommandEmote.class),
    SAY("<公告>", CommandBroadcast.class),
    TELL("<在线玩家> <消息>", CommandMessage.class),
    KICK("<在线玩家> [原因]", CommandServerKick.class),
    BAN("<玩家> [原因]", CommandBanPlayer.class),
    PARDON("<玩家>", CommandPardonPlayer.class),
    BANLIST("[players]", CommandListBans.class),
    WHITELIST("<list | add 玩家 | remove 玩家 | on | off | reload>", CommandWhitelist.class),
    SAVE("[flush]", CommandSaveAll.class),
    SAVE_ON("", CommandSaveOn.class),
    TPS("", "ic2.core.command.CommandTps"),
    ENTITY_IDS("<名称片段>", "atomicstryker.infernalmobs.common.commands.InfernalCommandFindEntityClass"),
    MUTE("<在线玩家>", "serverutils.command.CmdMute", "serverutils.command.CmdUnmute"),
    FORGE("tps", "net.minecraftforge.server.command.ForgeCommand"),
    SCORE_INFO("<公开目标> <玩家>", "com.enderio.core.common.command.CommandScoreboardInfo"),
    GUIDE("list | search <关键词>", "com.hfstudio.guidenh.guide.internal.GuideCommand"),
    MOD_LIST("list", "glowredman.amazingtrophies.CommandTrophy", "appeng.server.AECommand",
        "serverutils.command.tp.CmdWarp"),
    WORLD_CONFIG("get", "rwg.commands.RwgBiomeListsCommand", "rwg.commands.RwgNoiseCommand",
        "rwg2.commands.RwgNoiseCommand"),
    NAMES("<类别> [数量 1–10]", "astrotibs.villagenames.command.CommandName"),
    ADMIN_INFO("", "org.embeddedt.archaicfix.CommandDebugUpdateQueue",
        "com.sinthoras.hydroenergy.server.commands.HECommandListControllers"),
    MOD_HELP("help", "kubatech.commands.CommandHandler", "com.kuba6000.mobsinfo.command.CommandHandler",
        "mods.railcraft.common.commands.RootCommand"),
    MOD_VERSION("version | help", "buildcraft.core.lib.commands.RootCommand", "forestry.core.commands.RootCommand"),
    INFO("", "rwg.commands.RwgBugInfoCommand", "rwg2.commands.RwgBugInfoCommand",
        "serverutils.command.CmdMotd", "serverutils.command.CmdShutdownTime", "serverutils.command.CmdLeaderboard",
        "mcp.mobius.opis.commands.server.CommandAmountEntities",
        "mcp.mobius.opis.commands.server.CommandHelp", "flaxbeard.thaumicexploration.commands.CommandCheckWarp",
        "dev.rndmorris.salisarcana.common.commands.HelpCommand"),
    PREREQS("<研究或物品>", "dev.rndmorris.salisarcana.common.commands.PrerequisitesCommand"),
    MOTHERSHIP("", "de.katzenpapst.amunra.command.CommandMothershipInfo");

    final String syntax;
    private final List<String> types;
    private static final Map<String, WebCommand> BY_TYPE = new HashMap<>();
    static {
        for (WebCommand kind : values()) for (String type : kind.types) BY_TYPE.put(type, kind);
    }

    WebCommand(String syntax, Class<?> type) { this(syntax, type.getName()); }
    WebCommand(String syntax, String... types) {
        this.syntax = syntax;
        this.types = Arrays.asList(types);
    }

    static WebCommand of(ICommand command) {
        if (command == null) return null;
        // HelpFixer replaces help and ? with a subclass. Only render a local index, never its handler.
        if (command instanceof CommandHelp && "help".equals(command.getCommandName())) return HELP;
        return BY_TYPE.get(command.getClass().getName());
    }

    boolean publicQuery() {
        return this == LIST || this == TIME || this == RULE || this == SCORE
            || this == SCORE_INFO || this == TPS || this == FORGE || this == ENTITY_IDS;
    }

    boolean publicBranch() {
        return this == MOD_LIST || this == NAMES || this == WORLD_CONFIG || this == MOD_HELP || this == MOD_VERSION;
    }

    // Explicitly constrain the syntax even for OPs. In particular, do not let a non-player
    // reach another branch of a command tree whose author assumes it must be the console.
    boolean accepts(String[] args) {
        String first = args.length == 0 ? "" : args[0];
        switch (this) {
            case ME: case SAY: case TELL: case PREREQS: return true;
            case GUIDE: return args.length == 1 && first.equals("list") || args.length >= 2 && first.equals("search");
            case MOD_LIST: return args.length == 1 && first.equals("list");
            case WORLD_CONFIG: return args.length == 1 && first.equals("get");
            case NAMES: return args.length == 1 || args.length == 2 && args[1].matches("[1-9]|10");
            case MOD_VERSION: return args.length == 1 && (first.equals("help") || first.equals("version"));
            case MOD_HELP: return args.length == 1 && first.equals("help");
            case SAVE: return args.length == 0 || args.length == 1 && first.equals("flush");
            case BANLIST: return args.length == 0 || args.length == 1 && first.equals("players");
            case WHITELIST:
                return args.length == 1 && Arrays.asList("list", "on", "off", "reload").contains(first)
                    || args.length == 2 && (first.equals("add") || first.equals("remove")) && playerName(args[1]);
            case KICK: case BAN: return playerName(first);
            case MUTE: case PARDON: return args.length == 1 && playerName(first);
            default: return args.length == 0;
        }
    }

    private static boolean playerName(String value) { return value.matches("[a-zA-Z0-9_]{1,16}"); }

    List<String> arguments(ChatCommands sender, ICommand command, String[] args) {
        int length = args.length;
        switch (this) {
            case TIME:
                if (length == 1) return Arrays.asList("query");
                if (length == 2 && args[0].equals("query")) return Arrays.asList("daytime", "gametime", "day");
                break;
            case FORGE: if (length == 1) return Arrays.asList("tps"); break;
            case GUIDE: if (length == 1) return Arrays.asList("list", "search"); break;
            case MOD_LIST: if (length == 1) return Arrays.asList("list"); break;
            case WORLD_CONFIG: if (length == 1) return Arrays.asList("get"); break;
            case NAMES: return command.addTabCompletionOptions(sender, args);
            case MOD_HELP: if (length == 1) return Arrays.asList("help"); break;
            case MOD_VERSION: if (length == 1) return Arrays.asList("help", "version"); break;
            case SAVE: if (length == 1) return Arrays.asList("flush"); break;
            case BANLIST: if (length == 1) return Arrays.asList("players"); break;
            case WHITELIST:
                if (length == 1) return command.addTabCompletionOptions(sender, args);
                if (length == 2 && (args[0].equals("add") || args[0].equals("remove"))) return sender.visibleNames();
                break;
            case RULE: case SCORE: case SCORE_INFO: case ENTITY_IDS: return sender.queries.options(this, args);
            case MUTE: if (length == 1) return sender.visibleNames(); break;
            case TELL: case KICK: case BAN:
                if (length != 1) break;
                // Use the registered completer and intersect with public names.
                List<String> suggested = command.addTabCompletionOptions(sender, args);
                List<String> names = sender.visibleNames();
                if (suggested != null) names.retainAll(suggested);
                return names;
            case ME: case SAY: case PARDON: case PREREQS: return command.addTabCompletionOptions(sender, args);
            default: break;
        }
        return Collections.emptyList();
    }
}
