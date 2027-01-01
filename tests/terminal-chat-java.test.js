import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { basename, delimiter, resolve } from 'node:path';
import { it } from 'vitest';

const jdk = process.env.GTNH_JAVA_HOME || process.env.JAVA_HOME;
const build = resolve('gtnh-web-terminal/build');
const mc = resolve(build,'classes/java/patchedMc');
const modules = resolve(process.env.GRADLE_USER_HOME || resolve(homedir(),'.gradle'),'caches/modules-2/files-2.1');

// Real patched 1.7.10 CommandHandler, vanilla commands, component/packet codecs and Netty pipeline.
// Run Gradle classes first. No server, socket, Minecraft bootstrap or external player files.
it.skipIf(!jdk || !existsSync(mc))('executes the chat bridge through the 1.7.10 command manager and a memory channel', () => {
  const jars = readdirSync(modules,{recursive:true})
    .filter(x=>/^(gson-2.2.4|guava-17.0|log4j-api-2.0-beta9-fixed|commons-lang3-3.3.2|commons-io-2.4|authlib-1.5.21|netty-all-4.0.10.Final)\.jar$/.test(basename(x)))
    .map(x=>resolve(modules,x));
  mkdirSync(resolve(build,'tmp'),{recursive:true});
  const dir = mkdtempSync(resolve(build,'tmp/chat-test-'));
  // With the pack present, run its real FML command registration against the patched server table.
  const helpFixer = process.env.GTWEB_PACK && resolve(process.env.GTWEB_PACK,'mods/HelpFixer-1.3.2.jar');
  const usePack = helpFixer && existsSync(helpFixer);
  if (usePack) jars.push(helpFixer);
  const cp = [dir,mc,resolve(build,'resources/patchedMc'),...jars].join(delimiter);
  const run = (exe,args) => execFileSync(resolve(jdk,'bin',exe),args,{cwd:dir,stdio:'inherit',windowsHide:true,timeout:45000});
  try {
    const files = ['AuthService','ChatService','ChatCommands','WebCommand','WebQueries','CommandDescriptions','CommandFeedback','ServerTasks'].map(n=>
      resolve('gtnh-web-terminal/src/main/java/dev/liooil/gtnhwebterminal',n+'.java'));
    for (const [name,code] of Object.entries(doubles())) {
      writeFileSync(resolve(dir,name+'.java'),code);
      files.push(name+'.java');
    }
    run('javac',['-proc:none','-encoding','UTF-8','-cp',cp,'-d','.',...files,resolve('tests/java/ChatRegression.java'),
      resolve('tests/java/LoginRegression.java')]);
    run('java',['-ea','-cp',cp,'dev.liooil.gtnhwebterminal.ChatRegression',usePack?'pack':'fixture']);
    run('java',['-ea','-cp',cp,'dev.liooil.gtnhwebterminal.LoginRegression']);
  } finally {
    if (dir.startsWith(resolve(build,'tmp/chat-test-'))) rmSync(dir,{recursive:true,force:true});
  }
},60000);

function doubles() {
  return {
    World: `package net.minecraft.world;
      public class World {
        public final GameRules rules = new GameRules();
        public final net.minecraft.scoreboard.Scoreboard board = new net.minecraft.scoreboard.Scoreboard();
        public GameRules getGameRules(){return rules;}
        public net.minecraft.scoreboard.Scoreboard getScoreboard(){return board;}
        public long getWorldTime(){return 48013;}
        public long getTotalWorldTime(){return 78901;}
        public long getSeed(){return 7654321;}
        public net.minecraft.util.ChunkCoordinates getSpawnPoint(){throw new AssertionError("no player location");}
      }`,
    WorldServer: `package net.minecraft.world;
      public class WorldServer extends World {}`,
    AECommand: `package appeng.server;
      import net.minecraft.command.*;
      public final class AECommand extends CommandBase {
        public static boolean broken;
        public static final String LIST="Chunklogger, Supporters, profile, toggleFullAccess, toggleDebugPaths, toggleDebugTiming";
        public String getCommandName(){return "ae2";}
        public String getCommandUsage(ICommandSender sender){return "commands.ae2.usage";}
        public int getRequiredPermissionLevel(){return 0;}
        public void processCommand(ICommandSender sender,String[] args) {
          assert java.util.Arrays.equals(args,new String[]{"list"});
          // Matches AECommand.func_71515_b, bytecode offsets 89-122 in rv3-beta-1104.
          throw new WrongUsageException(broken?"permission denied":LIST);
        }
      }`,
    CmdWarp: `package serverutils.command.tp;
      public class CmdWarp extends glowredman.amazingtrophies.CommandTrophy {
        public String getCommandName(){return "warp";}
      }`,
    CmdMute: `package serverutils.command;
      public class CmdMute extends net.minecraft.command.CommandBase {
        public String getCommandName(){return "mute";}
        public String getCommandUsage(net.minecraft.command.ICommandSender s){return "/mute <player>";}
        public void processCommand(net.minecraft.command.ICommandSender s,String[] args){throw new AssertionError("invalid target");}
      }`,
    Forestry: `package forestry.core.commands;
      class RootCommand extends buildcraft.core.lib.commands.RootCommand {
        public String getCommandName(){return "forestry";}
      }
      public class Forestry {
        public static net.minecraft.command.ICommand command(){return new RootCommand();}
      }`,
    RootCommand: `package buildcraft.core.lib.commands;
      import net.minecraft.command.*;
      public class RootCommand extends CommandBase {
        public String getCommandName(){return "buildcraft";}
        public String getCommandUsage(ICommandSender sender){return "/buildcraft help";}
        public void processCommand(ICommandSender sender,String[] args){throw new CommandException("denied");}
      }`,
    CommandTrophy: `package glowredman.amazingtrophies;
      import net.minecraft.command.*;
      public class CommandTrophy extends CommandBase {
        public String getCommandName(){return "trophy";}
        public String getCommandUsage(ICommandSender sender){return "/trophy list";}
        public void processCommand(ICommandSender sender,String[] args) {
          assert java.util.Arrays.equals(args,new String[]{"list"});
          assert !sender.canCommandSenderUseCommand(4,"trophy");
          sender.addChatMessage(new net.minecraft.util.ChatComponentText("trophy catalog"));
        }
      }`,
    RwgBugInfoCommand: `package rwg2.commands;
      import net.minecraft.command.*;
      public class RwgBugInfoCommand extends CommandBase {
        public String getCommandName(){return "rwg_buginfo";}
        public String getCommandUsage(ICommandSender sender){return "/rwg_buginfo";}
        public boolean canCommandSenderUseCommand(ICommandSender sender){return true;}
        public void processCommand(ICommandSender sender,String[] args) {
          assert args.length==0;
          sender.addChatMessage(new net.minecraft.util.ChatComponentText("rwg-info"));
        }
      }`,
    MinecraftServer: `package net.minecraft.server;
      import net.minecraft.command.*;
      import net.minecraft.server.management.ServerConfigurationManager;
      public class MinecraftServer {
        public static MinecraftServer instance;
        public final net.minecraft.world.WorldServer[] worldServers={new net.minecraft.world.WorldServer()};
        public net.minecraft.world.WorldServer worldServerForDimension(int d){assert d==0;return worldServers[0];}
        public final long[] tickTimeArray={50000000L};
        public CommandHandler commands;
        public final ServerConfigurationManager players = new ServerConfigurationManager();
        public static MinecraftServer getServer(){return instance;}
        public ServerConfigurationManager getConfigurationManager(){return players;}
        public ICommandManager getCommandManager(){return commands;}
        public int level=4;
        public int getOpPermissionLevel(){return level;}
        public boolean isDedicatedServer(){return true;}
        public boolean isServerInOnlineMode(){return false;}
        public boolean isSinglePlayer(){return false;}
        public int getCurrentPlayerCount(){return 1;}
        public int getMaxPlayers(){return 5;}
        public String[] names={"Alex","","Bea"};
        public String[] getAllUsernames(){return names;}
      }`,
    ServerConfigurationManager: `package net.minecraft.server.management;
      import com.mojang.authlib.GameProfile;
      import net.minecraft.entity.player.EntityPlayerMP;
      import net.minecraft.util.*;
      public class ServerConfigurationManager {
        public boolean allowed=true,op;
        public EntityPlayerMP live;
        public final java.util.List<EntityPlayerMP> playerEntityList=new java.util.ArrayList<>();
        public java.util.List<String> sent=new java.util.ArrayList<>();
        final UserListOps ops=new UserListOps(new java.io.File("ops.json"));
        final UserListBans bans=new UserListBans(new java.io.File("bans.json"));
        final BanList ips=new BanList(new java.io.File("ips.json"));
        public BanList getBannedIPs(){return ips;}
        public boolean func_152607_e(GameProfile p){return allowed;}
        public boolean func_152596_g(GameProfile p){return op;}
        public UserListBans func_152608_h(){return bans;}
        public UserListOps func_152603_m(){return ops;}
        public String func_152609_b(boolean ids){return "Alex, Bea, Vanished";}
        public EntityPlayerMP func_152612_a(String name){return live!=null && name.equals(live.getCommandSenderName()) ? live : null;}
        public void sendChatMsgImpl(IChatComponent c,boolean system){assert !system;sent.add(c.getUnformattedText());}
        public void sendChatMsg(IChatComponent c){sent.add(c.getUnformattedText());}
      }`,
    EntityPlayer: `package net.minecraft.entity.player;
      import net.minecraft.util.*;
      import com.mojang.authlib.GameProfile;
      public abstract class EntityPlayer implements net.minecraft.command.ICommandSender {
        public GameProfile profile;
        public enum EnumChatVisibility {FULL,HIDDEN}
        public GameProfile getGameProfile(){return profile;}
        public String getCommandSenderName(){return profile.getName();}
        public java.util.UUID getUniqueID(){return profile.getId();}
        public IChatComponent func_145748_c_(){return new ChatComponentText("["+getCommandSenderName()+"]");}
        public ChunkCoordinates getPlayerCoordinates(){return new ChunkCoordinates(5,6,7);}
        public net.minecraft.world.World getEntityWorld(){return null;}
      }`,
    EntityPlayerMP: `package net.minecraft.entity.player;
      import net.minecraft.util.*;
      import io.netty.channel.*;
      import io.netty.channel.embedded.EmbeddedChannel;
      public class EntityPlayerMP extends EntityPlayer {
        public net.minecraft.server.MinecraftServer mcServer;
        public EntityPlayerMP playerNetServerHandler=this, playerEntity=this, netManager=this;
        public boolean op,denyList;
        public final EmbeddedChannel net = new EmbeddedChannel(new ChannelOutboundHandlerAdapter());
        public boolean isChannelOpen(){return net.isOpen();}
        public Channel channel(){return net;}
        public EnumChatVisibility func_147096_v(){return EnumChatVisibility.FULL;}
        public boolean canCommandSenderUseCommand(int n,String s){return !(denyList && s.equals("list")) && (op || n==0);}
        public void addChatMessage(IChatComponent m) {
          net.eventLoop().execute(()->net.writeAndFlush(new net.minecraft.network.play.server.S02PacketChat(m)));
        }
      }`,
    MinecraftForge: `package net.minecraftforge.common;
      public class MinecraftForge {
        public static cpw.mods.fml.common.eventhandler.EventBus EVENT_BUS=new cpw.mods.fml.common.eventhandler.EventBus();
      }`,
    FMLServerStartingEvent: `package cpw.mods.fml.common.event;
      public class FMLServerStartingEvent {
        public void registerServerCommand(net.minecraft.command.ICommand command) {
          net.minecraft.server.MinecraftServer.instance.commands.registerCommand(command);
        }
      }`,
    Loader: `package cpw.mods.fml.common;
      public class Loader {public static boolean isModLoaded(String mod){return "serverutilities".equals(mod);}}`,
    ICommandWithPermission: `package serverutils.ranks;
      public interface ICommandWithPermission {String serverutilities$getPermissionNode();}`,
    Ranks: `package serverutils.ranks;
      import cpw.mods.fml.common.eventhandler.Event;
      public class Ranks {
        public static final Ranks INSTANCE = new Ranks();
        public Event.Result result=Event.Result.DEFAULT;
        public Event.Result getPermissionResult(com.mojang.authlib.GameProfile p,String node,boolean check){
          assert p.getName().equals("Alex") && node.equals("help") && check;
          return result;
        }
      }`,
    CommandEvent: `package net.minecraftforge.event;
      import net.minecraft.command.*;
      public class CommandEvent extends cpw.mods.fml.common.eventhandler.Event {
        public final ICommand command;
        public final ICommandSender sender;
        public String[] parameters;
        public Throwable exception;
        public boolean isCancelable(){return true;}
        public CommandEvent(ICommand c,ICommandSender s,String[] a){command=c;sender=s;parameters=a;}
      }`,
    EventBus: `package cpw.mods.fml.common.eventhandler;
      import net.minecraftforge.event.CommandEvent;
      public class EventBus {
        public java.util.function.Consumer<CommandEvent> observer;
        public boolean cancel;
        public String rewrite;
        public boolean post(Event e){
          CommandEvent command=(CommandEvent)e;
          observer.accept(command);
          if(cancel)e.setCanceled(true);
          if(rewrite!=null)command.parameters[0]=rewrite;
          return e.isCanceled();
        }
      }`,
    ForgeHooks: `package net.minecraftforge.common;
      import net.minecraft.util.*;
      import net.minecraft.entity.player.EntityPlayerMP;
      import net.minecraftforge.event.ServerChatEvent;
      public class ForgeHooks {
        public static java.util.function.Consumer<ServerChatEvent> observer;
        public static boolean cancel;
        public static IChatComponent newChatWithLinks(String text){return new ChatComponentText(text);}
        public static ChatComponentTranslation onServerChatEvent(EntityPlayerMP p,String raw,ChatComponentTranslation text) {
          ServerChatEvent e=new ServerChatEvent(p,raw,text){public boolean isCancelable(){return true;}};
          observer.accept(e);
          if(cancel)e.setCanceled(true);
          return cancel?null:e.component;
        }
      }`
  };
}
