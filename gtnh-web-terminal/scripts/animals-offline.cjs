'use strict';
// Compile the service, real ecology and persistence against deterministic, in-memory boundaries.
const fs=require('node:fs'), os=require('node:os'), path=require('node:path');
const assert=require('node:assert/strict'), {execFileSync}=require('node:child_process');
const root=path.resolve(__dirname,'..'), src=path.join(root,'src/main/java/dev/liooil/gtnhwebterminal');
const gradle=process.env.GRADLE_USER_HOME||path.join(os.homedir(),'.gradle');
const jdk=process.env.QUEST_JDK||path.join(gradle,'jdks/eclipse_adoptium-21-amd64-windows.2');
const modules=path.join(gradle,'caches/modules-2/files-2.1/com.google.code.gson/gson/2.2.4');
const gson=path.join(modules,fs.readdirSync(modules,{recursive:true}).find(f=>f.endsWith('gson-2.2.4.jar')));
const java=k=>fs.readFileSync(path.join(src,k+'.java'),'utf8');
const source=['Ranch','RanchStore','RanchService','RanchGoods'].map(java).join(' ');
assert.doesNotMatch(source,/setComplete|TaskHunt|QuestEngine|isOnline|\.online\b|playerEntityList|EntityPlayer|LivingDeathEvent|attackEntityFrom|resetUpdateEntityTick|currentTimeMillis/);
assert.match(java('RanchGoods'),/SlotStamp.of/);
assert.match(java('RanchService'),/store\.commit\(next,goods\.changed[\s\S]*QuestEvents\.hunted/);
const dir=fs.mkdtempSync(path.join(root,'build','animals-test-'));
const stubs={
  MinecraftServer:'package net.minecraft.server; public class MinecraftServer {public net.minecraft.world.WorldServer[] worldServers={new net.minecraft.world.WorldServer()};}',
  WorldServer:'package net.minecraft.world; public class WorldServer {public int skylightSubtracted; public WorldServer getSaveHandler(){return this;} public java.io.File getWorldDirectory(){return new java.io.File(".");}}',
  EnumSkyBlock:'package net.minecraft.world; public enum EnumSkyBlock {Sky,Block}',
  Chunk:'package net.minecraft.world.chunk; public class Chunk {public int getSavedLightValue(net.minecraft.world.EnumSkyBlock k,int x,int y,int z){return 15;}public Object getBlock(int x,int y,int z){return net.minecraft.init.Blocks.grass;}}',
  Blocks:'package net.minecraft.init; public class Blocks {public static Object grass=new Object();}'
};
try{
  for(const [n,s] of Object.entries(stubs))fs.writeFileSync(path.join(dir,n+'.java'),s);
  const run=(bin,args)=>execFileSync(path.join(jdk,'bin',bin),args,{cwd:dir,stdio:'inherit',windowsHide:true});
  run('javac',['-encoding','UTF-8','-classpath',gson,'-d','.',...Object.keys(stubs).map(n=>n+'.java'),
    ...['Ranch','Garden','Expedition','Nutrition','RanchStore','RanchService'].map(n=>path.join(src,n+'.java')),path.join(__dirname,'RanchCheck.java'),path.join(__dirname,'GardenCheck.java')]);
  run('java',['-ea','-cp','.'+path.delimiter+gson,'dev.liooil.gtnhwebterminal.RanchCheck']);
  run('java',['-ea','-cp','.'+path.delimiter+gson,'dev.liooil.gtnhwebterminal.GardenCheck']);
}finally{ if(path.dirname(dir)===path.join(root,'build'))fs.rmSync(dir,{recursive:true,force:true}); }
