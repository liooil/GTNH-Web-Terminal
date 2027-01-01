import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { webcrypto } from 'node:crypto';
import { runInNewContext } from 'node:vm';
import { expect, it, vi } from 'vitest';

const mod = resolve('gtnh-web-terminal');
const src = resolve(mod, 'src/main/java/dev/liooil/gtnhwebterminal');
const jdk = process.env.GTNH_JAVA_HOME || process.env.JAVA_HOME;

it.skipIf(!jdk)('runs the real proxies, bootstrap, tick queue and cleanup with isolated Forge doubles', () => {
  const base = resolve(mod, 'build/tmp');
  mkdirSync(base, { recursive: true });
  const dir = mkdtempSync(resolve(base,'integrated-'));
  const run = (tool, args) => execFileSync(resolve(jdk,'bin',tool),args,{cwd:dir,timeout:45000,stdio:'inherit'});
  try {
    const files = ['CommonProxy','ClientProxy','WebTerminalRuntime','ServerTasks'].map(n=>resolve(src,n+'.java'));
    for (const [name, code] of Object.entries(doubles())) {
      const split = name.lastIndexOf('.');
      const file = name.slice(split+1)+'.java';
      writeFileSync(resolve(dir,file),`package ${name.slice(0,split)}; ${code}`);
      files.push(file);
    }
    run('javac',['-proc:none','--release','8','-encoding','UTF-8','-d','.',...files,resolve('tests/java/IntegratedRegression.java')]);
    run('java',['-ea','-cp','.', 'dev.liooil.gtnhwebterminal.IntegratedRegression']);
  } finally {
    if (dir.startsWith(resolve(base,'integrated-')) && existsSync(dir)) rmSync(dir,{recursive:true,force:true});
  }
},60000);

function doubles() {
  const mc = 'net.minecraft.', fml = 'cpw.mods.fml.common.', forge = 'net.minecraftforge.';
  return {
    [mc+'server.MinecraftServer']: `public class MinecraftServer {
      public net.minecraft.world.WorldServer[] worldServers = {new net.minecraft.world.WorldServer()};
      public boolean isServerRunning(){return true;} public boolean isDedicatedServer(){return true;}
      public boolean isServerInOnlineMode(){return true;} public String getServerOwner(){return "host";}
    }`,
    [mc+'world.WorldServer']: `public class WorldServer { public boolean isRemote; public WorldServer provider=this; public int dimensionId; }`,
    [mc+'server.integrated.IntegratedServer']: `public class IntegratedServer extends net.minecraft.server.MinecraftServer {
      public boolean lan; public boolean getPublic(){return lan;} public boolean isDedicatedServer(){return false;}
    }`,
    [mc+'client.Minecraft']: `import net.minecraft.server.integrated.IntegratedServer;
      public class Minecraft { static final Minecraft instance=new Minecraft(); public static Minecraft getMinecraft(){return instance;}
        public java.io.File mcDataDir=new java.io.File("."); public Object theWorld=this; public Minecraft currentScreen;
        public boolean paused; public IntegratedServer local; public IntegratedServer getIntegratedServer(){return local;}
        public boolean isSingleplayer(){return local!=null;} public boolean doesGuiPauseGame(){return true;}
        public boolean isGamePaused(){return paused;} public Object getNetHandler(){return this;}}`,
    [fml+'FMLCommonHandler']: `public class FMLCommonHandler { static FMLCommonHandler bus=new FMLCommonHandler();
      public static FMLCommonHandler instance(){return bus;} public FMLCommonHandler bus(){return this;}
      public int count; public void register(Object o){count++;} public void unregister(Object o){count--;} }`,
    [forge+'common.MinecraftForge']: `public class MinecraftForge { public static final cpw.mods.fml.common.FMLCommonHandler EVENT_BUS=new cpw.mods.fml.common.FMLCommonHandler(); }`,
    [forge+'event.world.WorldEvent']: 'public class WorldEvent { public static class Save { public Object world; }}',
    [fml+'eventhandler.SubscribeEvent']: 'public @interface SubscribeEvent {}',
    [fml+'gameevent.TickEvent']: `public class TickEvent { public enum Phase { START, END } public Phase phase;
      public static class ServerTickEvent extends TickEvent {} public static class ClientTickEvent extends TickEvent {}
      public static class RenderTickEvent extends TickEvent {} }`,
    [fml+'gameevent.PlayerEvent']: `public class PlayerEvent { public static class PlayerLoggedInEvent extends PlayerLoggedOutEvent {} public static class PlayerLoggedOutEvent {
      public PlayerEvent player = new PlayerEvent(); } public String getCommandSenderName(){return "host";} }`,
    [fml+'event.FMLPreInitializationEvent']: 'public class FMLPreInitializationEvent { public java.io.File getSuggestedConfigurationFile(){return null;} }',
    [fml+'event.FMLInitializationEvent']: 'public class FMLInitializationEvent {}',
    [fml+'event.FMLPostInitializationEvent']: 'public class FMLPostInitializationEvent {}',
    [fml+'event.FMLServerStoppingEvent']: 'public class FMLServerStoppingEvent {}',
    [fml+'event.FMLServerStartingEvent']: `import net.minecraft.server.MinecraftServer; public class FMLServerStartingEvent {
      public MinecraftServer server; public MinecraftServer getServer(){return server;}
      public Object command; public void registerServerCommand(Object c){command=c;} }`,
  };
}

function page() {
  const source = readFileSync(resolve(mod,'src/main/resources/assets/gtnhwebterminal/web/terminal.js'),'utf8');
  const fetch = vi.fn(async () => ({ok:true,json:async()=>({ok:true})}));
  const reset = vi.fn(), reload = vi.fn(), state = {player:{uuid:'host'}};
  const elements = new Map();
  const scope = {state, fetch, crypto:webcrypto, AbortSignal, setInterval:vi.fn(),
    workshop:{reset}, clearSelection:vi.fn(), platformPanel:{reset:vi.fn()},
    window:{}, location:{reload}, $:key=>{if(!elements.has(key))elements.set(key,{});return elements.get(key);}};
  const methods = runInNewContext(source.slice(source.indexOf('const game = '),source.indexOf('// One read generation'))
    + '\n;({observeGame, request})', scope);
  return {...methods, fetch, reset, reload, state, elements};
}

it('does not freeze on failed chat reads, but fences an ambiguous command without replay',async()=>{
  const p=page();
  p.observeGame({worldRunId:'A',pauseSequence:3,gameState:'READY'});
  for (const type of ['poll','complete','send']) {
    p.fetch.mockRejectedValueOnce(new Error('offline'));
    await expect(p.request('chat',{type})).rejects.toThrow('offline');
    expect(Boolean(p.state.suspended)).toBe(type==='send');
  }
  expect(p.fetch.mock.calls[2][1].headers['X-GTWeb-Run']).toBe('A:3');
  expect(p.fetch.mock.calls[2][1].headers['X-GTWeb-Action']).toMatch(/:3$/);
  await expect(p.request('chat',{type:'send'})).rejects.toThrow();
  expect(p.fetch).toHaveBeenCalledTimes(3);
});

it('freezes submissions, disposes held inputs and reloads through /me without replay',async()=>{
  const p = page(), status = {worldRunId:'A',pauseSequence:0,gameState:'READY'};
  p.observeGame(status);
  await p.request('actions',{type:'mine.list'});
  const headers = p.fetch.mock.calls[0][1].headers;
  expect(headers['X-GTWeb-Run']).toBe('A:0');
  expect(headers['X-GTWeb-Action']).toMatch(/^[a-f0-9]{32}:1$/);
  p.observeGame({...status,pauseSequence:1,gameState:'PAUSED'});
  expect(p.elements.get('#gameStatus').textContent).toContain('暂停');
  expect(p.reset).toHaveBeenCalledOnce();
  await expect(p.request('actions',{type:'mine.heartbeat'})).rejects.toThrow();
  p.observeGame({...status,pauseSequence:1,gameState:'RESYNC'});
  expect(p.reload).not.toHaveBeenCalled();
  p.observeGame({...status,pauseSequence:1});
  expect(p.reload).toHaveBeenCalledOnce();
  await expect(p.request('actions',{type:'plot.claim'})).rejects.toThrow();
  expect(p.fetch).toHaveBeenCalledOnce();
});

it('detects a pause shorter than polling and refuses another world at the same address',async()=>{
  const status = {worldRunId:'A',pauseSequence:0,gameState:'READY'};
  const short = page(); short.observeGame(status); short.observeGame({...status,pauseSequence:1});
  expect(short.reload).toHaveBeenCalledOnce();
  const stale = page(); stale.observeGame(status); stale.observeGame({...status,worldRunId:'B'});
  await expect(stale.request('actions',{type:'quest.claim'})).rejects.toThrow();
  expect(stale.fetch).not.toHaveBeenCalled();
  expect(stale.reload).not.toHaveBeenCalled();
  const dedicated = page(); dedicated.observeGame({}); await dedicated.request('actions',{type:'mine.list'});
  expect(dedicated.fetch.mock.calls[0][1].headers['X-GTWeb-Run']).toBeUndefined();
});
it('keeps an uncertain write locked even when a healthy probe arrives',async()=>{
  const p = page(), status = {worldRunId:'A',pauseSequence:0,gameState:'READY'};
  p.observeGame(status);
  p.fetch.mockResolvedValueOnce({ok:false,status:504,json:async()=>({code:'UNCONFIRMED'})});
  await expect(p.request('actions',{type:'quest.claim'})).rejects.toThrow();
  expect(p.elements.get('#gameStatus').textContent).toContain('未确认');
  p.observeGame({...status,pauseSequence:1});
  expect(p.reload).not.toHaveBeenCalled();
  await expect(p.request('actions',{type:'quest.claim'})).rejects.toThrow();
  expect(p.fetch).toHaveBeenCalledOnce();
});
