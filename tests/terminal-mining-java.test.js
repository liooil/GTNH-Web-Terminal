// Run after the mod's offline compileJava. No Forge launcher or server, only an isolated Java unit test.
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { delimiter, resolve } from 'node:path';
import { expect, it } from 'vitest';

const mod = resolve('gtnh-web-terminal');
const build = resolve(mod, 'build');
const runtime = resolve('../play/gtnh-runtime');
const cache = resolve(process.env.GRADLE_USER_HOME || resolve(homedir(), '.gradle'), 'caches/modules-2/files-2.1');
const jdk = process.env.GTNH_JAVA_HOME || (existsSync(runtime + '/jdk/jdk-25.0.5.1+2') ?
  runtime + '/jdk/jdk-25.0.5.1+2' : process.env.JAVA_HOME);
const pkg = 'dev/liooil/gtnhwebterminal';
const cls = build + '/classes/java';
const sources = mod + '/src/main/java/' + pkg;
const forge = build + '/rfg/minecraft-src/java/net/minecraftforge/oredict/OreDictionary.java';
const plate = resolve(process.env.GTNH_GT5U_ASSETS || runtime + '/downloads/gt5u-src/assets',
  '../gregtech/loaders/oreprocessing/ProcessingPlate.java');

function jar(group, name, version, suffix = '') {
  const dir = resolve(cache, group, name, version);
  const path = readdirSync(dir).map(hash => resolve(dir, hash, name + '-' + version + suffix + '.jar')).find(existsSync);
  if (!path) throw new Error('Missing offline Gradle dependency ' + dir);
  return path;
}

it.skipIf(!jdk || !existsSync(plate) || !existsSync(forge) || !existsSync(cls + '/main/' + pkg + '/RecipeBook.class'))(
  'compiles the mining API against GT5U and exercises the persistent simulation offline', () => {
    const out = build + '/mining-unit';
    mkdirSync(out, { recursive: true });
    const cp = [out, cls + '/main', cls + '/patchedMc',
      jar('com.github.GTNewHorizons', 'GT5-Unofficial', '5.09.54.279', '-dev'),
      jar('com.github.GTNewHorizons', 'GTNHLib', '0.11.58', '-dev'),
      jar('com.google.code.gson', 'gson', '2.2.4'), jar('com.google.guava', 'guava', '17.0'),
      jar('org.apache.logging.log4j', 'log4j-api', '2.0-beta9-fixed'),
      jar('org.apache.logging.log4j', 'log4j-core', '2.0-beta9-fixed')].join(delimiter);

    const run = (cmd, args) => execFileSync(resolve(jdk, 'bin', cmd), args,
      { cwd: out, encoding: 'utf8', windowsHide: true, timeout: 40000 });
    const files = ['HandMining','MiningOre','MiningStore','MiningSurface','MiningGenerator','MiningRegion'];
    run('javac', ['-encoding','UTF-8','-proc:none','-cp',cp,'-d',out,
      ...files.map(name => sources + '/' + name + '.java'), resolve('tests/java/MiningRegression.java')]);
    const report = run('java', ['-ea','-cp',cp,'dev.liooil.gtnhwebterminal.MiningRegression']);
    expect(report).toContain('[753, 194, 489] [271150, 1896, 30392] mining passed');
    const simulation = resolve(out, 'doubles');
    mkdirSync(simulation, {recursive:true});
    run('javac',['-encoding','UTF-8','-proc:none','-cp',cp,'-d',simulation,
      ...doubles(simulation), sources+'/HandMining.java', resolve('tests/java/MiningActions.java')]);
    expect(run('java',['-ea','-cp', simulation+delimiter+cp,'dev.liooil.gtnhwebterminal.MiningActions']))
      .toContain('actions passed');
  }, 90000);

// Compile HandMining a second time with a detached test bag and tiny Minecraft doubles.
// Never put these classes on the production compile classpath.
function doubles(out) {
  const files = [];
  function stub(pkg, name, body) {
    const file = resolve(out, name + '.java');
    files.push(file);
    writeFileSync(file, 'package '+pkg+';\nimport java.util.*; import net.minecraft.item.*;\n'+body);
  }
  stub('net.minecraft.server','MinecraftServer',`
    public class MinecraftServer {
      public final World[] worldServers={new World()};
      public static class World {
        public final Random rand=new Random();
        public java.io.File dir;
        public World getSaveHandler(){ return this; }
        public java.io.File getWorldDirectory(){ return dir; }
      }
    }`);
  stub('net.minecraft.item','Item',`
    public class Item {
      public static final Item itemRegistry=new Item("registry");
      public String id;
      public int grade;
      public Item(String id){this.id=id;}
      public String getNameForObject(Item item){return item.id;}
      public Set<String> getToolClasses(ItemStack tool){return Collections.singleton("pickaxe");}
      public int getHarvestLevel(ItemStack tool,String kind){return grade;}
    }`);
  stub('net.minecraft.item','ItemStack',`
    import net.minecraft.block.Block;
    import net.minecraft.nbt.NBTTagCompound;
    public class ItemStack {
      public int stackSize, damage;
      public Item item;
      public ItemStack(Block b){this(b,1,0);}
      public ItemStack(Block b,int n,int d){this(b.item,n,d);}
      public ItemStack(Item i,int n,int d){item=i;stackSize=n;damage=d;}
      public ItemStack copy(){return new ItemStack(item,stackSize,damage);}
      public ItemStack splitStack(int n){stackSize-=n;return new ItemStack(item,n,damage);}
      public int getItemDamage(){return damage;}
      public int getMaxDamage(){return 3;}
      public String getDisplayName(){return item.id;}
      public boolean hasTagCompound(){return false;}
      public NBTTagCompound getTagCompound(){return null;}
      public boolean isItemStackDamageable(){return true;}
      public boolean attemptDamageItem(int v, Random random){return (damage+=v)>3;}
      public Item getItem(){return item;}
      public static boolean areItemStacksEqual(ItemStack a,ItemStack b){
        return b!=null && a.item==b.item && a.damage==b.damage;
      }
    }`);
  stub('net.minecraft.block','Block',`
    public class Block {
      public Item item=new Item("block");
      public int getHarvestLevel(int meta){return 0;}
      public Item getItemDropped(int meta, Random r,int fortune){return item;}
      public int quantityDropped(Random r){return this==net.minecraft.init.Blocks.clay?4:1;}
      public int damageDropped(int meta){return meta;}
    }`);
  stub('net.minecraft.init','Blocks',`
    import net.minecraft.block.Block;
    public class Blocks {
      public static final Block log=new Block(),log2=new Block(),gravel=new Block(),sand=new Block(),
        reeds=new Block(),water=new Block(),clay=new Block(),dirt=new Block(),cobblestone=new Block();
    }`);
  stub('dev.liooil.gtnhwebterminal','OfflineBag',`
    import dev.liooil.gtnhwebterminal.ServerActions.ActionProblem;
    class GtnhI18n {static String item(ItemStack stack){return stack.getDisplayName();}}
    class SpiderHunt {
      static boolean busy;
      static boolean blocksMining(UUID id){return busy;}
    }
    class SlotStamp {static String of(ItemStack stack){return "stamp";}}
    class BackpackTxn {
      static ItemStack tool;
      static int paid;
      static boolean full;
      int added;
      ItemStack[] slots={tool==null?null:tool.copy()};
      static BackpackTxn open(Object server,UUID id,String name){return new BackpackTxn();}
      void add(ItemStack stack) throws ActionProblem{
        if(full) throw new ActionProblem(409,"full");
        added+=stack.stackSize;
      }
      void commit(){tool=slots[0];paid+=added;}
    }
    class MiningOre {
      static List<ItemStack> harvest(String ore,ItemStack tool,long seed) throws ActionProblem{
        if(tool.item.grade<1) throw new ActionProblem(409,"grade");
        return Collections.singletonList(new ItemStack(new Item(ore),1,0));
      }
    }`);
  return files;
}
