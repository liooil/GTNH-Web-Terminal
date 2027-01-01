'use strict';
// Compile the actual ledger and Forge adapter against in-memory boundaries. No world files or server.
const fs = require('node:fs'), path = require('node:path'), os = require('node:os');
const {execFileSync} = require('node:child_process'), assert = require('node:assert/strict');
const base = path.resolve(__dirname,'..'), src = path.join(base,'src/main/java/dev/liooil/gtnhwebterminal');
const java = name => fs.readFileSync(path.join(src,name+'.java'),'utf8');
const all = fs.readdirSync(src).filter(n=>n.endsWith('.java')).map(n=>java(n.slice(0,-5))).join('\n');
// The only login observer may notify chat. No placement, inventory changes or progression on login.
const presence = /public void login\(PlayerEvent\.PlayerLoggedInEvent event\) \{\s*if \(Thread\.currentThread\(\) == serverThread\) chat\.presence\(event\.player, true\);\s*\}/;
assert.match(java('WebTerminalRuntime'),presence);
assert.doesNotMatch(all.replace(presence,''),/resetUpdateEntityTick|PlatformGuard|BlockEvent\.PlaceEvent|loadedTileEntityList|new EntityPlayerMP\(|PlayerLoggedInEvent/);
assert.doesNotMatch(java('SnapshotCollector'),/playerEntityList|\.worldServers\s*;|"players"/);
assert.doesNotMatch(java('PlayerInventoryAccess'),/addProperty\("source"/);
assert.doesNotMatch(java('QuestEngine'),/openOffline|func_152357_F|正在游戏中|\.setComplete\(/);
assert.doesNotMatch(fs.readFileSync(path.join(base,'src/main/resources/assets/gtnhwebterminal/web/terminal.js'),'utf8'),/游戏在线|离线存档|inv\.source/);
assert.match(java('ServerActions'),/expectedFrom == null .*explicitSlot && expectedTo == null/);
assert.match(java('ServerActions'),/getMetaTileID\(\) != requireInt\(request, "expectedMachine"\)/);
assert.match(java('ServerActions'),/isAllowedToWork\(\) != requireBoolean\(request, "expectedWorking"\)/);
assert.match(java('QuestEngine'),/if \(!PlotClaims.claimed\(server, due\)\) return/);
assert.match(java('NativeClaims'),/getChunk\(new ChunkDimPos\(pos.chunkXPos, pos.chunkZPos, 0\)\) == null/);
console.log('PASS source guards: chat-only login notification, no placement hook, global tick reset, roster, global tile scan, avatar template or quest presence gate');
const gradle = process.env.GRADLE_USER_HOME || path.join(os.homedir(),'.gradle');
const modules = path.join(gradle,'caches/modules-2/files-2.1');
const jars = fs.readdirSync(modules,{recursive:true}).filter(x=>/^(gson-2.2.4|guava-17.0|log4j-api-2.0-beta9-fixed|commons-lang3-3.3.2)\.jar$/.test(path.basename(x))).map(x=>path.join(modules,x));
const tmp = fs.mkdtempSync(path.join(base,'build','claims-test-'));
const cp = [tmp,path.join(base,'build/classes/java/patchedMc'),...jars].join(path.delimiter);
const bin=path.join(process.env.QUEST_JDK || path.join(gradle,'jdks/eclipse_adoptium-21-amd64-windows.2'),'bin');
const stub = {
  'Loader': 'package cpw.mods.fml.common; public class Loader {public static boolean isModLoaded(String id){return true;}}',
  'MinecraftServer': 'package net.minecraft.server; import net.minecraft.world.*; public class MinecraftServer {public WorldServer[] worldServers={new WorldServer()};}',
  'World': 'package net.minecraft.world; public class World {}',
  'WorldServer': `package net.minecraft.world;
import java.io.File;
import net.minecraft.util.ChunkCoordinates;
import net.minecraftforge.common.ForgeChunkManager.Ticket;
public class WorldServer extends World {
 public int dimensionId,loads; public WorldSavedData saved;
 public WorldServer provider=this, mapStorage=this, theChunkProviderServer=this;
 public WorldServer getSaveHandler(){return this;}
 public File getMapFileFromName(String k){return null;}
 public WorldSavedData loadData(Class c,String k){return saved;}
 public void setData(String k,WorldSavedData v){saved=v;}
 public ChunkCoordinates spawn=new ChunkCoordinates(0,64,0);
 public ChunkCoordinates getSpawnPoint(){return spawn;}
 public void loadChunk(int x,int z){loads++;}
 public final com.google.common.collect.Multimap<ChunkCoordIntPair,Ticket> tickets=com.google.common.collect.HashMultimap.create();
 public com.google.common.collect.Multimap<ChunkCoordIntPair,Ticket> getPersistentChunks(){return tickets;}
}`,
  'ForgeChunkManager': `package net.minecraftforge.common;
import java.util.*;
import net.minecraft.world.*;
public class ForgeChunkManager {
 public enum Type {NORMAL}
 public static class Ticket {
  public WorldServer world; public Set<ChunkCoordIntPair> list=new HashSet<>();
  public Set<ChunkCoordIntPair> getChunkList(){return list;}
  public net.minecraft.nbt.NBTTagCompound getModData(){return new net.minecraft.nbt.NBTTagCompound();}
 }
 public interface OrderedLoadingCallback {
  List<Ticket> ticketsLoaded(List<Ticket> t, World w, int max);
  void ticketsLoaded(List<Ticket> t,World w);
 }
 public static boolean fail;
 public static void setForcedChunkLoadingCallback(Object mod,OrderedLoadingCallback cb){}
 public static Ticket requestTicket(Object mod,WorldServer w,Type type){if(fail)return null; Ticket t=new Ticket(); t.world=w;return t;}
 public static void forceChunk(Ticket t,ChunkCoordIntPair pos){t.list.add(pos);t.world.tickets.put(pos,t);}
 public static void releaseTicket(Ticket t){for(var p:t.list)t.world.tickets.remove(p,t);}
}`
};
try {
 for(const [k,v] of Object.entries(stub))fs.writeFileSync(path.join(tmp,k+'.java'),v);
 const run=(exe,args)=>execFileSync(path.join(bin,exe),args,{cwd:tmp,stdio:'inherit',windowsHide:true});
 run('javac',['-proc:none','-encoding','UTF-8','-classpath',cp,'-d','.',...Object.keys(stub).map(x=>x+'.java'),
    ...['PlotClaims','WorkshopTickets'].map(x=>path.join(src,x+'.java')),path.join(__dirname,'ClaimCheck.java'),path.join(__dirname,'MigrationCheck.java')]);
 if(process.argv[2]==='--migration'){
   const world=path.resolve(process.argv[3]);
   fs.copyFileSync(path.join(world,'data/gtnhwebterminal_plots.dat'),path.join(tmp,'plots.dat'));
   fs.copyFileSync(path.join(world,'level.dat'),path.join(tmp,'level.dat'));
   run('java',['-ea','-classpath',cp,'dev.liooil.gtnhwebterminal.MigrationCheck']);
 }else run('java',['-ea','-classpath',cp,'dev.liooil.gtnhwebterminal.ClaimCheck']);
} finally { if(path.dirname(tmp)===path.join(base,'build'))fs.rmSync(tmp,{recursive:true,force:true}); }
