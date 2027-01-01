#!/usr/bin/env node
'use strict';
/*
 * Manual, state-changing live check for the lead only. Never run as part of offline tests.
 * Requires explicit live URL, player name and GTWEB_LIVE_TEST matching that name.
 * Stages are cumulative; no local save or admin commands. Resume uses the live
 * backpack, furnace slots, blueprint positions and Tinkers controller/basin.
 * Use --resume only for your own previous run, with no other client playing it.
 */
const assert = require('node:assert/strict');
const sleep = require('node:timers/promises').setTimeout;
const stages = ['claim', 'mine', 'bench', 'tools', 'furnace', 'blueprints', 'smeltery', 'glass', 'roof'];
const [base, name, target = 'glass', flag] = process.argv.slice(2);
const resume = flag === '--resume';
let cookie, player, plot, stage = 'login', minRevision = 0;
const log = (...args) => console.log(`[${stage}]`, ...args);

async function request(path, body) {
  const headers = { Accept: 'application/json' };
  if (cookie) headers.Cookie = cookie;
  if (player && body) headers['X-GTWeb-Player'] = player.uuid;
  if (body) headers['Content-Type'] = 'application/json';
  const res = await fetch(base + '/api/v1/' + path, {
    method: body ? 'POST' : 'GET', headers, body: JSON.stringify(body),
    redirect: 'error', signal: AbortSignal.timeout(10000)
  });
  const data = await res.json();
  if (!res.ok || data.ok === false) {
    throw new Error(`${body?.type || path} HTTP ${res.status}: ${data.error || 'unknown error'}`);
  }
  if (path === 'auth/offline') {
    cookie = res.headers.get('set-cookie')?.split(';')[0];
    assert(cookie?.startsWith('gtw_session='), 'Missing session cookie');
  }
  return data;
}

async function act(type, fields = {}) {
  const { result, actor } = await request('actions', { type, ...fields });
  assert.equal(actor.uuid, player.uuid);
  minRevision = Math.max(minRevision, result.minRevision || 0);
  return result;
}

async function snapshot() {
  const until = Date.now() + 20000;
  while (Date.now() < until) {
    const s = await request('snapshot');
    if (s.ready && s.revision >= minRevision) {
      assert.equal(s.progression, true, 'Not a progression server');
      assert(!s.stats.truncated, 'Incomplete snapshot');
      return s;
    }
    await sleep(350);
  }
  throw new Error(`No current snapshot (minRevision=${minRevision})`);
}

async function bag() {
  const { inventory: b } = await request('player/inventory');
  assert(b.uuid === player.uuid && b.name === name && !('source' in b), 'Unexpected player');
  return b;
}
const id = s => s.item?.toLowerCase();
const mc = item => 'minecraft:' + item;
const stackKey = s => `${id(s)}@${s.meta}`;
const drop = resource => resource === 'water' ? water : mc(resource === 'clay' ? 'clay_ball' : resource);
const matches = (s, item) => s.count > 0 && (item.includes('@') ? stackKey(s) : id(s)) === item;
const find = (b, item) => b.slots.find(s => matches(s, item));
const count = (b, item) => b.slots.reduce((n, s) => n + (matches(s, item) ? s.count : 0), 0);

async function claim() {
  let s = await snapshot(), b = await bag();
  if (!resume) {
    assert(!s.claimed && !b.exists, 'Use a NEW test name');
    const { inventory } = await request('player/inventory/init', {});
    assert(inventory.created && inventory.uuid === player.uuid, 'Not a new player');
    b = await bag();
  }
  assert(b.exists && b.editable, 'Missing test backpack');
  if (!s.claimed) {
    assert(!s.nodes.length && !s.platforms.length && !b.slots.some(v => v.count), 'Not an empty start');
    assert(s.starterAvailable && s.plotOffers.length, 'No starter site offered');
    const {cx, cz} = s.plotOffers[0];
    const r = await act('plot.claim', {cx,cz});
    assert(r.claimed && r.floor === 'grass' && !r.roof && !Object.keys(r.cost).length, 'Expected free open plot');
    s = await snapshot();
    assert(!s.nodes.length && !(await bag()).slots.some(v => v.count), 'Claim gave starter items');
    assert(s.platforms[0]?.floor === r.floor && s.platforms[0]?.cx === r.cx && s.platforms[0]?.cz === r.cz && !s.platforms[0].roof);
  }
  assert(s.claimed && s.platforms.length === 1, 'Expected a single personal test plot');
  plot = s.platforms[0];
  assert(plot.dim === 0 && ['grass','dirt','cobblestone','planks'].includes(plot.floor) && plot.lighting === 'torch');
  log(name, plot.cx, plot.cz, 'roof:', plot.roof);
}

const brokenTools = new Set();
async function mine(resource, amount, tool) {
  assert(Number.isInteger(amount) && amount > 0 && amount <= 64, `Bad mining count: ${amount}`);
  const before = await bag(), item = drop(resource);
  const selected = tool && before.slots.find(s => matches(s, tool) && !brokenTools.has(s.stamp) && s.durability?.remaining !== 0);
  if (resource === 'water') assert(selected && amount === 1, 'Need a fired clay bucket');
  if (!selected && tool === pick) {
    // Cobblestone alone cannot be gathered bare-handed. Tinkers keeps broken picks in the bag.
    await craft(pick, count(before, pick) + 1);
    return mine(resource, amount, pick);
  }
  const args = { resource };
  if (selected) Object.assign(args, { toolSlot: selected.index, toolStamp: selected.stamp });
  log('hold', resource, amount, selected ? tool : 'by hand');
  let task;
  try {
    ({ id: task } = await act('mine.start', args));
  } catch (err) {
    if (selected && /HTTP 409: .*已损坏/.test(err.message)) {
      brokenTools.add(selected.stamp);
      return mine(resource, amount, tool === pick ? pick : undefined);
    }
    throw err;
  }
  assert(task, 'No mining task id');
  let completed = 0, collected = 0, lastDrop = Date.now(), next = lastDrop;
  try {
    while (collected < amount) {
      await sleep(Math.max(0, next + 250 - Date.now()));
      next = Date.now();
      const r = await act('mine.heartbeat', { id: task });
      assert(r.id === task && Number.isInteger(r.completed) && r.completed >= completed,
        `Missing continuous mining counter for ${resource}: ${JSON.stringify(r)}`);
      if (r.completed > completed) lastDrop = next;
      assert.equal(r.resource, resource);
      assert.equal(r.collected, r.completed * (resource === 'clay' ? 4 : 1));
      collected = r.collected;
      completed = r.completed;
      if (r.done && selected && completed > 0) break; // Tool broke after delivering the last drop.
      assert(collected >= amount || (r.active && next - lastDrop < 30000),
        `Stopped mining ${resource} at ${collected}/${amount}: ${r.reason || r.state}`);
    }
  } finally {
    const stopped = await act('mine.stop', { id: task });
    assert.equal(stopped.active, false);
  }
  const after = await bag();
  const received = count(after, item) - count(before, item);
  assert.equal(received, collected, `${resource}: received ${received}, reported ${collected}`);
  if (resource === 'water') assert.equal(count(after, bucket), count(before, bucket) - 1);
  if (selected) assert.notEqual(after.slots.find(s => s.index === selected.index)?.stamp, selected.stamp, `No wear on ${tool}`);
  log('received', resource, received);
  if (received < amount) {
    const broken = after.slots.find(s => s.index === selected.index);
    if (broken && matches(broken, tool)) brokenTools.add(broken.stamp);
    await mine(resource, amount - received, tool === pick ? pick : undefined);
  }
}

async function gather(resource, minimum, tool) {
  let need = minimum - count(await bag(), drop(resource));
  while (need > 0) {
    await mine(resource, Math.min(64, need), tool);
    need = minimum - count(await bag(), drop(resource));
  }
}

const pick = 'minecraft:wooden_pickaxe', axe = 'minecraft:wooden_axe', shovel = 'minecraft:wooden_shovel';
const leaves = ['log', 'gravel', 'reeds', 'sand', 'dirt', 'cobblestone', 'clay'];
async function craft(item, minimum = 1) {
  const need = minimum - count(await bag(), item);
  if (need <= 0) return;
  const page = await act('craft.search', { query: item, offset: 0 });
  const recipe = page.items.find(s => matches(s, item) &&
    (item.includes('@') || item.startsWith('tconstruct:') || !s.meta));
  assert(recipe, `No registered starter recipe: ${item}`);
  // This fixture targets inventory totals. Convert the deficit to whole recipe runs.
  let limit = 64;
  const args = { key: recipe.key, count: Math.min(limit, Math.ceil(need / recipe.count)) };
  log('planning', args.key, need, 'items');
  for (let attempt = 0; attempt < 8; attempt++) {
    const plan = await act('craft.plan', args);
    assert.equal(plan.runs, args.count);
    assert.equal(plan.output.count, plan.runs * plan.perRun);
    // The feasible row may yield a different amount from the catalog sample.
    const runs = Math.min(limit, Math.ceil(need / plan.perRun));
    if (runs !== args.count) {
      args.count = runs;
      continue;
    }
    if (item === dust) {
      assert(!plan.steps.some(step => step.inputs.some(s => s && matches(s, glass))),
        "Starter dust would consume finished roof glass");
    }
    if ((item === dust || item === clayDust) && !plan.ready && args.count > 1) {
      // A worn mortar can fail part-way through the batch. Use up its last charges first.
      limit = Math.floor(args.count / 2);
      args.count = limit;
      continue;
    }
    if (plan.ready) {
      assert(!plan.missing.length && plan.steps.length && !plan.executed);
      const beforeBag = await bag();
      const before = count(beforeBag, item);
      const reservedGlass = item === dust ? count(await bag(), glass) : 0;
      const r = await act('craft.execute', {...args,planStamp:plan.planStamp});
      if (item === dust) assert.equal(count(await bag(), glass), reservedGlass, "Lost finished glass");
      assert(r.executed && r.ready && matches(r.output, item));
      assert.equal(r.runs, args.count);
      assert.equal(r.output.count, plan.output.count);
      assert.equal(count(await bag(), item), before + r.output.count, `Not delivered: ${item}`);
      log('crafted', item, r.output.count, 'via', [...new Set(r.steps.map(s => s.station))].join(', '));
      return;
    }
    const missing = plan.missing.map(s => `${s.key} x${s.count}`).join(', ');
    log('plan', item, plan.reason, missing);
    assert(plan.bench || !plan.needsBench, `Blocked by workbench: ${item}`);
    const leaf = plan.missing.find(s => leaves.some(v => drop(v) === id(s)));
    if (leaf) {
      const resource = leaves.find(v => drop(v) === id(leaf));
      const tool = { cobblestone: pick, sand: shovel, gravel: shovel, clay: shovel, log: axe }[resource];
      await mine(resource, Math.min(64, leaf.count), tool);
    } else if (plan.missing.some(s => id(s) === stone)) {
      const n = plan.missing.find(s => id(s) === stone).count;
      await smelt(count(await bag(), stone) + n, stone);
    } else if (item !== flint && plan.missing.some(s => id(s) === flint)) {
      await makeFlint(plan.missing.find(s => id(s) === flint).count);
    } else throw new Error(`No gatherable prerequisite for ${item}: ${missing}`);
  }
  throw new Error(`Planner did not converge: ${item}`);
}

const layout = {
  bench: [2, 2, ['bench']], furnace: [5, 2, ['furnace']],
  furnace_bank: [5, 5, ['furnace', 'furnace', 'furnace']],
  double_chest: [10, 5, ['chest', 'chest']], workshop: [5, 7, ['bench', 'furnace', 'chest', 'chest']]
};
const blocks = { bench: mc('crafting_table'), furnace: mc('furnace'), chest: mc('chest') };
function blueprint(key) {
  const [x, z, kinds] = layout[key];
  const args = { blueprint: key, dim: 0, x: 16 * plot.cx + x, y: 200, z: 16 * plot.cz + z, facing: 'north' };
  const cells = kinds.map((kind, i) => ({ kind, x: args.x + i, y: args.y, z: args.z }));
  return { args, cells };
}
function placed(s, key) {
  const { cells } = blueprint(key);
  const row = cells.map(c => {
    const node = s.nodes.find(n => n.dim === 0 && n.x === c.x && n.y === c.y && n.z === c.z);
    if (node) assert.equal(node.visualType, c.kind, `Wrong block at ${c.x},${c.z}`);
    return node;
  }).filter(Boolean);
  assert(!row.length || row.length === cells.length, `Partial ${key}`);
  return row;
}
async function quote(key, remove = false) {
  const { args, cells } = blueprint(key);
  const q = await act('build.quote', { ...args, remove });
  assert.deepEqual(q.blocks, cells);
  const items = cells.map(c => blocks[c.kind]);
  assert.deepEqual(q.materials.flatMap(m => Array(m.need).fill(m.item)).sort(), items.sort());
  return q;
}
async function build(key, remove = false) {
  const { args, cells } = blueprint(key);
  const q = await quote(key, remove);
  assert(q.canBuild, `${key}: ${q.reason}`);
  const before = await bag();
  const result = await act(remove ? 'build.remove' : 'build.place', args);
  assert.deepEqual(result.blocks, cells);
  const after = await bag();
  for (const m of q.materials) {
    assert.equal(count(after, m.item) - count(before, m.item), remove ? m.need : -m.need, m.item);
  }
  assert.equal(placed(await snapshot(), key).length, remove ? 0 : cells.length);
  assert.equal((await quote(key, remove)).canBuild, false, 'Duplicate build or removal');
  log(remove ? 'returned' : 'placed', key, cells.length);
}
async function starter() {
  if (placed(await snapshot(), 'bench').length || find(await bag(), blocks.bench)) return;
  for (const [resource, n] of Object.entries({ log: 4, gravel: 6, reeds: 6, sand: 1 })) {
    await gather(resource, n);
  }
}
async function bench() {
  const exists = placed(await snapshot(), 'bench').length > 0;
  const search = () => act('craft.search', { query: blocks.furnace });
  assert.equal((await search()).bench, exists);
  if (!exists) {
    await craft(blocks.bench);
    await build('bench');
  }
  assert.equal((await search()).bench, true, 'Craft planner did not detect physical workbench');
}
async function tools() {
  if (placed(await snapshot(), 'furnace').length) return;
  await craft(mc('wooden_hoe'));
  for (const [tool, resource] of [[pick, 'cobblestone'], [axe, 'log'], [shovel, 'sand']]) {
    await craft(tool);
    await mine(resource, 1, tool);
  }
}
async function furnace() {
  if (!placed(await snapshot(), 'furnace').length) {
    if (!find(await bag(), blocks.furnace)) await gather('cobblestone', 8, pick);
    await craft(blocks.furnace);
    await build('furnace');
  }
  const [f] = placed(await snapshot(), 'furnace');
  assert(!f.readOnly && f.input.start === 0 && f.fuel.start === 1 && f.output.start === 2);
}
async function blueprints() {
  for (const key of ['double_chest', 'workshop']) {
    const q = await quote(key);
    assert(q.materials.some(m => m.missing > 0) && !q.canBuild, `Expected shortage: ${key}`);
    log(key, q.reason);
  }
  if (placed(await snapshot(), 'furnace_bank').length) return;
  const needed = 3 - count(await bag(), blocks.furnace);
  if (needed > 0) await gather('cobblestone', 8 * needed, pick);
  await craft(blocks.furnace, 3);
  await build('furnace_bank');
  await build('furnace_bank', true);
  await build('furnace_bank');
}

const glass = 'tconstruct:glassblock@0', fuel = mc('log'), cobble = mc('cobblestone'), stone = mc('stone');
const flint = mc('flint'), dust = 'gregtech:gt.metaitem.01@2890';
const clayDust = 'gregtech:gt.metaitem.01@2805', grout = 'tconstruct:craftedsoil@1';
const blank = 'dreamcraft:unfiredsearedbrick@0', brick = 'tconstruct:materials@2';
const clayBucket = kind => `iguanatweakstconstruct:claybucket${kind}@0`;
const rawBucket = clayBucket('unfired'), bucket = clayBucket('fired'), water = clayBucket('water'), lava = clayBucket('lava');
const kiln = new Map([[stone, cobble], [bucket, rawBucket], [brick, blank]]);
async function makeFlint(n) {
  const have = count(await bag(), flint);
  await gather('gravel', 3 * n, shovel);
  await craft(flint, have + n);
}
async function makeDust(n, item = dust) {
  if (count(await bag(), item) >= n) return;
  const catalog = await act('craft.search', { query: '燧石研钵', offset: 0 });
  const mortar = catalog.items.find(s => s.meta === 24)?.key;
  assert(mortar, 'Missing flint mortar in starter recipes');
  while (count(await bag(), item) < n) {
    if (!find(await bag(), mortar)) {
      await smelt(5, stone);
      if (!count(await bag(), flint)) await makeFlint(1);
      await craft(mortar);
    }
    // Small batches bound planner work and recheck mortar wear between batches.
    const have = count(await bag(), item);
    const batch = Math.min(8, n - have);
    if (item === dust) {
      await gather('sand', batch, shovel);
      await gather('gravel', 3 * batch, shovel);
    }
    else await gather('clay', 4 * batch, shovel); // Four mortar-ground small dusts per clay dust.
    await craft(item, have + batch);
  }
}

const slot = (f, i) => f.slots.find(s => s.index === i);
async function put(f, toSlot, item, n) {
  const b = await bag(), from = find(b, item);
  assert(from && !slot(f, toSlot), `Need ${item} and empty slot ${toSlot}`);
  n = Math.min(n, from.count); // A resumed backpack can have split stacks.
  const r = await act('inventory.move', { from: 'player', fromSlot: from.index, expectedFrom: from.stamp,
    to: f.id, toSlot, expectedTo: 'empty', count: n });
  assert.equal(r.moved, n);
  assert.equal(count(await bag(), item), count(b, item) - n);
  return n;
}
async function take(f, out) {
  const item = stackKey(out), before = count(await bag(), item);
  const r = await act('inventory.move', { from: f.id, fromSlot: 2, expectedFrom: out.stamp, to: 'player' });
  assert(r.moved > 0 && id(r) === id(out));
  const after = count(await bag(), item);
  assert.equal(after, before + r.moved);
  log(item, 'in backpack:', after);
}

// Only registered furnace inputs. Resume pending batches even when another
// prerequisite (e.g. a new mortar) needs an oven in the meantime.
async function smelt(goal, product) {
  const input = kiln.get(product);
  assert(input, `Not a furnace product: ${product}`);
  const until = Date.now() + 1800000;
  let lastLog = 0;
  while (Date.now() < until) {
    const have = count(await bag(), product);
    if (have >= goal) return;
    const s = await snapshot();
    const ovens = placed(s, 'furnace').concat(placed(s, 'furnace_bank'));
    assert(stage === 'roof' ? ovens.length === 4 : [1, 4].includes(ovens.length));
    for (const f of ovens) {
      for (const x of f.slots) {
        const allowed = [[...kiln.values()], [fuel], [...kiln.keys()]][x.index];
        assert(allowed.some(item => matches(x, item)), `Unexpected ${x.item}@${x.meta} in ${f.id}`);
      }
    }
    const done = ovens.find(f => !slot(f, 0) && slot(f, 2));
    if (done) { await take(done, slot(done, 2)); continue; }
    const cold = ovens.find(f => slot(f, 0) && !slot(f, 1) && !f.active);
    if (cold) {
      const n = Math.ceil(slot(cold, 0).count * 200 / 300);
      await gather('log', n, axe);
      await put(cold, 1, fuel, n);
      continue;
    }
    const pending = ovens.reduce((sum, f) => sum + count(f, input) + count(f, product), 0);
    const remaining = goal - have - pending;
    const empty = ovens.find(f => !slot(f, 0));
    if (remaining > 0 && empty) {
      const n = Math.min(product === brick ? 8 : 64, remaining);
      if (count(await bag(), input) < n) {
        if (input === cobble) await gather('cobblestone', n, pick);
        else if (input === rawBucket) {
          await makeDust(5, clayDust);
          await craft(rawBucket);
        } else await makeBlanks(n);
        continue; // Nested production can have used or emptied this oven.
      }
      const loaded = await put(empty, 0, input, n);
      log('loaded', empty.id, input, loaded);
      continue;
    }
    if (Date.now() - lastLog > 30000) {
      log('cooking', product, ovens.map(f => ({ input: slot(f, 0)?.count, output: slot(f, 2)?.count, progress: f.progress })));
      lastLog = Date.now();
    }
    await sleep(1000);
  }
  throw new Error(`Timeout waiting for ${goal} ${product}; verify furnace recipe, fuel and server ticks`);
}

async function fillWater() {
  if (find(await bag(), water)) return;
  await smelt(1, bucket);
  await mine('water', 1, bucket);
}

async function makeBlanks(n) {
  const missing = n - count(await bag(), blank);
  while (count(await bag(), grout) < missing) {
    // The registered clay-block route can consume a full bucket. Reserve grout water last.
    await makeDust(2, clayDust);
    await fillWater();
    await gather('sand', 3, shovel);
    await gather('gravel', 3, shovel);
    await craft(grout, count(await bag(), grout) + 1); // One water bucket per recipe.
  }
  await craft(blank, n);
}

const controller = () => ({ x: 16 * plot.cx + 9, y: 201, z: 16 * plot.cz + 10 });
const foundry = action => act('foundry.' + action, controller());
const control = 'tconstruct:smeltery@0', drain = 'tconstruct:smeltery@1', wall = 'tconstruct:smeltery@2';
const tank = 'tconstruct:lavatank@0', faucet = 'tconstruct:searedblock@1', basin = 'tconstruct:searedblock@2';
const channel = 'tconstruct:castingchannel@0';
const components = [control, tank, drain, wall, wall, faucet, basin];

async function makeComponents() {
  // Reserve the two structural walls as well as the ones consumed by the
  // controller, tank and basin. Recompute from actual parts after interruption.
  const b = await bag(), need = item => find(b, item) ? 0 : 1;
  const walls = 2 + 4 * (need(control) + need(tank)) + 7 * need(basin);
  const pairs = Math.max(0, Math.ceil((walls - count(b, wall)) / 2));
  const bricks = 8 * pairs + 4 * (need(control) + need(tank)) + 5 * need(faucet)
    + need(drain) * (8 + 7 * need(channel));
  log('preparing', bricks, 'seared bricks total,', pairs, 'wall pairs');
  await smelt(bricks, brick);
  while (count(await bag(), wall) < walls) {
    await fillWater();
    await craft(wall, count(await bag(), wall) + 1);
  }
  if (need(control)) await craft(blocks.furnace);
  for (const item of [control, tank, drain, faucet, basin]) await craft(item);
}

async function smeltery() {
  const { x, y, z } = controller();
  const args = { blueprint: 'smeltery', dim: 0, x, y: y - 1, z, facing: 'north' };
  const q = await act('build.quote', args);
  const cells = [
    ['smeltery', 0, 0, 0], ['tank', -1, 0, 1], ['drain', 1, 0, 1], ['brick', 0, -1, 1],
    ['brick', 0, 0, 2], ['faucet', 2, 0, 1], ['basin', 2, -1, 1]
  ].map(([kind, dx, dy, dz]) => ({ kind, x: x + dx, y: y + dy, z: z + dz }));
  assert.deepEqual(q.blocks, cells);
  assert.deepEqual([q.x, q.y, q.z], [x, y, z]);
  assert.deepEqual(q.materials.flatMap(m => Array(m.need).fill(stackKey(m))).sort(), [...components].sort());
  if (resume && q.reason?.includes('位置已占用')) {
    log('checking existing controller at', controller());
  } else {
    if (!q.canBuild) {
      assert(q.reason?.startsWith('背包还缺') && q.materials.some(m => m.missing > 0), q.reason);
      await makeComponents();
    }
    const ready = await act('build.quote', args);
    assert(ready.canBuild, ready.reason);
    const b = await bag();
    const result = await act('build.place', args);
    assert.deepEqual(result.blocks, q.blocks);
    const after = await bag();
    for (const m of q.materials) {
      const key = stackKey(m);
      assert.equal(count(b, key) - count(after, key), m.need, key);
    }
    assert.equal((await act('build.quote', args)).canBuild, false);
  }
  const until = Date.now() + 30000;
  do {
    const state = await foundry('status');
    assert.deepEqual([state.x, state.y, state.z], [x, y, z]);
    if (state.formed && state.slots > 0) return log('formed', controller(), state.slots, 'slots');
    await sleep(1000);
  } while (Date.now() < until);
  throw new Error('Smeltery did not form at ' + JSON.stringify(controller()));
}

async function refuel() {
  if (!find(await bag(), lava)) {
    await smelt(1, bucket);
    const before = await bag();
    const r = await foundry('lava'); // Requires a real lava source and the fired bucket.
    assert(r.amount === 1000 && r.count === 1 && id(r) === lava.split('@')[0]);
    const after = await bag();
    assert.equal(count(after, bucket), count(before, bucket) - 1);
    assert.equal(count(after, lava), 1);
  }
  const s = await foundry('status');
  assert(s.canFuel, `Tank rejects filled clay bucket: ${JSON.stringify(s)}`);
  const before = count(await bag(), lava);
  const r = await foundry('fuel');
  assert(r.fuelMb > 0 || r.fuelTicks > 0, 'No fuel delivered to smeltery');
  assert.equal(count(await bag(), lava), before - 1);
  log('fueled', r.fuelMb, 'mB');
}

async function castGlass(goal) {
  // Never enqueue a new dust while the previous cast is in flight. The last
  // successful POST may have been a load/pour/take just before interruption.
  let lastLog = 0, deadline = Date.now() + 300000;
  let refills = 0;
  for (;;) {
    const s = await foundry('status');
    assert(s.formed && s.perDustMb === 1000 && s.perBlockMb === 1000 && s.capacityMb >= s.perBlockMb,
      `Unexpected glass route: ${JSON.stringify(s)}`);
    if (s.clear >= goal) {
      assert.equal(count(await bag(), glass), s.clear);
      return;
    }
    if (Date.now() > deadline) throw new Error(`Stalled casting: ${JSON.stringify(s)}`);
    if (s.canTake) {
      const taken = await foundry('take');
      assert.equal(taken.clear, s.clear + 1);
      assert.equal(count(await bag(), glass), taken.clear);
      log('clear glass in backpack:', taken.clear, '/', goal);
      deadline = Date.now() + 300000;
      refills = 0;
      continue;
    }
    if (s.canPour) {
      const poured = await foundry('pour');
      assert(poured.pouring || poured.basinMb > 0, 'Faucet did not start');
      log('pouring', s.perBlockMb, 'mB');
    } else if (!s.pouring && !s.ready && !s.basinMb && s.moltenMb < s.perBlockMb) {
      if (!s.inputs && !s.dust) {
        await makeDust(Math.min(8, goal - s.clear));
        // Time gathering and grinding a new batch is not time spent heating it.
        deadline = Date.now() + 300000;
        continue;
      }
      if (s.fuelMb <= 0 && s.fuelTicks <= 0) {
        assert(++refills <= 2, `Excess fuel for a single cast: ${JSON.stringify(s)}`);
        await refuel();
        deadline = Date.now() + 300000;
        continue;
      }
      if (!s.inputs && s.canLoad) {
        const loaded = await foundry('load');
        assert.equal(loaded.inputs, s.inputs + 1);
        assert.equal(loaded.dust, s.dust - 1);
        assert.equal(count(await bag(), dust), loaded.dust);
        deadline = Date.now() + 300000;
        log('loaded one glass dust');
      }
    }
    if (Date.now() - lastLog > 30000) {
      log('casting', s);
      lastLog = Date.now();
    }
    await sleep(1000);
  }
}

async function roof() {
  const { cx, cz, floor, lighting } = plot;
  const {stamp} = (await snapshot()).claims.find(c => c.cx===cx && c.cz===cz && c.active);
  const args = { cx, cz, stamp, floor, lighting, roof: true, upgrade: true, glassType: 'clear' };
  const q = await act('platform.quote', args);
  assert.deepEqual(q.cost, { clearGlass: 256 });
  assert(q.enabled, 'Platform building disabled');
  assert.equal(q.missing.clearGlass || 0, Math.max(0, 256 - count(await bag(), glass)));
  await castGlass(256);
  const ready = await act('platform.quote', args);
  assert.deepEqual(ready.missing, {});
  const before = count(await bag(), glass);
  const r = await act('platform.build', args);
  assert.deepEqual(r.cost, { clearGlass: 256 });
  assert.equal(count(await bag(), glass), before - 256);
  const s = await snapshot();
  const p = s.platforms.find(v => v.cx === cx && v.cz === cz);
  assert(p?.roof && p.floor === floor && p.lighting === lighting && p.freeMachineSlots > 0);
  assert(!s.platformSites.some(v => v.cx === cx && v.cz === cz && v.upgrade));
  assert(placed(s, 'bench').length && placed(s, 'furnace').length && placed(s, 'furnace_bank').length);
  log('256 clear glass spent; covered machine slots:', p.freeMachineSlots);
}

async function main() {
  if (base !== 'http://127.0.0.1:8767' || process.env.GTWEB_LIVE_TEST !== name || !/^E2E_[A-Za-z0-9]{6,12}$/.test(name)
      || !stages.includes(target) || (flag !== undefined && !resume) || process.argv.length > 6) {
    throw new Error(`Live writes require GTWEB_LIVE_TEST=<name>. Usage: node scripts/progression-e2e.cjs http://127.0.0.1:8767 E2E_<6-12 alphanumerics> [${stages.join('|')}] [--resume]`);
  }
  const mode = await request('auth/mode');
  assert(mode.offlineLoginEnabled && !mode.onlineMode, 'Offline test server only');
  player = (await request('auth/offline', { name })).player;
  try {
    assert(player.name === name && player.offline && !player.op && player.uuid, 'Expected non-op test player');
    const checks = { claim, mine: starter, bench, tools, furnace, blueprints, smeltery, glass: () => castGlass(1), roof };
    for (stage of stages) {
      await checks[stage]();
      log('PASS');
      if (plot.roof) return log('Already roofed; no replay');
      if (stage === target) return;
    }
  } finally {
    await request('auth/logout', {}).catch(e => console.warn('Logout:', e.message));
  }
}

if (require.main === module) main().catch(error => {
  console.error(`[${stage}] FAIL`, error);
  process.exitCode = 1;
});
