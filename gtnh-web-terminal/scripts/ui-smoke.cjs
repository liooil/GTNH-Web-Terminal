'use strict';
/*
 * Browser smoke for the GTNH Web Terminal: offline-mode player login, live gtidle-3d view,
 * 3D camera interactions, real chest->macerator feed, pause/resume, and screenshots.
 * Run from the repo root (needs window.GTNH3D / WebGL2 in the browser):
 *   node gtnh-web-terminal/scripts/ui-smoke.cjs
 * Environment: GTW_URL (default http://127.0.0.1:8765/), GTW_PLAYER (default WebTester),
 *              GTW_EDGE (path to Edge/Chromium executable).
 */
const path = require('path');
const fs = require('fs');
let chromium;
try { ({ chromium } = require('playwright-core')); }
catch (e) { ({ chromium } = require(path.resolve(__dirname, '../../node_modules/playwright-core'))); }

const base = process.env.GTW_URL || 'http://127.0.0.1:8765/';
const playerName = process.env.GTW_PLAYER || 'WebTester';
const edgePath = process.env.GTW_EDGE || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const docs = path.resolve(__dirname, '../../docs/assets');

async function labelBox(page) {
  return page.locator('#view3d-labels .view3d-label', { hasText: '基础研磨机' }).first().boundingBox();
}

(async () => {
  const browser = await chromium.launch({ executablePath: edgePath, headless: true, args: ['--no-sandbox'] });
  const context = await browser.newContext({ viewport: { width: 1440, height: 1120 }, deviceScaleFactor: 1 });
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push('pageerror: ' + e.message));
  page.on('console', msg => { if (msg.type() === 'error') errors.push('console: ' + msg.text()); });

  await page.goto(base, { waitUntil: 'load' });
  console.log('title:', await page.title());
  await page.waitForSelector('#offlineBox:not([hidden])', { timeout: 10000 });
  const loggedOutHeader = (await page.locator('header').innerText()).replace(/\n/g, ' | ');
  if (loggedOutHeader.includes('已登录') || loggedOutHeader.includes('退出')) throw new Error('Logged-out header still shows the signed-in bar: ' + loggedOutHeader);
  if (await page.evaluate(() => document.documentElement.innerHTML.includes('authToken'))) throw new Error('Page still mentions authToken');
  console.log('logged-out header:', loggedOutHeader);
  await page.fill('#playerName', playerName);
  await page.locator('#offlineForm button[type=submit]').click();
  await page.waitForSelector('#app:not([hidden])', { timeout: 10000 });
  await page.waitForSelector('article.machine', { state:'attached', timeout: 10000 });
  await page.click('[data-work=Factory]');
  console.log('signed in as:', await page.locator('#whoName').innerText(), '|', (await page.locator('#whoBadges').innerText()).replace(/\n/g, ' '));

  await page.waitForSelector('#map:not([hidden])');
  await page.waitForFunction(() => !!window.GTNH3D
    && document.querySelector('#view3d-empty').hidden
    && document.querySelectorAll('#view3d-labels .view3d-label').length >= 2, null, { timeout: 15000 });
  await page.waitForTimeout(500);
  const labels = await page.locator('#view3d-labels .view3d-label').allInnerTexts();
  console.log('3D labels:', JSON.stringify(labels), '| meta:', await page.locator('#view3d-meta').innerText());
  const canvasInfo = await page.evaluate(() => {
    const c = document.querySelector('#factory3d-canvas');
    return { w: c.width, h: c.height, clientW: c.clientWidth, clientH: c.clientHeight, gl2: !!c.getContext('webgl2') };
  });
  console.log('3D canvas:', JSON.stringify(canvasInfo));
  if (!canvasInfo.gl2 || canvasInfo.w < 10 || canvasInfo.h < 100) throw new Error('3D canvas did not initialize WebGL2');
  if (!labels.includes('基础研磨机') || !labels.includes('箱子')) throw new Error('Expected 3D labels missing');
  await page.waitForFunction(() => document.querySelectorAll('#view3d-labels .view3d-label.selected').length === 1, null, { timeout: 5000 });
  console.log('3D selection wired to machine card:', await page.locator('article.machine.selected').count() === 1);

  const viewPath = path.join(docs, 'gtnh-web-terminal-3d-view.png');
  await page.locator('#factory3d').screenshot({ path: viewPath });
  console.log('screenshot:', viewPath, fs.statSync(viewPath).size, 'bytes');
  const firstPath = path.join(docs, 'gtnh-web-terminal-first-slice.png');
  await page.screenshot({ path: firstPath, fullPage: true });
  console.log('screenshot:', firstPath, fs.statSync(firstPath).size, 'bytes');

  // Zoom button, drag pan, wheel zoom, and Recenter all operate on the embedded gtidle-3d camera.
  const box0 = await labelBox(page);
  await page.locator('#zoomIn3d').click();
  await page.waitForTimeout(250);
  const box1 = await labelBox(page);
  if (!box0 || !box1 || Math.hypot(box1.x - box0.x, box1.y - box0.y) < 2) throw new Error('3D zoom button did not change the projected camera');
  await page.locator('#recenter3d').click();
  await page.waitForTimeout(200);
  const stage = await page.locator('#factory3d-canvas').boundingBox();
  if (!stage) throw new Error('No stage box');
  const startX = stage.x + 160, startY = stage.y + 180;
  await page.mouse.move(startX, startY);
  await page.mouse.down();
  await page.mouse.move(startX + 100, startY + 30, { steps: 8 });
  await page.mouse.up();
  await page.waitForTimeout(200);
  const box2 = await labelBox(page);
  if (!box2 || Math.hypot(box2.x - box1.x, box2.y - box1.y) < 20) throw new Error('3D drag pan did not move the camera');
  await page.locator('#recenter3d').click();
  await page.waitForTimeout(200);
  const box3 = await labelBox(page);
  await page.mouse.move(startX, startY);
  await page.mouse.wheel(0, -300);
  await page.waitForTimeout(250);
  const box4 = await labelBox(page);
  if (!box4 || Math.hypot(box4.x - box3.x, box4.y - box3.y) < 2) throw new Error('3D wheel zoom did not move the camera');
  await page.locator('#recenter3d').click();
  await page.waitForTimeout(200);
  console.log('3D zoom / drag pan / wheel zoom / recenter OK');

  // Real action path: click the chest slot button in the HTML card, driven by the live GTNH server.
  await page.click('[data-work=Inspect]');
  const chestCard = page.locator('article.container').first();
  console.log('fixture chest cards:', await chestCard.count());
  const logRow = chestCard.locator('.slot', { hasText: '橡木' }).first();
  console.log('UI log row:', (await logRow.innerText()).replace(/\n/g, ' | '));
  await logRow.locator('button', { hasText: '送入 基础研磨机' }).click();
  await page.waitForFunction(() => {
    const card = document.querySelector('article.machine');
    return !!card && card.innerText.includes('处理进度') && !card.innerText.includes('0 / 0 ticks');
  }, null, { timeout: 10000 });
  console.log('UI feed action accepted; progress:', (await page.locator('article.machine .meter').nth(1).innerText()).replace(/\n/g, ' | '));
  await page.waitForTimeout(2000);
  const running3d = path.join(docs, 'gtnh-web-terminal-3d-running.png');
  await page.click('[data-work=Factory]');
  await page.locator('#factory3d').screenshot({ path: running3d });
  console.log('screenshot:', running3d, fs.statSync(running3d).size, 'bytes');
  const progressPath = path.join(docs, 'gtnh-web-terminal-macerator-running.png');
  await page.click('[data-work=Inspect]');
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.screenshot({ path: progressPath, fullPage: true });
  console.log('screenshot:', progressPath, fs.statSync(progressPath).size, 'bytes');

  const toggle = page.locator('article.machine button[data-act="setWorking"]').first();
  console.log('toggle before:', await toggle.innerText());
  await toggle.click();
  await page.waitForFunction(() => {
    const b = document.querySelector('article.machine button[data-act="setWorking"]');
    return !!b && b.textContent.includes('恢复工作');
  }, null, { timeout: 8000 });
  console.log('UI pause accepted');
  await page.locator('article.machine button[data-act="setWorking"]').first().click();
  await page.waitForFunction(() => {
    const b = document.querySelector('article.machine button[data-act="setWorking"]');
    return !!b && b.textContent.includes('暂停工作');
  }, null, { timeout: 8000 });
  console.log('UI resume accepted');

  // Logging out clears the old 3D meshes/labels; signing back in must rebuild them with the same handle.
  await page.locator('#logout').click();
  await page.waitForSelector('#gate:not([hidden])');
  await page.waitForSelector('#offlineBox:not([hidden])');
  const afterLogoutLabels = await page.locator('#view3d-labels .view3d-label').count();
  if (afterLogoutLabels !== 0) throw new Error('3D labels remained visible after logout');
  await page.fill('#playerName', playerName);
  await page.locator('#offlineForm button[type=submit]').click();
  await page.waitForSelector('#app:not([hidden])', { timeout: 10000 });
  await page.waitForSelector('#map:not([hidden])');
  await page.waitForFunction(() => document.querySelectorAll('#view3d-labels .view3d-label').length >= 2, null, { timeout: 15000 });
  console.log('logout then login rebuilt 3D labels:', await page.locator('#view3d-labels .view3d-label').count());
  console.log('browser errors:', errors.length, JSON.stringify(errors));
  await browser.close();
  if (errors.length) process.exitCode = 1;
})().catch(err => { console.error('FAIL', err && err.stack || err); process.exit(1); });
