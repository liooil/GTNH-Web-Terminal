'use strict';
// Static provenance checks against installed jars and the matching patched MC / GT sources.
// Never start FML. A declaration in a loader is not evidence that its row survived loadComplete.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const root=path.resolve(__dirname,'..'),runtime=path.resolve(root,'../../play/gtnh-runtime');
const pack=process.env.GTWEB_PACK||path.join(runtime,'terminal-import-8767');
const home=process.env.GTNH_JAVA_HOME||path.join(runtime,'jdk/jdk-25.0.5.1+2');
const read=p=>fs.readFileSync(p,'utf8');
function code(file,cls){
  const bytes=execFileSync(path.join(home,'bin/javap'),['-classpath',path.join(pack,'mods',file+'.jar'),'-c','-p',cls],
    {encoding:'utf8',windowsHide:true,maxBuffer:16*1024*1024});
  return bytes.split('\n').map(s=>s.includes('// ')?s.split('// ').pop().replace(/:.*/,'').trim():s.trim()).join(' ');
}
const mc=n=>read(path.join(root,'build/rfg/minecraft-src/java/net/minecraft/item/crafting',n+'.java'));
for(const tool of ['pickaxe','axe','hoe','shovel'])assert(mc('RecipesTools').includes('Items.wooden_'+tool));
assert(mc('RecipesWeapons').includes('Items.wooden_sword'));
for(const id of ['Items.bowl','Blocks.oak_stairs','Blocks.stone_stairs','Blocks.wool'])assert(mc('CraftingManager').includes(id));
const gt=n=>read(path.join(runtime,'downloads/gt5u-src/gregtech',n+'.java'));
assert.match(gt('common/items/MetaGeneratedTool01'),/KNIFE.ID, 1, Materials.Flint[^;]+Items.flint/);
assert.match(gt('loaders/oreprocessing/ProcessingToolHead'),/SOFTMALLET.ID[^;]+Materials.Wood[^;]+plank/);
assert.match(gt('loaders/postload/CraftingRecipeLoader'),/Items.bowl[^;]+"k", "X"[^;]+plank/);
const core=cls=>code('GTNewHorizonsCoreMod-2.9.108','com.dreammaster.'+cls);
const normal=core('scripts.ScriptMinecraft'), battle=core('scripts.ScriptBattleGear');
function layout(code,out,arr){
  const groups=code.split('String '+out+' ').slice(1).map(row=>row.split('addShapedRecipe')[0].slice(0,1400));
  assert(groups.some(row=>JSON.stringify([...row.matchAll(/String ([\w.]+)/g)].map(m=>m[1]))===JSON.stringify(arr)),out);
}
layout(normal,'crafting_table',['flint','flint','logWood','logWood']);
layout(normal,'chest',['logWood','plankWood','logWood','plankWood','flint','plankWood','logWood','plankWood','logWood']);
layout(normal,'furnace',['cobblestone','cobblestone','cobblestone','flint','flint','flint','cobblestone','cobblestone','cobblestone']);
layout(battle,'shield.wood',['itemFlint','logWood','itemFlint','logWood','stoneCobble','logWood','itemFlint','logWood','itemFlint']);
layout(battle,'shield.hide',['itemFlint','itemLeather','itemFlint','itemLeather','shield.wood','itemLeather','itemFlint','itemLeather','itemFlint']);
layout(battle,'spear.wood',['string','stickWood','string','itemLeather','string','stickWood','string']);
const beds=code('etfuturum-2.6.68-GTNH','ganymedes01.etfuturum.recipes.ModRecipes');
assert.match(beds,/bedWood.{0,200}registerOre/);
assert.match(beds,/ModBlocks.BEDS.{0,300}###.{0,420}field_150325_L.{0,380}plankWood/);
assert.match(core('recipes.RecipeRemover'),/String reeds.{0,250}String reeds.{0,250}String reeds.{0,280}removeRecipeShapedDelayed/);
const bop=n=>code('BiomesOPlenty-1.7.10-2.1.0.2308-universal','biomesoplenty.common.blocks.'+n);
assert.match(bop('BlockMud'),/func_149650_a.{0,165}ifne.{0,145}mudball.{0,200}func_149650_a/);
assert.match(bop('BOPBlock'),/func_149692_a.{0,100}iload_1.{0,70}ireturn/);
assert.match(bop('BlockBamboo'),/extends net.minecraft.block.Block /);
const tc=n=>code('Thaumcraft-1.7.10-4.2.3.5','thaumcraft.common.blocks.'+n);
assert.match(tc('BlockMagicalLog'),/func_149692_a.{0,120}iand/);
assert.match(tc('BlockCustomPlant'),/func_149692_a.{0,120}ireturn/);
const src=path.join(root,'src/main/java/dev/liooil/gtnhwebterminal');
for(const name of ['CraftCenter','RecipeBook','CommonProxy','Kitchen','Expedition']){
  const text=read(path.join(src,name+'.java'));
  assert.doesNotMatch(text,/webOnly|captureStarterPaper|starterPaper|isCanePaper|setComplete\(|getRecipeList\(\)\.add|GameRegistry\.addRecipe|resetUpdateEntityTick/);
}
console.log('PASS installed declarations: wood x5, table, chest, furnace, stairs, beds, knife/mallet/bowl, weapons, cane removal, TC and BOP; no launch');
