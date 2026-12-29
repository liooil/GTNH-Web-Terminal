'use strict';
// Declaration audit, not a final Forge registry dump. Read only installed artifacts.
const fs = require('node:fs'), path = require('node:path'), assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');
const root=path.resolve(__dirname,'..'),runtime=path.resolve(root,'../../play/gtnh-runtime');
const pack=process.env.GTWEB_PACK||path.join(runtime,'terminal-import-8767');
const jdk=process.env.GTNH_JAVA_HOME||path.join(runtime,'jdk/jdk-25.0.5.1+2');
const text=(...parts)=>fs.readFileSync(path.join(...parts),'utf8');
const ig=file=>text(pack,'config/IguanaTinkerTweaks',file+'.cfg');
const gt=file=>text(runtime,'downloads/gt5u-src/gregtech',file+'.java');
const mc=file=>text(root,'build/rfg/minecraft-src/java/net',file+'.java');
function code(file,cls){
  return execFileSync(path.join(jdk,'bin/javap'),['-classpath',path.join(pack,'mods',file+'.jar'),'-p','-c',cls],
    {encoding:'utf8',windowsHide:true,maxBuffer:16*1024*1024}).replace(/\s+/g,' ');
}
function has(value,pattern){
  assert(pattern.test(value),'Missing or changed declaration '+pattern);
}
for(const expected of ['B:addFlintRecipe=true','B:removeFlintDrop=true','I:gravelPerFlint=3'])
  assert(ig('main').split(/\r?\n/).some(line=>line.trim()===expected),expected);
has(ig('Modules'),/B:Tweaks=true/);
has(ig('Modules'),/B:Items=true/);
const tweaks=cls=>code('IguanaTweaksTConstruct-2.7.15','iguanaman.iguanatweakstconstruct.'+cls);
has(tweaks('tweaks.IguanaTweaks'),/Config.addFlintRecipe.{0,1400}Config.recipeGravelPerFlint.{0,400}Blocks.field_150351_n.{0,400}Items.field_151145_ak.{0,260}GameRegistry.addShapelessRecipe/);
has(tweaks('claybuckets.IguanaItems'),/String c c.{0,140}String c.{0,480}Items.field_151119_aD.{0,280}ShapedOreRecipe/);
const cfg=text(pack,'config/GregTech/GregTech.cfg');
has(cfg,/B:changedWoodenVanillaTools=true/);
has(cfg,/B:nerfedWoodPlank=true/);
has(gt('loaders/oreprocessing/ProcessingLog'),/addShapelessCraftingRecipe\(\s+GTUtility.copyAmount\(tStack.stackSize \/ \(GTMod.proxy.mNerfedWoodPlank \? 2 : 1\)/);
has(ig('ToolDefaults'),/wooden_pickaxe\s*\{\s*I:pickaxe=0/);
has(ig('BlockDefaults'),/I:"minecraft:cobblestone:0"=0/);
for(const tool of ['axe','hoe','sword','pickaxe','shovel'])
  assert(gt('loaders/postload/GTPostLoad').includes('Items.wooden_'+tool+'.setMaxDamage(64)'));
const manager=mc('minecraft/item/crafting/CraftingManager');
for(const key of ['Items.stick, 4','Blocks.oak_stairs, 4','Blocks.stone_stairs, 4'])assert(manager.includes(key));
const forge=mc('minecraftforge/oredict/OreDictionary');
has(forge,/registerOre\("stairWood",\s*Blocks.oak_stairs/);
has(forge,/registerOre\("stickWood",\s*Items.stick/);
const materials=gt('loaders/materials/MaterialsInit');
has(materials,/Materials loadWood\(\)[^;]+\.setTool\(16, 0,/);
has(materials,/Materials loadFlint\(\)[^;]+\.setTool\(128, 1,[^;]+Enchantment.fireAspect, 1/);
has(gt('common/tools/ToolSoftMallet'),/getMaxDurabilityMultiplier\(\)\s*\{\s*return 8\.0F/);
has(gt('common/tools/GTTool'),/getMaxDurabilityMultiplier\(\)\s*\{\s*return 1\.0F/);
has(gt('api/items/MetaGeneratedTool'),/"MaxDamage",\s*100L \* \(long\) \(aPrimaryMaterial.mDurability \* tToolStats.getMaxDurabilityMultiplier/);
has(gt('common/tools/ToolKnife'),/getToolDamagePerContainerCraft\(\)\s*\{\s*return 100;/);
has(gt('common/tools/GTTool'),/getToolDamagePerContainerCraft\(\)\s*\{\s*return 800;/);
has(code('GTNewHorizonsCoreMod-2.9.108','com.dreammaster.recipes.RecipeRemover'),/String freshwaterItem.{0,300}removeRecipeByOutputDelayed/);
console.log('PASS declaration guards: flint x3 gravel, 64 tool wear, wood, stone, clay, GT stats, delayed water removal');
