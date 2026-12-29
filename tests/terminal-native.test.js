// Static contract checks only. Never bootstrap Forge, create a world or run a server.
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { expect, it } from 'vitest';

const read = path => readFileSync(path, 'utf8');
const main = 'gtnh-web-terminal/src/main';
const java = name => read(main + '/java/dev/liooil/gtnhwebterminal/' + name + '.java');
const downloads = '../play/gtnh-runtime/downloads';
const mc = resolve(process.env.GTNH_VANILLA_ASSETS || downloads + '/mcp-src/assets', '../net/minecraft');
const gt = resolve(process.env.GTNH_GT5U_ASSETS || downloads + '/gt5u-src/assets', '../gregtech');
const mining = java('HandMining');
const catalog = java('CraftCenter');
const deposit = mining.slice(mining.indexOf('enum Resource'), mining.indexOf('final Block block;'));

it('keeps browser keys, server deposit blocks and crafting leaves consistent', () => {
  const browser = read(main + '/resources/assets/gtnhwebterminal/web/mining.js');
  const keys = [...browser.matchAll(/^\s*\['(\w+)', '/gm)].map(m => m[1]);
  const pairs = [...deposit.matchAll(/([A-Z]+)\(Blocks\.(\w+),/g)];
  expect(pairs.map(m => m[1].toLowerCase())).toEqual(keys);
  expect(pairs.map(m => m[2])).toEqual(keys);
  expect(keys).toEqual(['log','gravel','reeds','sand','dirt','clay','water','cobblestone']);
  expect(mining).not.toMatch(/Items\.(paper|string)|"clay_ball"|"stone"/);
  const leaves = catalog.match(/GATHERABLE = Arrays\.asList\(([^;]+)\)/)[1];
  expect([...leaves.matchAll(/minecraft:(\w+)/g)].map(m => m[1]).sort()).toEqual(
    keys.filter(key => key !== 'water').map(key => key === 'clay' ? 'clay_ball' : key).sort());
});

it('leaves string and paper to registered grid recipes, without output-specific gates or browser recipes', () => {
  // Spider loot is one source of string. A genuine registered recipe is equally valid.
  const book = java('RecipeBook');
  const grid = catalog.slice(catalog.indexOf('static boolean gridRecipe'), catalog.indexOf('void add(Pattern'));
  expect(grid).toContain('!gridRecipe(recipe)');
  expect(grid).not.toMatch(/Items\.(string|paper)|SUGGESTED|minecraft:(string|paper)/);
  expect(book).toContain('CraftingManager.getInstance().getRecipeList()');
  for (const source of [book, catalog, java('CommonProxy')]) {
    expect(source).not.toMatch(/webOnly|captureStarterPaper|starterPaper|isCanePaper|GameRegistry\.addRecipe|getRecipeList\(\)\.add/);
  }
});

it('uses the shared inventory for turn-based adventure without controlling a live entity', () => {
  const hunt = java('SpiderHunt'), enemies = java('AdventureEnemy');
  expect(hunt).toContain('PlayerInventoryAccess.open(server, uuid, name)');
  expect(hunt).toContain('AdventureEnemy.roll(route,');
  expect(hunt).not.toMatch(/dimensionId\(|getCurrentItem\(|\.currentItem\b/);
  expect(enemies).toContain('Battle.accepts(route,c.enemy.id)');
  expect(hunt).not.toMatch(/attackTargetEntityWithCurrentItem|EntityPlayerMP|EntitySpider|spawnEntityInWorld/);
  expect(hunt).toContain('HandMining.cancel(uuid)');
  expect(mining).toContain('SpiderHunt.blocksMining(uuid)');
  for (const enemy of ['EntityZombie','EntitySpider','EntitySkeleton','EntityEnderman','EntityPigZombie','EntityGhast'])
    expect(enemies).toContain(enemy.className || enemy);
  expect(enemies).toContain('BiomeGenBase.hell');
  expect(enemies).toContain('WeightedRandom.getRandomItem(random, weighted)');
});

it('checks the hunger timer and damage formulas against local 1.7.10 sources', () => {
  const vitals = java('HuntVitals'), gear = java('HuntGear'), hunt = java('SpiderHunt');
  expect(vitals).toContain('if (++timer >= 80)');
  expect(vitals).toContain('health = Math.min(maxHealth, health + 1)');
  expect(vitals).toContain('level >= 18 && health < maxHealth');
  expect(vitals).toContain('exhaustion = Math.min(40, exhaustion + 3)');
  expect(hunt).toContain('damage * (25 - Math.min(25, Math.max(0, armor))) / 25F');
  expect(gear).toContain('instanceof ItemFood');
  expect(gear).not.toMatch(/\.heal\(/);
});

it('uses the starter plan for the free claim and changes only the roof on an upgrade', () => {
  const plan = java('PlatformPlan'), claims = java('PlotClaims'), build = java('PlatformBuild');
  expect(plan).toContain('STARTER = new PlatformPlan(Blocks.grass, false, false)');
  expect(claims).toContain('PlatformPlan.floorKey(PlatformPlan.STARTER.floor)');
  expect(claims).toContain('result.add("cost", new JsonObject())');
  expect(build).toContain('place(world, site, PlatformPlan.STARTER, false, null, uuid)');
  for (const floor of ['grass','dirt','cobblestone','planks']) {
    expect(build).toContain('case "' + floor + '": floor = Blocks.' + floor);
  }
  expect(plan).toContain('upgrade ? ROOF : -1');
  expect(build).toContain('upgrade ? PlatformPlan.ROOF : -1');
  expect(java('SnapshotCollector')).toContain('PlatformSite.snapshot(world, root)');
});

it.skipIf(!existsSync(gt))('checks the cane recipe against installed GT5U sources, without registering a substitute', () => {
  const dictionary = read(gt + '/loaders/preload/LoaderGTOreDictionary.java');
  expect(dictionary).toContain('OrePrefixes.plate, Materials.Paper, new ItemStack(Items.paper');
  const plate = read(gt + '/loaders/oreprocessing/ProcessingPlate.java');
  const row = plate.slice(plate.indexOf('if (aMaterial == Materials.Paper)')).split(');')[0];
  expect(row).toContain('GTModHandler.addCraftingRecipe');
  expect(row).toContain('GTUtility.copyAmount(2, aStack)');
  expect(row).toContain('"XXX", \'X\', new ItemStack(Items.reeds');
  expect(read(gt + '/api/util/GTShapedRecipe.java')).toContain('extends ShapedOreRecipe');
  const mod = read(gt + '/GTMod.java');
  const flush = mod.indexOf('GTModHandler.stopBufferingCraftingRecipes()');
  expect(flush).toBeGreaterThan(0);
  expect(mod.indexOf('for (Runnable tRunnable : GregTechAPI.sAfterGTPostload)')).toBeGreaterThan(flush);
  // Early registration is not permission to retain the row through later recipe removals.
  expect(java('CommonProxy')).not.toContain('GregTechAPI.sAfterGTPostload.add(RecipeBook::captureStarterPaper)');
  const book = java('RecipeBook');
  expect(book).toContain('recipe instanceof ShapedOreRecipe');
  expect(book).not.toMatch(/new GTShapedRecipe|new ItemStack\(Items\.paper|GameRegistry\.addRecipe|getRecipeList\(\)\.add/);
  expect(catalog).toContain('recipe.matches(grid, world)');
  expect(catalog).toContain('recipe.getCraftingResult(grid)');
  expect(catalog).toContain('pattern.recipe.getClass().getName()');
  expect(catalog).toContain('CraftingManager.getInstance().getRecipeList()');
  expect(catalog).toContain('.findMatchingRecipe(');
  expect(catalog).not.toContain('new ItemStack(Items.paper');
});

it.skipIf(!existsSync(mc))('checks block drops and spider loot against local Minecraft 1.7.10', () => {
  const clay = read(mc + '/block/BlockClay.java');
  expect(clay).toContain('return Items.clay_ball;');
  expect(clay).toMatch(/quantityDropped\(Random \w+\)\s*\{\s*return 4;/);
  expect(read(mc + '/block/BlockReed.java')).toContain('return Items.reeds;');
  expect(mining).toContain('block.getItemDropped(0, random, 0)');
  expect(mining).toContain('block.quantityDropped(random)');
  expect(mining).toContain('FluidContainerRegistry.fillFluidContainer(water, unit)');
  expect(read(mc + '/entity/monster/EntitySpider.java')).toContain('return Items.string;');
  const loot = read(mc + '/entity/EntityLiving.java').split('void dropFewItems(')[1].slice(0,550);
  expect(loot).toContain('this.rand.nextInt(3)');
  expect(loot).toContain('this.dropItem(item, 1)');
});
