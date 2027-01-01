package dev.liooil.gtnhwebterminal;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

/**
 * Operator-only commands. Fixtures and GTIdle preview imports are not HTTP actions.
 */
public final class CommandGtWeb extends CommandBase {

    private final WebTerminalRuntime runtime;

    public CommandGtWeb(WebTerminalRuntime runtime) {
        this.runtime = runtime;
    }

    @Override
    public String getCommandName() {
        return "gtweb";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/gtweb <status|fixture|backpackfixture <player>|importbag <file> <player> <check|apply|claim>|platform <check|cost|build|restore>"
            + "|import <file> <check|apply>>";
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (!runtime.available()) throw new CommandException("Web Terminal is not running");
        if (!sender.canCommandSenderUseCommand(2, getCommandName())) {
            throw new CommandException("You do not have permission to use /gtweb");
        }
        String sub = args.length == 0 ? "status" : args[0].toLowerCase();
        if ("status".equals(sub)) {
            sender.addChatMessage(new ChatComponentText(
                "GTNH Web Terminal " + Tags.VERSION + " | " + runtime.http().listenUrl() + " | snapshot revision "
                    + runtime.revision()));
            sender.addChatMessage(new ChatComponentText(
                runtime.server().isServerInOnlineMode()
                    ? "Player login: online-mode (Microsoft device-code; microsoftClientId "
                        + (Config.microsoftClientId.isEmpty() ? "not configured" : "configured") + ")."
                    : "Player login: offline-mode (Minecraft player name)."));
            return;
        }
        if ("import".equals(sub)) {
            if (args.length != 3 || !("check".equals(args[2]) || "apply".equals(args[2]))) {
                throw new CommandException("Usage: /gtweb import <file> <check|apply> (in gtweb-imports/)");
            }
            boolean apply = "apply".equals(args[2]);
            try {
                String result = GtIdleImport.run(runtime.server().worldServers[0], args[1], apply);
                sender.addChatMessage(new ChatComponentText(result));
            } finally {
                if (apply) runtime.requestRefresh();
            }
            return;
        }
        if ("importbag".equals(sub)) {
            if (args.length != 4 || !Arrays.asList("check", "apply", "claim").contains(args[3])) {
                throw new CommandException("Usage: /gtweb importbag <file> <player> <check|apply|claim>");
            }
            if (runtime.server().isServerInOnlineMode() || !"GTIdleTrial".equals(runtime.server().getFolderName())) {
                throw new CommandException("Backpack import is limited to the offline-mode GTIdleTrial world");
            }
            if (!args[2].matches("[A-Za-z0-9_]{3,16}")) throw new CommandException("Invalid player name");
            UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + args[2]).getBytes(StandardCharsets.UTF_8));
            try {
                String result = PlayerInventoryAccess.importBag(runtime.server(), uuid, args[2], args[1], args[3]);
                sender.addChatMessage(new ChatComponentText(result));
            } catch (ServerActions.ActionProblem e) {
                throw new CommandException(e.getMessage());
            }
            return;
        }
        if ("platform".equals(sub)) {
            if (args.length == 2 && "cost".equals(args[1])) {
                sender.addChatMessage(new ChatComponentText(PlatformPlan.quote()));
                return;
            }
            if (args.length != 2 || !Arrays.asList("build", "restore", "check").contains(args[1])) {
                throw new CommandException("Usage: /gtweb platform <check|cost|build|restore>");
            }
            FactoryPlatform site = new FactoryPlatform(runtime.server().worldServers[0]);
            sender.addChatMessage(new ChatComponentText(site.run(args[1])));
            return;
        }
        if ("backpackfixture".equals(sub)) {
            if (args.length < 2) throw new CommandException("Usage: /gtweb backpackfixture <player>");
            try {
                JsonObject result = PlayerInventoryAccess.setupFixture(runtime.server(), args[1]);
                runtime.requestRefresh();
                int used = result.getAsJsonObject("stats").get("usedSlots").getAsInt();
                sender.addChatMessage(new ChatComponentText(
                    "Backpack fixture ready for " + result.get("name").getAsString() + " (" + result.get("uuid").getAsString()
                        + "): " + used + " main slots filled in the shared backpack."));
                return;
            } catch (ServerActions.ActionProblem e) {
                throw new CommandException(e.getMessage());
            }
        }

        if ("fixture".equals(sub)) {
            try {
                JsonObject fixture = ServerActions.setupFixture(runtime.server());
                runtime.requestRefresh();
                sender.addChatMessage(new ChatComponentText(
                    "Fixture ready: LV Macerator at " + fixture.get("machinePos").getAsString() + ", chest with 2 oak logs at "
                        + fixture.get("chestPos").getAsString() + ". Machine is charged to its LV buffer."));
                return;
            } catch (ServerActions.ActionProblem e) {
                throw new CommandException(e.getMessage());
            }
        }
        throw new CommandException("Usage: " + getCommandUsage(sender));
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, "status", "fixture", "backpackfixture", "importbag", "platform", "import");
        }
        if (args.length == 3 && "import".equals(args[0])) {
            return getListOfStringsMatchingLastWord(args, "check", "apply");
        }
        if (args.length == 4 && "importbag".equals(args[0])) return getListOfStringsMatchingLastWord(args, "check", "apply", "claim");
        if (args.length == 2 && "platform".equals(args[0])) return getListOfStringsMatchingLastWord(args, "check", "cost", "build", "restore");
        return null;
    }
}
