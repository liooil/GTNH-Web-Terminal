// Run after the mod's offline compileJava. No Forge launcher or server, only an isolated Java unit test.
import { execFileSync } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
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
  'rejects deleted GT rows and stale plans while executing registered Forge alternatives', ({ onTestFinished }) => {
    const out = mkdtempSync(build + '/paper-unit-');
    onTestFinished(() => rmSync(out, { recursive: true, force: true }));
    const cp = [out, cls + '/main', cls + '/patchedMc',
      jar('com.github.GTNewHorizons', 'GT5-Unofficial', '5.09.54.279', '-dev'),
      jar('com.google.code.gson', 'gson', '2.2.4'), jar('com.google.guava', 'guava', '17.0'),
      jar('org.apache.logging.log4j', 'log4j-api', '2.0-beta9-fixed'),
      jar('org.apache.logging.log4j', 'log4j-core', '2.0-beta9-fixed')].join(delimiter);

    // Isolate static mod registries, electric item hooks and NBT updates. Use Forge's own itemMatches
    // without loading OreDictionary's global vanilla registrations, which would bootstrap FML.
    const doubles = [];
    function stub(namespace, name, body) {
      const path = resolve(out, name + '.java');
      writeFileSync(path, 'package ' + namespace + '; import net.minecraft.item.ItemStack; public class ' + name + ' {' + body + '}');
      doubles.push(path);
    }
    stub('net.minecraft.item', 'Item', `
      public static final net.minecraft.util.RegistryNamespaced itemRegistry = new net.minecraft.util.RegistryNamespaced();
      public final cpw.mods.fml.common.registry.RegistryDelegate<Item> delegate =
          new cpw.mods.fml.common.registry.RegistryDelegate.Delegate<>(this, Item.class);
      public static int idReads;
      public static int getIdFromItem(Item item) { idReads++; return itemRegistry.getIDForObject(item); }
      public int getDamage(ItemStack stack) { return stack.itemDamage; }
      public void setDamage(ItemStack stack, int meta) { stack.itemDamage = meta; }
      public int getItemStackLimit(ItemStack stack) { return 64; }
      public int getMaxDamage(ItemStack stack) { return 0; }
      public boolean getHasSubtypes() { return false; }
      public boolean hasContainerItem(ItemStack stack) { return this == net.minecraft.init.Items.water_bucket; }
      public ItemStack getContainerItem(ItemStack stack) { return new ItemStack(net.minecraft.init.Items.bucket); }
    `);
    stub('net.minecraft.server', 'MinecraftServer', `
      public final net.minecraft.world.WorldServer[] worldServers = { null };
    `);
    stub('net.minecraft.item.crafting', 'CraftingManager', `
      private static final CraftingManager INSTANCE = new CraftingManager();
      public static CraftingManager getInstance() { return INSTANCE; }
      public java.util.List<IRecipe> recipes;
      public java.util.List<IRecipe> getRecipeList() { return recipes; }
      public ItemStack findMatchingRecipe(net.minecraft.inventory.InventoryCrafting grid, net.minecraft.world.World world) {
        for (IRecipe row : recipes) if (row.matches(grid, world)) return row.getCraftingResult(grid);
        return null;
      }
    `);
    const matcher = readFileSync(forge, 'utf8').match(/public static boolean itemMatches\([^]*?\n    \}/)[0];
    stub('net.minecraftforge.oredict', 'OreDictionary', `
      public static final int WILDCARD_VALUE = Short.MAX_VALUE;
      public static String getOreName(int id) { throw new AssertionError(); }
      public static java.util.ArrayList<ItemStack> getOres(String name, boolean flag) { throw new AssertionError(); }
    ` + matcher);
    stub('gregtech.api.util', 'GTUtility', 'public static ItemStack updateItemStack(ItemStack s) { return s; }');
    stub('gregtech.api.util', 'GTModHandler', 'public static boolean isElectricItem(ItemStack s) { return false; }');
    stub('gregtech.api.recipe', 'RecipeMaps', `
      public static final RecipeMaps maceratorRecipes = new RecipeMaps();
      public java.util.List<gregtech.api.util.GTRecipe> getAllRecipes() { return java.util.Collections.emptyList(); }
      public gregtech.api.recipe.RecipeCategory getDefaultRecipeCategory() { throw new AssertionError(); }
    `);
    stub('net.minecraft.item.crafting', 'FurnaceRecipes', `
      public static FurnaceRecipes smelting() { return new FurnaceRecipes(); }
      public java.util.Map<ItemStack,ItemStack> getSmeltingList() { return java.util.Collections.emptyMap(); }
    `);
    stub('dev.liooil.gtnhwebterminal', 'GtnhWebTerminal', `
      public static final GtnhWebTerminal LOG = new GtnhWebTerminal();
      public void info(String msg, Object... args) { System.out.println(msg + java.util.Arrays.toString(args)); }
      public void warn(String msg, Throwable t) { throw new AssertionError(msg, t); }
    `);
    stub('gregtech.api.util', 'GTOreDictUnificator', `
      public static ItemStack get_nocopy(boolean flag, ItemStack s) { return s; }
      public static boolean isInputStackEqual(ItemStack a, ItemStack b) { throw new AssertionError(); }
    `);
    const run = (cmd, args) => execFileSync(resolve(jdk, 'bin', cmd), args,
      { cwd: out, encoding: 'utf8', windowsHide: true, timeout: 25000 });
    run('javac', ['-encoding', 'UTF-8', '-proc:none', '-cp', cp, '-d', out, ...doubles,
      sources + '/RecipeBook.java', sources + '/CraftCenter.java',
      sources + '/SlotStamp.java', resolve('tests/java/PaperRegression.java'), resolve('tests/java/CraftColdStart.java')]);
    const cold = run('java', ['-ea', '-cp', cp, 'dev.liooil.gtnhwebterminal.CraftColdStart',
      process.env.GTWEB_CRAFT_BENCH_ROWS || '150']);
    if (process.env.GTWEB_CRAFT_BENCH_ROWS) console.log(cold);
    expect(cold).toContain('PASS craft catalog');
    const source = readFileSync(plate, 'utf8').split('if (aMaterial == Materials.Paper)')[1];
    const amount = source.match(/GTUtility\.copyAmount\((\d+), aStack\)/)[1];
    for (const count of [amount, '5']) { // Also prove a changed native output is never clamped to two.
      const result = run('java', ['-ea', '-cp', cp, 'dev.liooil.gtnhwebterminal.PaperRegression', count]);
      expect(result).toContain('GT5U paper passed, native count=' + count);
      expect(result).toContain('PASS removed, stale, replay, pulp return and registry-only string');
    }
  }, 60000);
