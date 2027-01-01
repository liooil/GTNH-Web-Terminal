'use strict';
// Standalone Java fixture, no Forge launch. All writable paths are in a fresh OS temp dir.
const fs = require('node:fs'), path = require('node:path'), os = require('node:os');
const {execFileSync} = require('node:child_process');
const project = path.resolve(__dirname, '..');
const gradle = process.env.GRADLE_USER_HOME || path.join(os.homedir(),'.gradle');
const jdk = process.env.QUEST_JDK || path.join(gradle,'jdks/eclipse_adoptium-21-amd64-windows.2');
const bq = process.env.QUEST_JAR || path.resolve(project,'../../play/gtnh-runtime/terminal-import-8767/mods/BetterQuesting-3.8.96-GTNH.jar');
// Loading GtnhI18n also verifies GregTech material types used by the existing item labels.
const gt = process.env.QUEST_GT_JAR || path.join(path.dirname(bq),'gregtech-5.09.54.279.jar');
const srg = process.env.QUEST_SRG || path.join(gradle,'caches/minecraft/net/minecraftforge/forge/1.7.10-10.13.4.1614-1.7.10/unpacked/srgs/srg-mcp.srg');
const modules = path.join(gradle,'caches/modules-2/files-2.1');
const jars = fs.readdirSync(modules,{recursive:true})
  .filter(x=>/^(asm-debug-all-5.0.3|gson-2.2.4|guava-17.0|log4j-api-2.0-beta9-fixed|commons-lang3-3.3.2|commons-io-2.4|authlib-1.5.21|launchwrapper-1.12|trove4j-3.0.3|netty-all-4.0.10.Final)\.jar$/.test(path.basename(x)))
  .map(x=>path.join(modules,x));
const tmp = fs.mkdtempSync(path.join(os.tmpdir(),'gtweb-quest-'));
const cp = [tmp,path.join(project,'src/main/resources'),process.env.GTWEB_CLASSES || path.join(project,'build/classes/java/main'),
  path.join(project,'build/classes/java/patchedMc'),bq,gt,
  path.join(path.dirname(bq),'AppleCore-3.3.13.jar'),path.join(path.dirname(bq),'SpiceOfLife-2.2.13-carrot.jar'),...jars].join(path.delimiter);
const run = (exe,args)=>execFileSync(path.resolve(jdk,'bin',exe),args,{cwd:tmp,stdio:'inherit',windowsHide:true,timeout:90000});
try {
  // Forge 1.7.10 itemMatches semantics, without launching FML's registration lifecycle.
  // Local mutable list only. Instance identity and removal are checked by the production planner.
  // Compile the actual patched 1.7.10 two-stack repair branch before the stub registry loop.
  const manager=fs.readFileSync(path.join(project,'build/rfg/minecraft-src/java/net/minecraft/item/crafting/CraftingManager.java'),'utf8');
  const repair=manager.split('public ItemStack findMatchingRecipe(')[1].split('int i = 0;')[1].split(/\}\s*else\s*\{\s*for \(j = 0; j < this.recipes/)[0];
  if(!repair.includes('isRepairable()')||repair.includes('this.recipes'))throw Error('Unexpected MC repair branch');
  fs.writeFileSync(path.join(tmp,'CraftingManager.java'),`package net.minecraft.item.crafting;
import net.minecraft.item.*;
public final class CraftingManager {
  private static final CraftingManager instance=new CraftingManager();
  public static CraftingManager getInstance(){return instance;}
  private final java.util.List<IRecipe> rows=new java.util.ArrayList<>();
  public java.util.List<IRecipe> getRecipeList(){return rows;}
  public net.minecraft.item.ItemStack findMatchingRecipe(net.minecraft.inventory.InventoryCrafting grid,net.minecraft.world.World world) {
    int i=0;
    ${repair.replaceAll('p_82787_1_','grid')}}
    for(IRecipe row:rows) if(row.matches(grid,world))return row.getCraftingResult(grid);
    return null;
  }
}`);
  fs.writeFileSync(path.join(tmp,'OreDictionary.java'),`package net.minecraftforge.oredict;
import net.minecraft.item.ItemStack;
public final class OreDictionary {
  private static final java.util.Map<String,java.util.ArrayList<ItemStack>> ores = new java.util.HashMap<>();
  public static java.util.ArrayList<ItemStack> getOres(String name) {
    return ores.computeIfAbsent(name, k -> new java.util.ArrayList<>());
  }
  public static boolean itemMatches(ItemStack target, ItemStack input, boolean strict) {
    return target != null && input != null && target.getItem()==input.getItem()
      && ((!strict && target.getItemDamage()==32767) || target.getItemDamage()==input.getItemDamage());
  }
}`);
  // In-memory server routing only. No FML bootstrap, socket, world or game login.
  fs.writeFileSync(path.join(tmp,'MinecraftServer.java'),`package net.minecraft.server;
import net.minecraft.world.WorldServer;
public class MinecraftServer {
  public WorldServer[] worldServers = { new WorldServer() };
  public boolean integrated;
  public String getServerOwner() { return "fixture"; }
  public boolean isDedicatedServer() { return !integrated; }
  public boolean isServerInOnlineMode() { return integrated; }
  public net.minecraft.server.management.ServerConfigurationManager getConfigurationManager() { return null; }
}`);
  fs.writeFileSync(path.join(tmp,'World.java'), 'package net.minecraft.world; public class World {}');
  fs.writeFileSync(path.join(tmp,'WorldServer.java'),`package net.minecraft.world;
public class WorldServer extends World {
  public final java.util.Random rand=new java.util.Random(37);
  public EnumDifficulty difficultySetting = EnumDifficulty.NORMAL;
  private final GameRules rules = new GameRules();
  public GameRules getGameRules() { return rules; }
  public net.minecraft.world.storage.ISaveHandler getSaveHandler() { return () -> new java.io.File("."); }
}`);
  fs.writeFileSync(path.join(tmp,'ISaveHandler.java'),`package net.minecraft.world.storage;
public interface ISaveHandler { java.io.File getWorldDirectory(); }`);
  fs.writeFileSync(path.join(tmp,'FluidRegistry.java'),`package net.minecraftforge.fluids;
import cpw.mods.fml.common.registry.RegistryDelegate;
public final class FluidRegistry {
  public static boolean isFluidRegistered(Fluid fluid) { return fluid.getName().equals("honey"); }
  static RegistryDelegate<Fluid> makeDelegate(Fluid f) { return new RegistryDelegate.Delegate<>(f,Fluid.class); }
}`);
  run('javac',['-proc:none','-encoding','UTF-8','-classpath',cp,'-d','.', 'CraftingManager.java','OreDictionary.java','FluidRegistry.java',
    'MinecraftServer.java','World.java','WorldServer.java','ISaveHandler.java',path.join(__dirname,'QuestCheck.java'),path.join(__dirname,'KitchenCheck.java'),path.join(__dirname,'WorkshopCheck.java'),
    path.join(__dirname,'QuestHttpCheck.java'),path.join(__dirname,'QuestTextCheck.java')]);
  if(process.argv[2]==='--universal'){
    // Drive the installed CoreMod recipe implementations through a disposable registry.
    const pack=path.dirname(bq);
    const gridCP=[cp,path.join(pack,'GTNewHorizonsCoreMod-2.9.108.jar'),
      path.join(pack,'industrialcraft-2-2.2.828-experimental.jar')].join(path.delimiter);
    fs.writeFileSync(path.join(tmp,'GTUtility.java'),`package gregtech.api.util;
import net.minecraft.item.*;
import net.minecraft.nbt.NBTTagCompound;
public class GTUtility {
  public record ItemId(Item item,int meta,NBTTagCompound tag) {
    public static ItemId createNoCopy(ItemStack x){return new ItemId(x.getItem(),x.getItemDamage(),x.getTagCompound());}
  }
  public static boolean areStacksEqual(ItemStack a,ItemStack b,boolean ignoreNBT) {
    return a!=null&&b!=null&&a.getItem()==b.getItem() &&
      (a.getItemDamage()==b.getItemDamage()||a.getItemDamage()==32767||b.getItemDamage()==32767) &&
      (ignoreNBT||ItemStack.areItemStackTagsEqual(a,b));
  }
}`);
    run('javac',['-proc:none','-encoding','UTF-8','-classpath',gridCP,'-d','.','GTUtility.java',path.join(__dirname,'UniversalGridCheck.java')]);
    run('java',['-ea','-classpath',gridCP,'dev.liooil.gtnhwebterminal.QuestCheck',srg,'--universal']);
    return;
  }
  if(process.argv[2]==='--chapter'||process.argv[2]==='--preflight'){
    fs.writeFileSync(path.join(tmp,'MetaGeneratedTool.java'),'package gregtech.api.items; public abstract class MetaGeneratedTool extends net.minecraft.item.Item {}');
    run('javac',['-proc:none','-encoding','UTF-8','-classpath',cp,'-d','.','MetaGeneratedTool.java',path.join(__dirname,'FirstChapterCheck.java')]);
    const chapterCp=cp+path.delimiter+path.join(path.dirname(bq),'industrialcraft-2-2.2.828-experimental.jar');
    if(process.argv[2]==='--preflight'){
      const pack=path.resolve(process.argv[3]),world=path.join(pack,'GTIdleTrial');
      const test='71f5f4b4-652a-388b-9341-81bd888349a4';
      for(const dir of ['config','playerdata','QuestProgress'])fs.mkdirSync(path.join(tmp,dir));
      const copy=(from,to)=>fs.copyFileSync(from,path.join(tmp,to),fs.constants.COPYFILE_EXCL);
      copy(path.join(pack,'config/gtnhwebterminal.cfg'),'config/gtnhwebterminal.cfg');
      copy(path.join(world,'playerdata',test+'.dat'),'playerdata/'+test+'.dat');
      copy(path.join(world,'betterquesting/QuestProgress',test+'.json'),'QuestProgress/'+test+'.json');
      copy(path.join(world,'betterquesting/QuestDatabase.json'),'definitions.json');
      fs.writeFileSync(path.join(tmp,'FMLInjectionData.java'),'package cpw.mods.fml.relauncher; public class FMLInjectionData {public static Object[] data(){Object[] a=new Object[7];a[6]=new java.io.File(".");return a;}}');
      run('javac',['-proc:none','-encoding','UTF-8','-classpath',chapterCp,'-d','.','FMLInjectionData.java',path.join(__dirname,'DeploymentCheck.java')]);
      run('java',['-ea','-classpath',chapterCp,'dev.liooil.gtnhwebterminal.QuestCheck',srg,'--preflight',test]);
    }else run('java',['-ea','-classpath',chapterCp,'dev.liooil.gtnhwebterminal.QuestCheck',srg,process.argv[3]]);
    return;
  }
  run('java',['-ea','-classpath',cp,'dev.liooil.gtnhwebterminal.QuestCheck',srg]);
  // A separate JVM sees only these data doubles. No player constructor, world load or socket.
  const doubles = {
    ServerConfigurationManager: `package net.minecraft.server.management;
public class ServerConfigurationManager {
  public java.util.List<net.minecraft.entity.player.EntityPlayerMP> playerEntityList = new java.util.ArrayList<>();
}`,
    NetworkManager: `package net.minecraft.network;
public class NetworkManager {
  public boolean open = true;
  public boolean isChannelOpen() { return open; }
}`,
    NetHandlerPlayServer: `package net.minecraft.network;
public class NetHandlerPlayServer {
  public NetworkManager netManager = new NetworkManager();
  public int sent;
  public void sendPacket(Packet p) { sent++; }
}`,
    EntityPlayerMP: `package net.minecraft.entity.player;
import net.minecraft.nbt.*;
public abstract class EntityPlayerMP {
  public java.util.UUID id = java.util.UUID.randomUUID();
  public java.util.UUID getUniqueID() { return id; }
  public String getCommandSenderName() { return "fixture"; }
  public InventoryPlayer inventory = new InventoryPlayer(null);
  public net.minecraft.inventory.Container inventoryContainer, openContainer;
  public net.minecraft.network.NetHandlerPlayServer playerNetServerHandler = new net.minecraft.network.NetHandlerPlayServer();
  public boolean isDead;
  public int dimension;
  public PlayerCapabilities capabilities=new PlayerCapabilities();
  private final net.minecraft.util.FoodStats food=new net.minecraft.util.FoodStats();
  public net.minecraft.util.FoodStats getFoodStats(){return food;}
  public boolean using;
  public boolean isUsingItem(){return using;}
  public float hp=20;
  public float getMaxHealth(){return 20;}
  public float getHealth(){return hp;}
  public void setHealth(float h){hp=h;}
  public int experienceLevel, experienceTotal;
  public float experience;
  public NBTTagCompound data = new NBTTagCompound();
  public NBTTagCompound getEntityData() { return data; }
  public void writeToNBT(NBTTagCompound root) {
    root.setTag("Inventory", inventory.writeToNBT(new NBTTagList()));
    root.setTag("ForgeData", data);
    root.setInteger("XpLevel",experienceLevel);
    root.setFloat("XpP",experience);
    root.setInteger("XpTotal",experienceTotal);
  }
}`
  };
  for (const [name,body] of Object.entries(doubles)) fs.writeFileSync(path.join(tmp,name+'.java'),body);
  run('javac',['-proc:none','-encoding','UTF-8','-classpath',cp,'-d','.',
    ...Object.keys(doubles).map(n=>n+'.java'),path.join(__dirname,'QuestLiveCheck.java')]);
  run('java',['-ea','-classpath',cp,'dev.liooil.gtnhwebterminal.QuestLiveCheck']);
  // Only the encounter JVM sees a synthetic spawn pool and claim switch.
  fs.writeFileSync(path.join(tmp,'BiomeGenBase.java'),`package net.minecraft.world.biome;
import net.minecraft.entity.*;
public class BiomeGenBase {
  public static final BiomeGenBase plains=new BiomeGenBase(), hell=plains, sky=plains;
  public static Class<? extends EntityLiving> next;
  public java.util.List<SpawnListEntry> getSpawnableList(EnumCreatureType type) {
    return java.util.List.of(new SpawnListEntry(next,10,1,1));
  }
  public static class SpawnListEntry extends net.minecraft.util.WeightedRandom.Item {
    public Class<? extends EntityLiving> entityClass;
    public SpawnListEntry(Class<? extends EntityLiving> c,int w,int lo,int hi){super(w);entityClass=c;}
  }
}`);
  fs.writeFileSync(path.join(tmp,'MetaGeneratedTool.java'), 'package gregtech.api.items; public abstract class MetaGeneratedTool extends net.minecraft.item.Item {}');
  run('javac',['-proc:none','-encoding','UTF-8','-classpath',cp,'-d','.','BiomeGenBase.java','MetaGeneratedTool.java',path.join(__dirname,'AdventureCheck.java')]);
  run('java',['-ea','-classpath',cp,'dev.liooil.gtnhwebterminal.AdventureCheck']);
} finally {
  if(path.dirname(tmp)===path.resolve(os.tmpdir()) && path.basename(tmp).startsWith('gtweb-quest-'))
    fs.rmSync(tmp,{recursive:true,force:true});
}
