#!/usr/bin/env node
/*
 * GTNH Web Terminal backpack UI smoke (Playwright + Edge headless).
 * Prerequisites: the server has been reset with:
 *   gtweb fixture
 *   gtweb backpackfixture WebTester
 * Tests selecting/merging apples, splitting with the quantity field, swapping, backpack->chest,
 * chest->backpack, backpack->real Macerator, real output->backpack, then backpack->chest.
 * Saves docs/assets/gtnh-web-terminal-backpack.png before any mutations.
 */
'use strict';
const path = require('path');
const fs = require('fs');
const { chromium } = require(path.resolve(__dirname, '../../node_modules/playwright-core'));
const base = process.env.GTW_URL || 'http://127.0.0.1:8765/';
const playerName = process.env.GTW_PLAYER || 'WebTester';
const edgePath = process.env.GTW_EDGE || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const docs = path.resolve(__dirname, '../../docs/assets');

async function expectSlot(page, index, needle) {
  await page.waitForFunction(([slotIndex, text]) => {
    const el = document.querySelector('#backpack .bp-slot[data-slot="' + slotIndex + '"]');
    return !!el && (text === '空' ? el.classList.contains('empty') : el.innerText.includes(text));
  }, [index, needle], { timeout: 8000 });
}
async function bagSlot(page, text) {
  return page.locator('#backpack .bp-slot', { hasText: text }).first();
}

(async () => {
  const browser = await chromium.launch({ executablePath: edgePath, headless: true, args: ['--no-sandbox'] });
  const context = await browser.newContext({ viewport: { width: 1440, height: 1120 }, deviceScaleFactor: 1 });
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push('pageerror: ' + e.message));
  page.on('console', msg => { if (msg.type() === 'error') errors.push('console: ' + msg.text()); });

  await page.goto(base, { waitUntil: 'load' });
  await page.waitForSelector('#offlineBox:not([hidden])', { timeout: 10000 });
  await page.fill('#playerName', playerName);
  await page.locator('#offlineForm button[type=submit]').click();
  await page.waitForSelector('#app:not([hidden])', { timeout: 10000 });
  await page.click('[data-work=Logistics]');
  await page.waitForFunction(() => document.querySelectorAll('#bpMain .bp-slot').length === 27
    && document.querySelector('#bpMeta').innerText.includes('/37 格'), null, { timeout: 15000 });
  await page.waitForSelector('article.machine', { state: 'attached', timeout: 10000 });

  const meta = await page.locator('#bpMeta').innerText();
  const mainCount = await page.locator('#bpMain .bp-slot').count();
  const hotCount = await page.locator('#bpHotbar .bp-slot').count();
  const armorCount = await page.locator('#bpArmor .bp-slot').count();
  console.log('backpack meta:', meta);
  console.log('backpack grids: main', mainCount, 'hotbar', hotCount, 'armor', armorCount);
  if (mainCount !== 27 || await page.locator('#extra .bp-slot').count() !== 1 || hotCount !== 9 || armorCount !== 4) throw new Error('unexpected backpack grid sizes');
  if (!meta.includes('11/37 格') || !meta.includes('82 件物品')) throw new Error('unexpected backpack stats in header');
  await expectSlot(page, 4, '苹果');
  await expectSlot(page, 10, '苹果');
  await expectSlot(page, 20, '煤炭');

  // Every filled slot must show a real GTNH texture, not the old letter placeholder.
  await page.waitForFunction(() => {
    const imgs = [...document.querySelectorAll('#backpack img.bp-icon')];
    return imgs.length === 13 && imgs.every(img => img.complete && img.naturalWidth > 0);
  }, null, { timeout: 10000 });
  const nativeIcons = await page.locator('#backpack img.bp-icon').evaluateAll(imgs => imgs.map(img => ({
    src: img.getAttribute('src'), ok: img.complete && img.naturalWidth > 0, natural: img.naturalWidth + 'x' + img.naturalHeight
  })));
  console.log('native backpack icons:', nativeIcons.length, nativeIcons.every(i => i.ok) ? 'all loaded' : 'LOAD FAILED');
  if (nativeIcons.length !== 13 || nativeIcons.some(i => !i.ok || !i.src.includes('/api/v1/artwork/texture?path='))) {
    throw new Error('backpack is not showing the GTNH-native icons');
  }
  if (nativeIcons.some(i => i.natural !== '16x16')) throw new Error('unexpected GTNH icon dimensions: ' + nativeIcons.map(i => i.natural).join(','));

  const shot = path.join(docs, 'gtnh-web-terminal-backpack.png');
  await page.screenshot({ path: shot, fullPage: true });
  console.log('screenshot:', shot, fs.statSync(shot).size, 'bytes');

  // 1) Select Apple x2 at #10, then Apple x3 at #4 -> merge (quantity field empty).
  await page.locator('#backpack .bp-slot[data-slot="10"]').click();
  await page.waitForFunction(() => document.querySelector('#bpSelected').innerText.includes('已选'), null, { timeout: 3000 });
  await page.locator('#backpack .bp-slot[data-slot="4"]').click();
  await expectSlot(page, 4, '×5');
  await expectSlot(page, 10, '空');
  console.log('PASS UI merge: slot 10 -> 4 (apples x5)');

  // 2) Split one apple from #4 into empty #10 by setting the quantity field to 1.
  await page.fill('#bpCount', '1');
  await page.locator('#backpack .bp-slot[data-slot="4"]').click();
  await page.locator('#backpack .bp-slot[data-slot="10"]').click();
  await expectSlot(page, 4, '×4');
  await expectSlot(page, 10, '×1');
  console.log('PASS UI split: quantity=1, slot 4 -> 10');

  // 3) Empty quantity + different destination item = swap (apple x1 <-> coal x16).
  await page.fill('#bpCount', '');
  await page.locator('#backpack .bp-slot[data-slot="10"]').click();
  await page.locator('#backpack .bp-slot[data-slot="20"]').click();
  await expectSlot(page, 10, '煤炭');
  await expectSlot(page, 20, '苹果');
  console.log('PASS UI swap: slot 10 apple <-> slot 20 coal');

  // 4) Backpack -> nearest chest (the selected machine has a chest next to it).
  await page.locator('#backpack .bp-slot[data-slot="10"]').click();
  const toChest = page.locator('#bpToChest');
  console.log('bpToChest label:', await toChest.innerText());
  await toChest.click();
  await page.waitForFunction(() => {
    const c = document.querySelector('article.container');
    return !!c && c.innerText.includes('煤炭');
  }, null, { timeout: 8000 });
  await expectSlot(page, 10, '空');
  console.log('PASS UI backpack -> chest: Coal x16 in chest');

  // 5) Chest -> backpack via its per-slot button.
  await page.click('[data-work=Inspect]');
  const logRow = page.locator('article.container .slot', { hasText: '橡木' }).first();
  await logRow.locator('button', { hasText: '取到背包' }).click();
  await page.click('[data-work=Logistics]');
  await page.waitForSelector('#backpack .bp-slot:has-text("橡木")', { timeout: 8000 });
  const logBagSlot = await bagSlot(page, '橡木');
  console.log('log bag slot:', (await logBagSlot.innerText()).replace(/\n/g, ' | '));
  console.log('PASS UI chest -> backpack: Oak Wood appears in the backpack');

  // 6) Backpack -> real machine input, wait for true GT recipe output, then take it to the backpack.
  await page.fill('#bpCount', '1');
  await logBagSlot.click();
  const toMachine = page.locator('#bpToMachine');
  console.log('bpToMachine label:', await toMachine.innerText());
  await toMachine.click();
  await page.click('[data-work=Inspect]');
  await page.waitForFunction(() => {
    const card = document.querySelector('article.machine');
    return !!card && card.innerText.includes('处理进度') && !card.innerText.includes('0 / 0 ticks');
  }, null, { timeout: 10000 });
  console.log('PASS UI backpack -> machine: progress started');
  await page.locator('article.machine .slot', { hasText: '木末' }).locator('button', { hasText: '取到背包' }).waitFor({ timeout: 60000 });
  await page.locator('article.machine .slot', { hasText: '木末' }).locator('button', { hasText: '取到背包' }).click();
  await page.click('[data-work=Logistics]');
  await page.waitForSelector('#backpack .bp-slot:has-text("木末")', { timeout: 8000 });
  console.log('PASS UI machine output -> backpack: Wood Pulp appears');
  const woodPulpIcon = await page.locator('#backpack img.bp-icon').evaluateAll(imgs => {
    const hit = imgs.find(i => decodeURIComponent(i.getAttribute('src') || '').includes('/materialicons/WOOD/dust.png'));
    return hit ? (hit.complete && hit.naturalWidth === 16 ? hit.naturalWidth : 0) : 0;
  });
  console.log('Wood Pulp native icon:', woodPulpIcon ? '16x16 GTNH material icon loaded' : 'missing');
  if (woodPulpIcon !== 16) throw new Error('Wood Pulp did not resolve to its GTNH material icon');

  // 7) Backpack -> chest with the #bpToChest button (Wood Pulp).
  const pulpBagSlot = await bagSlot(page, '木末');
  await pulpBagSlot.click();
  await page.locator('#bpToChest').click();
  await page.waitForFunction(() => {
    const c = document.querySelector('article.container');
    return !!c && c.innerText.includes('木末');
  }, null, { timeout: 8000 });
  console.log('PASS UI backpack -> chest: Wood Pulp appears in chest');

  // Screenshot after the real play loop: machine output back in the chest, backpack still has one log.
  const afterShot = path.join(docs, 'gtnh-web-terminal-backpack-after-play.png');
  await page.screenshot({ path: afterShot, fullPage: true });
  console.log('screenshot:', afterShot, fs.statSync(afterShot).size, 'bytes');

  console.log('browser errors:', errors.length, JSON.stringify(errors));
  await browser.close();
  if (errors.length) process.exitCode = 1;
})().catch(err => { console.error('FAIL', err && err.stack || err); process.exit(1); });
