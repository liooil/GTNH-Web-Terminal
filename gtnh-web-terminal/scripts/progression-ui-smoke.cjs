'use strict';
// Manual live writes only. Use workshop-offline.cjs for local browser tests.
const assert = require('node:assert/strict');
const { chromium } = require('playwright-core');
const [, , origin, name] = process.argv;
const desktop = { width: 1440, height: 960 };
const mobile = { width: 390, height: 844 };
assert(origin === 'http://127.0.0.1:8767' && /^UI_[a-zA-Z0-9]{6,12}$/.test(name) && process.env.GTWEB_LIVE_TEST === name,
  'Manual live check requires explicit URL, UI_ player and matching GTWEB_LIVE_TEST');
const errors = [];
let stage = 'login';

(async () => {
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const page = await browser.newPage({ viewport: desktop, serviceWorkers: 'block' });
  const $ = selector => page.locator(selector);
  const tab = key => $(`[data-work=${key}]`).click();
  const action = req => req.url() === origin + '/api/v1/actions' && req.postDataJSON()?.type;
  let pulses = 0;
  page.setDefaultTimeout(15000);
  page.on('pageerror', err => errors.push(err.message));
  page.on('console', msg => { if (msg.type() === 'error') errors.push(msg.text()); });
  page.on('request', req => { if (action(req) === 'mine.heartbeat') pulses++; });
  page.on('response', res => {
    if (res.status() >= 400) errors.push(`${res.status()} ${action(res.request()) || new URL(res.url()).pathname}`);
  });
  page.on('requestfailed', req => {
    // Switching views or accepting a newer inventory revision can cancel a poll.
    if (req.method() === 'GET' && req.failure()?.errorText === 'net::ERR_ABORTED') return;
    errors.push(`${new URL(req.url()).pathname} ${req.failure()?.errorText}`);
  });

  // Drive writes only via controls. Read the page's synced model to verify actual stacks and world nodes.
  async function bag() {
    return page.evaluate(expected => {
      const { inventory: b, player } = state;
      if (player.name !== expected || b.uuid !== player.uuid || b.source !== 'playerdata') throw Error('Unexpected inventory');
      const totals = {};
      for (const s of b.slots) if (s.count) totals[s.item] = (totals[s.item] || 0) + s.count;
      return totals;
    }, name);
  }

  async function layout(label) {
    const size = await page.evaluate(() => ({ width: innerWidth, content: document.documentElement.scrollWidth }));
    console.log('layout', label, size);
    if (size.width !== page.viewportSize().width || size.content > size.width) errors.push(`Overflow: ${label}`);
  }

  async function gather(resource, amount) {
    stage = `hold ${resource} x${amount}`;
    const card = $(`.mining-card[data-resource=${resource}]`);
    const face = card.locator('.mining-target');
    const start = pulses;
    await face.hover();
    await page.mouse.down();
    try {
      await face.locator('.mining-cracks').waitFor();
      await page.waitForFunction(({item, amount}) => state.inventory.slots.reduce(
        (total, slot) => total + (slot.item === item ? slot.count : 0), 0) >= amount,
        {item: 'minecraft:' + resource, amount}, { timeout: 90000 });
    } finally {
      await page.mouse.up();
    }
    await card.filter({ hasText: `背包 × ${amount}` }).waitFor();
    const end = pulses;
    assert(end > start, 'No active gathering heartbeats');
    assert.match(await $('.mining-status').innerText(), /已停止/);
    assert(await face.locator('.mining-cracks').isHidden());
    // Observe a quiet interval across multiple heartbeat periods, then read a fresh inventory.
    await page.waitForTimeout(1500);
    await Promise.all([page.waitForResponse(r => r.url() === origin + '/api/v1/player/inventory' && r.ok()), $('#refresh').click()]);
    await page.waitForFunction(() => !state.read && !state.error);
    assert.equal(pulses, end, 'Gathering continued after pointerup');
    assert.equal((await bag())['minecraft:' + resource], amount);
    console.log(stage, 'pulses', end - start, 'after release', pulses - end, await bag());
  }

  try {
    await page.context().route('**/*', route => new URL(route.request().url()).origin === origin ? route.continue() : route.abort());
    console.log('Headless Edge', browser.version(), origin, name);
    await page.goto(origin);
    await $('#playerName').fill(name);
    await $('#offlineForm button[type=submit]').click();
    await $('#plotClaim:enabled').waitFor();
    assert(await page.evaluate(expected => {
      const { player, inventory: b, snapshot: s } = state;
      return player.name === expected && b.uuid === player.uuid && !b.exists && b.source === 'missing'
        && s.progression && !s.claimed && !s.platforms.length && !s.nodes.length;
    }, name), 'Not an empty new progression account');

    stage = 'claim';
    await $('#plotClaim').click();
    await page.waitForFunction(() => state.snapshot.claimed && state.snapshot.platforms.length === 1);
    const { cx, cz, floor, roof, torches } = await page.evaluate(() => state.snapshot.platforms[0]);
    assert.equal(floor, 'grass');
    assert.equal(roof, false);
    assert.deepEqual(await bag(), {});
    console.log('claimed', { cx, cz, floor, roof, torches: torches?.length }, 'empty backpack');
    await page.setViewportSize(mobile);
    await tab('Mining');
    await $('[data-resource=gravel] .mining-target:enabled').waitFor();
    await layout('mining');
    await gather('gravel', 6);
    if (await $('.mine-new:enabled').count()) await $('.mine-new').click();
    await $('[data-resource=log] .mining-target:enabled').waitFor();
    await gather('log', 2);

    stage = 'craft';
    await tab('Craft');
    await $('.craft-choice[title*="minecraft:crafting_table:"]').first().click();
    await $('.craft-execute:enabled').waitFor();
    await layout('craft preview');
    await $('.craft-execute').click();
    await page.waitForFunction(() => state.inventory.slots.some(s => s.item === 'minecraft:crafting_table' && s.count === 1));
    console.log('crafted', await bag());

    stage = '3D site selection';
    await tab('Building');
    await layout('building');
    await page.setViewportSize(desktop);
    await $('.bld-map').click();
    await $('#rotate3d').waitFor();
    const canvas = $('#factory3d-canvas');
    await canvas.scrollIntoViewIfNeeded();
    await page.waitForFunction(() => {
      const c = document.querySelector('#factory3d-canvas');
      const gl = c.getContext('webgl2');
      if (!gl || gl.isContextLost()) return false;
      const pixels = new Uint8Array(32 * 32 * 4);
      gl.readPixels(c.width / 2 - 16, c.height / 2 - 16, 32, 32, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
      return new Set(new Uint32Array(pixels.buffer)).size > 4 && gl.getError() === gl.NO_ERROR;
    });
    const { width, height } = await canvas.boundingBox();
    console.log('WebGL2 non-blank', width, height);
    // Pick near the centre but away from the central torch. Reuse the same pixel to remove.
    const position = { x: Math.floor(width / 2) + 43, y: Math.floor(height / 2) + 7 };
    await canvas.click({ position });
    await $('#review3d').click();
    await $('.bld-submit:enabled').waitFor();
    const x = cx * 16 + Number(await $('.bld-x').inputValue());
    const z = cz * 16 + Number(await $('.bld-z').inputValue());
    assert.equal(await $('.bld-site').inputValue(), `${cx},${cz}`);
    assert.equal(await $('.bld-plan').inputValue(), 'bench');
    console.log('picked', x, 200, z);

    for (const remove of [false, true]) {
      stage = remove ? 'remove' : 'place';
      if (remove) {
        await $('.bld-mode').selectOption('remove');
        await tab('Factory');
        await canvas.click({ position });
        await $('#review3d').click();
      }
      await $('.bld-submit:enabled').waitFor();
      assert.equal(cx * 16 + Number(await $('.bld-x').inputValue()), x);
      assert.equal(cz * 16 + Number(await $('.bld-z').inputValue()), z);
      const prompt = remove ? '确认拆除工作台' : '确认放置工作台';
      page.once('dialog', dialog => dialog.type() === 'confirm' && dialog.message().startsWith(prompt)
        ? dialog.accept() : dialog.dismiss());
      await $('.bld-submit').click();
      await page.waitForFunction(({ x, z, remove }) => {
        const found = state.snapshot.nodes.some(n => n.visualType === 'bench' && n.x === x && n.y === 200 && n.z === z);
        return found !== remove && !document.querySelector('.bld-mode').disabled;
      }, { x, z, remove });
      const items = await bag();
      assert.equal(items['minecraft:crafting_table'] || 0, Number(remove));
      console.log(stage, 'verified in snapshot and inventory', items);
    }
    await page.setViewportSize(mobile);
    await layout('map');
    assert.deepEqual(errors, []);
    console.log('PASS progression UI; browser and HTTP errors: 0');
  } catch (err) {
    const status = await $('#authError, #warning, #startTip, .mining-status, .craft-status, .craft-plan, .bld-summary, #view3d-empty, #toasts')
      .filter({ visible: true }).allInnerTexts();
    console.error('FAIL', name, stage, status.join(' | ').slice(0, 1200), errors);
    throw err;
  } finally {
    await browser.close();
  }
})().catch(err => { console.error(err); process.exitCode = 1; });
