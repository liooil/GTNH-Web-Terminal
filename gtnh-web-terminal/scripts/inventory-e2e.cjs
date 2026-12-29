#!/usr/bin/env node
/*
 * GTNH Web Terminal player backpack E2E.
 * Assumes the operator has just run both fixtures in the server console:
 *   gtweb fixture
 *   gtweb backpackfixture <player>
 * Usage: node scripts/inventory-e2e.cjs [baseUrl] [playerName]
 * Covers read, merge, split, swap, invalid-operation rejection, chest<->backpack,
 * backpack->real macerator->backpack and persistence across a fresh login.
 */
'use strict';
const base = (process.argv[2] || 'http://127.0.0.1:8765').replace(/\/$/, '');
const playerName = process.argv[3] || process.env.GTW_PLAYER || 'WebTester';
let cookie = '';
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
function need(cond, msg) { if (!cond) throw new Error(msg); }

async function request(method, path, body, withCookie = true) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (withCookie && cookie) headers.Cookie = cookie;
  const res = await fetch(base + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  let data = null;
  try { data = await res.json(); } catch (ignored) {}
  return { status: res.status, data, res };
}
async function jsonOk(method, path, body) {
  const r = await request(method, path, body);
  if (r.status < 200 || r.status >= 300) throw new Error(method + ' ' + path + ' -> HTTP ' + r.status + ' ' + ((r.data && r.data.error) || ''));
  return r.data;
}
function cookieFrom(res) {
  const values = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : [res.headers.get('set-cookie')];
  for (const value of values) {
    if (!value) continue;
    const pair = value.split(';')[0].trim();
    if (pair.startsWith('gtw_session=')) return pair;
  }
  return '';
}
const invData = async () => (await jsonOk('GET', '/api/v1/player/inventory')).inventory;
const snapData = async () => jsonOk('GET', '/api/v1/snapshot');
const act = async payload => {
  const data = await jsonOk('POST', '/api/v1/actions', payload);
  need(data.ok === true, 'action response not ok');
  return data.result;
};
const slot = (inv, index) => (inv.slots || []).find(s => s.index === index) || { index, count: 0 };
const item = (slotObj, id, count) => slotObj.item === id && slotObj.count === count;

(async () => {
  const mode = (await request('GET', '/api/v1/auth/mode', undefined, false)).data;
  need(mode.offlineLoginEnabled, 'This script covers offline-mode player login only');
  const anon = await request('GET', '/api/v1/player/inventory', undefined, false);
  need(anon.status === 401, 'inventory without a session must be 401, got ' + anon.status);
  const login = await request('POST', '/api/v1/auth/offline', { name: playerName }, false);
  need(login.status === 200, 'offline login failed: ' + JSON.stringify(login.data));
  cookie = cookieFrom(login.res);
  need(!!cookie, 'login did not set gtw_session');

  let inv = await invData();
  need(inv.exists === true, 'no playerdata for ' + playerName + '; run gtweb backpackfixture ' + playerName);
  need(inv.source === 'playerdata', 'expected offline playerdata source, got ' + inv.source);
  need(inv.mainSize >= 36 && inv.armorSize === 4 && inv.armorStart === inv.mainSize, 'unexpected main/armor sizes: ' + inv.mainSize + '/' + inv.armorStart + '/' + inv.armorSize);
  need(inv.slots.length === inv.mainSize + inv.armorSize, 'slot count mismatch with mainSize+armorSize: ' + inv.slots.length);
  need(inv.stats.usedSlots === 11 && inv.stats.totalItems === 82, 'unexpected fixture stats: ' + JSON.stringify(inv.stats));
  need(inv.stats.capacity === inv.mainSize, 'stats capacity does not match actual mainInventory length');
  need(inv.heldSlot === 0, 'expected held slot 0 in fixture');
  need(item(slot(inv, 0), 'minecraft:diamond_pickaxe', 1), 'fixture slot 0 should be a diamond pickaxe');
  need(item(slot(inv, 4), 'minecraft:apple', 3), 'fixture slot 4 should be 3 apples');
  need(item(slot(inv, 10), 'minecraft:apple', 2), 'fixture slot 10 should be 2 apples');
  need(item(slot(inv, 20), 'minecraft:coal', 16), 'fixture slot 20 should be 16 coal');
  need(item(slot(inv, 21), 'minecraft:coal', 8), 'fixture slot 21 should be 8 coal');
  const boots = inv.slots.find(s => s.role === 'boots');
  const helmet = inv.slots.find(s => s.role === 'helmet');
  need(!!boots && item(boots, 'minecraft:leather_boots', 1), 'fixture boots missing');
  need(!!helmet && item(helmet, 'minecraft:leather_helmet', 1), 'fixture helmet missing');
  console.log('PASS backpack read:', inv.mainSize, 'main +', inv.armorSize, 'armor slots, 11 stacks / 82 items, held slot 0; armor at', inv.armorStart);
  need(slot(inv, 4).label === '苹果' && slot(inv, 0).label === '钻石镐' && slot(inv, 15).label === '红石', 'GTNH zh_CN item names are not applied: ' + [slot(inv,4).label, slot(inv,0).label, slot(inv,15).label].join(' / '));
  need(boots.label === '皮革靴子' && helmet.label === '皮革帽子', 'GTNH zh_CN armor names are not applied');
  console.log('PASS GTNH i18n item labels: 苹果 / 钻石镐 / 红石 / 皮革靴子');

  // Merge a complete stack into a same-item stack.
  let r = await act({ type: 'inventory.move', from: 'player', fromSlot: 10, to: 'player', toSlot: 4 });
  need(r.moved === 2, 'merge should move 2 apples, got ' + JSON.stringify(r));
  inv = await invData();
  need(item(slot(inv, 4), 'minecraft:apple', 5) && slot(inv, 10).count === 0, 'merge result mismatch');
  console.log('PASS backpack merge: slot 10 -> 4, apples now x5');

  // Split a specific count into another slot.
  r = await act({ type: 'inventory.move', from: 'player', fromSlot: 4, to: 'player', toSlot: 10, count: 2 });
  need(r.moved === 2, 'split should move exactly 2, got ' + JSON.stringify(r));
  r = await act({ type: 'inventory.move', from: 'player', fromSlot: 10, to: 'player', toSlot: 9, count: 1 });
  need(r.moved === 1, 'second split should move 1');
  inv = await invData();
  need(item(slot(inv, 4), 'minecraft:apple', 3) && item(slot(inv, 10), 'minecraft:apple', 1) && item(slot(inv, 9), 'minecraft:apple', 1), 'split result mismatch');
  console.log('PASS backpack split: 3 remain at 4, 1 at 10, 1 at 9');

  // No count + a different destination item = Minecraft-like swap.
  r = await act({ type: 'inventory.move', from: 'player', fromSlot: 9, to: 'player', toSlot: 20 });
  need(r.swapped === true && r.moved === 0, 'expected swap result, got ' + JSON.stringify(r));
  inv = await invData();
  need(item(slot(inv, 9), 'minecraft:coal', 16) && item(slot(inv, 20), 'minecraft:apple', 1), 'swap result mismatch');
  console.log('PASS backpack swap: slot 9 apple x1 <-> slot 20 coal x16');

  // A partial count may not be moved onto a different item.
  let bad = await request('POST', '/api/v1/actions', { type: 'inventory.move', from: 'player', fromSlot: 9, to: 'player', toSlot: 12, count: 1 });
  need(bad.status === 409, 'partial move onto a different item should be 409, got ' + bad.status + ' ' + JSON.stringify(bad.data));
  const armorSlot = inv.slots.find(s => s.section === 'armor' && s.count > 0);
  need(!!armorSlot, 'no worn armor to test the read-only guard');
  bad = await request('POST', '/api/v1/actions', { type: 'inventory.move', from: 'player', fromSlot: armorSlot.index, to: 'player', toSlot: 5 });
  need(bad.status === 400, 'armor slot move should be rejected with 400, got ' + bad.status + ' ' + JSON.stringify(bad.data));
  console.log('PASS invalid moves rejected: partial swap 409, armor 400');

  // Real chest -> backpack, then backpack -> real LV Macerator input.
  let snap = await snapData();
  const machine = snap.nodes.find(n => n.kind === 'machine');
  const chest = snap.nodes.find(n => n.kind === 'container');
  need(!!machine && !!chest, 'run gtweb fixture first (machine + chest missing)');
  const logSlot = (chest.slots || []).find(s => s.item === 'minecraft:log');
  need(!!logSlot && logSlot.count >= 1, 'run gtweb fixture first (chest has no oak log)');
  need(machine.label === '基础研磨机' && chest.label === '箱子' && logSlot.label === '橡木', 'GTNH zh_CN machine/container names are not applied: ' + [machine.label, chest.label, logSlot.label].join(' / '));
  console.log('PASS GTNH i18n snapshot labels: 基础研磨机 / 箱子 / 橡木');
  r = await act({ type: 'inventory.move', from: chest.id, fromSlot: logSlot.index, to: 'player', count: 1 });
  need(r.moved === 1, 'chest -> backpack should move one log');
  inv = await invData();
  const bagLog = (inv.slots || []).find(s => s.item === 'minecraft:log' && s.count >= 1);
  need(!!bagLog, 'log did not appear in the backpack');
  r = await act({ type: 'inventory.move', from: 'player', fromSlot: bagLog.index, to: machine.id, count: 1 });
  need(r.moved === 1, 'backpack -> machine should move one log');
  console.log('PASS cross-container moves: chest -> backpack -> real ' + machine.label + ' input');

  // Wait for the real GT recipe, then take the real output into the backpack.
  let outSlot = null;
  const deadline = Date.now() + 60000;
  while (Date.now() < deadline) {
    snap = await snapData();
    const m = snap.nodes.find(n => n.id === machine.id);
    outSlot = m && (m.slots || []).find(s => s.role === 'output' && s.count > 0);
    if (outSlot) break;
    await sleep(1000);
  }
  need(!!outSlot, 'timed out waiting for the real Macerator output');
  need(outSlot.label === '木末', 'GTNH zh_CN dynamic material label expected 木末, got ' + outSlot.label);
  r = await act({ type: 'inventory.move', from: machine.id, fromSlot: outSlot.index, to: 'player' });
  need(r.moved >= 1, 'machine output -> backpack should move the product');
  inv = await invData();
  const pulp = (inv.slots || []).find(s => s.item === 'gregtech:gt.metaitem.01' && s.meta === 2809 && s.count > 0);
  need(!!pulp, 'Wood Pulp did not appear in the backpack');
  console.log('PASS real machine output -> backpack:', pulp.label, 'x' + pulp.count);

  // Fresh login: the same persisted GTNH playerdata must still have the moved things.
  const login2 = await request('POST', '/api/v1/auth/offline', { name: playerName }, false);
  cookie = cookieFrom(login2.res);
  need(!!cookie, 'second login did not set cookie');
  inv = await invData();
  need((inv.slots || []).some(s => s.item === 'gregtech:gt.metaitem.01' && s.meta === 2809 && s.count === pulp.count), 'playerdata did not persist across login');
  need(item(slot(inv, 9), 'minecraft:coal', 16) && item(slot(inv, 20), 'minecraft:apple', 1), 'earlier backpack edits did not persist');
  console.log('PASS persisted across fresh login; final usedSlots', inv.stats.usedSlots, 'totalItems', inv.stats.totalItems);

  // A different player has no fixture data (but the session itself is valid).
  const loginOther = await request('POST', '/api/v1/auth/offline', { name: 'Other_Tester' }, false);
  need(loginOther.status === 200, 'other offline login failed');
  const otherCookie = cookieFrom(loginOther.res);
  cookie = otherCookie;
  const other = await invData();
  need(other.exists === false && other.source === 'missing', 'other player should have no saved backpack');
  console.log('PASS another player cannot see WebTester backpack (missing playerdata expected)');
  console.log('PASS inventory-e2e complete');
})().catch(err => { console.error('FAIL', err.message); process.exitCode = 1; });
