'use strict';
// Audit the installed classes without a launcher. These are recipe declarations, not proof of final load order.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const root=path.resolve(__dirname,'..'), runtime=path.resolve(root,'../../play/gtnh-runtime');
const server=process.env.GTWEB_PACK||path.join(runtime,'terminal-import-8767');
const home=process.env.GTNH_JAVA_HOME||path.join(runtime,'jdk/jdk-25.0.5.1+2');
const read=p=>fs.readFileSync(p,'utf8');
function code(file,cls){
  const output=execFileSync(path.join(home,'bin/javap'),['-classpath',path.join(server,'mods',file+'.jar'),'-c','-p',cls],
    {encoding:'utf8',windowsHide:true,maxBuffer:12*1024*1024});
  return output.split('\n').map(s=>s.split('// ').pop().replace(/:.*/,'').trim()).join(' ');
}
const hc=code('harvestcraft-1.3.15-GTNH','com.pam.harvestcraft.PamFoodRecipes');
const core=code('GTNewHorizonsCoreMod-2.9.108','com.dreammaster.scripts.ScriptHarvestcraft');
const na=code('Natura-2.8.26','mods.natura.common.NContent');
assert.match(hc,/freshwaterItem.{0,200}boiledwaterItem.{0,260}GameRegistry.addSmelting/);
assert.match(hc,/grapeItem.{0,200}raisinsItem.{0,260}GameRegistry.addSmelting/);
assert.match(hc,/\.teaItem.{0,200}listAllboiledwater.{0,160}cropTea.{0,160}ShapelessOreRecipe/);
assert.match(hc,/blueberrysmoothieItem.{0,180}toolJuicer.{0,180}cropBlueberry.{0,180}snowBall.{0,180}ShapelessOreRecipe/);
assert.match(hc,/PamTemperateSaplings.{0,200}PamTemperateFruits.{0,200}field_150345_g/);
assert.match(na,/cropRaspberry.{0,140}cropBlueberry.{0,140}cropBlackberry.{0,140}cropMaloberry/);
assert.match(na,/berryMedley.{0,250}bowlWood.{0,170}bowlWood/);
assert.match(core,/toolJuicer.{0,220}SOFTMALLET/);
assert.match(core,/freshwaterItem.{0,390}clayBucketWater.{0,220}addShapelessRecipe/);
const gt=path.join(runtime,'downloads/gt5u-src/gregtech');
assert.match(read(path.join(gt,'loaders/postload/CraftingRecipeLoader.java')),/Food_Potato_On_Stick_Roasted[^;]+stick.get\(Materials.Wood\)[^;]+Food_Baked_Potato/);
assert.match(read(path.join(gt,'common/items/MetaGeneratedTool01.java')),/KNIFE.ID, 1, Materials.Flint[^;]+Items.flint/);
assert.match(read(path.join(gt,'loaders/postload/recipes/SmelterRecipes.java')),/addSmeltingRecipe\(ItemList.Food_Potato_On_Stick.get\(1L\), ItemList.Food_Potato_On_Stick_Roasted/);
const java=path.join(root,'src/main/java/dev/liooil/gtnhwebterminal');
const cfg=read(path.join(server,'config/SpiceOfLife.cfg')).match(/S:food.modifier.formula=(.*)/)[1];
assert(read(path.join(java,'Nutrition.java')).includes(cfg.replace(/\s/g,'')));
for(const file of ['Garden','Kitchen','Meals','Nutrition']){
  assert.doesNotMatch(read(path.join(java,file+'.java')),/setComplete\(|QuestEngine\.|\.isOnline\(|new EntityPlayer|MinecraftForge.EVENT_BUS/);
}
console.log('PASS pack declaration audit: Natura berries, HC tea, raisins, ice, water, apple, GT skewer, knife, soft mallet, SoL formula; no Forge launch');