#!/usr/bin/env node
/*
 * End-to-end smoke test for the GTNH Web Terminal first vertical slice.
 * Usage: node scripts/smoke-e2e.cjs [baseUrl] [playerName]
 * Works on test servers in offline-mode (player-name login). It uses the same
 * session cookie that the browser receives, then exercises the real machine loop.
 */
'use strict';

const base = (process.argv[2] || 'http://127.0.0.1:8765').replace(/\/$/, '');
const playerName = process.argv[3] || process.env.GTW_PLAYER || 'WebTester';
let cookie = '';
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const fail = msg => { throw new Error(msg); };

async function request(method, path, body, withCookie = true) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (withCookie && cookie) headers.Cookie = cookie;
  const res = await fetch(base + path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  let data = null;
  try { data = await res.json(); } catch (ignored) {}
  if (!res.ok) fail(method + ' ' + path + ' -> HTTP ' + res.status + ' ' + ((data && data.error) || ''));
  return { res, data };
}
const snapshot = async () => (await request('GET', '/api/v1/snapshot')).data;
const act = async action => (await request('POST', '/api/v1/actions', action)).data;

function extractCookie(res) {
  const values = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : [res.headers.get('set-cookie')];
  for (const value of values) {
    if (!value) continue;
    const pair = value.split(';')[0].trim();
    if (pair.startsWith('gtw_session=')) return pair;
  }
  return '';
}

function pickFixture(snap) {
  const nodes = Array.isArray(snap.nodes) ? snap.nodes : [];
  const machines = nodes.filter(n => n.kind === 'machine');
  const machine = machines.find(n => /macerator/i.test(n.label || '')) || machines[0];
  if (!machine) fail('No supported GT machine in snapshot. Run "gtweb fixture" in the server console first.');
  const chests = nodes.filter(n => n.kind === 'container');
  const chest = chests.find(c => (c.slots || []).some(s => /log|wood/i.test(s.label || '') || /log/i.test(s.item || '')))
    || chests.find(c => c.slots && c.slots.length);
  if (!chest) fail('No chest with items in snapshot. Run "gtweb fixture" first.');
  const logSlot = (chest.slots || []).find(s => /log|wood/i.test(s.label || '') || /log/i.test(s.item || ''));
  if (!logSlot) fail('The fixture chest has no oak log to feed the Macerator. Reset with "gtweb fixture".');
  return { machine, chest, logSlot };
}

async function waitFor(label, fn, timeoutMs = 15000, everyMs = 1000) {
  const started = Date.now();
  let last = null;
  while (Date.now() - started < timeoutMs) {
    const snap = await snapshot();
    last = fn(snap);
    if (last) return last;
    await sleep(everyMs);
  }
  fail('Timed out waiting for ' + label);
}

(async () => {
  const mode = (await request('GET', '/api/v1/auth/mode', undefined, false)).data;
  console.log('auth mode:', JSON.stringify(mode));
  if (mode.onlineMode) fail('This smoke script covers offline-mode login only. Use Microsoft sign-in in the browser for online-mode servers.');
  const unauth = await fetch(base + '/api/v1/snapshot');
  if (unauth.status !== 401) fail('Snapshot without a session should be 401, got ' + unauth.status);
  console.log('PASS no-session snapshot rejected with 401');

  const login = await request('POST', '/api/v1/auth/offline', { name: playerName }, false);
  cookie = extractCookie(login.res);
  if (!cookie) fail('offline login succeeded without setting a gtw_session cookie');
  if (login.data.player.name !== playerName) fail('Logged-in player name mismatch');
  console.log('PASS offline player login:', login.data.player.name, login.data.player.uuid, 'op=' + login.data.player.op);

  const health = (await request('GET', '/health', undefined, false)).data;
  if (!health.ok) fail('/health did not return ok');
  console.log('PASS health:', JSON.stringify(health));

  let snap = await snapshot();
  if (!snap.ready) fail('Snapshot is not ready yet');
  console.log('PASS snapshot revision', snap.revision, 'nodes', snap.nodes.length, 'machines', snap.stats.machines);
  const { machine, chest, logSlot } = pickFixture(snap);
  console.log('fixture machine:', machine.id, machine.label);
  console.log('fixture chest:  ', chest.id, 'log slot', logSlot.index, logSlot.label, 'x' + logSlot.count);

  // Toggle the real working flag through the server and observe it in the next snapshots.
  let r = await act({ type: 'machine.setWorking', node: machine.id, working: false });
  if (!r.ok || r.result.working !== false) fail('setWorking(false) did not report working=false');
  await waitFor('working=false', s => {
    const m = s.nodes.find(n => n.id === machine.id);
    return m && m.working === false;
  });
  console.log('PASS machine.setWorking(false) observed in snapshot');
  r = await act({ type: 'machine.setWorking', node: machine.id, working: true });
  if (!r.ok || r.result.working !== true) fail('setWorking(true) did not report working=true');
  await waitFor('working=true', s => {
    const m = s.nodes.find(n => n.id === machine.id);
    return m && m.working === true;
  });
  console.log('PASS machine.setWorking(true) observed in snapshot');

  // Feed exactly one real oak log from the real chest into the real GT input slot.
  r = await act({ type: 'inventory.move', from: chest.id, fromSlot: logSlot.index, to: machine.id, count: 1 });
  if (!r.ok || r.result.moved !== 1) fail('chest -> machine move did not move exactly one item');
  if (!r.actor || r.actor.name !== playerName) fail('action response did not name the signed-in player as actor');
  console.log('PASS inventory.move chest -> macerator as', r.actor.name + ':', JSON.stringify(r.result));

  const sawWork = await waitFor('macerator progress', s => {
    const m = s.nodes.find(n => n.id === machine.id);
    return m && (m.active || m.progress > 0) ? m.progress : null;
  }, 15000, 1000);
  console.log('PASS real Macerator started; progress seen at', sawWork, 'ticks');

  const out = await waitFor('Macerator output', s => {
    const m = s.nodes.find(n => n.id === machine.id);
    if (!m) return null;
    const slot = (m.slots || []).find(sl => sl.role === 'output' && sl.count > 0);
    return slot || null;
  }, 60000, 1000);
  console.log('PASS Macerator produced:', out.label, 'x' + out.count, 'from', out.item + ':' + out.meta);

  r = await act({ type: 'inventory.move', from: machine.id, fromSlot: out.index, to: chest.id });
  if (!r.ok || r.result.moved < 1) fail('output -> chest move failed');
  console.log('PASS inventory.move macerator -> chest:', JSON.stringify(r.result));
  const chestGot = await waitFor('output in chest', s => {
    const c = s.nodes.find(n => n.id === chest.id);
    if (!c) return null;
    return (c.slots || []).find(sl => sl.label === out.label && sl.item === out.item && sl.meta === out.meta && sl.count > 0) || null;
  }, 10000, 1000);
  console.log('PASS output observed in real chest:', chestGot.label, 'x' + chestGot.count);

  snap = await snapshot();
  console.log('PASS smoke-e2e complete at revision', snap.revision);
})().catch(err => {
  console.error('FAIL', err.message);
  process.exitCode = 1;
});
