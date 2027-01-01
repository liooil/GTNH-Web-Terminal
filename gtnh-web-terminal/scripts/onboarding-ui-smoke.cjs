'use strict';
/* First-time web onboarding UI smoke: a brand-new offline player has no playerdata yet. */
const path = require('path');
const { chromium } = require(path.resolve(__dirname, '../../node_modules/playwright-core'));
const base = process.env.GTW_URL || 'http://127.0.0.1:8765/';
const edgePath = process.env.GTW_EDGE || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const playerName = process.env.GTW_NEW_PLAYER || ('UiNew' + String(Date.now()).slice(-8));
// Keep the test account in the disposable preview world; never delete files on the host.
(async () => {
  const browser = await chromium.launch({ executablePath: edgePath, headless: true, args: ['--no-sandbox'] });
  const page = await browser.newPage({ viewport: { width: 1440, height: 1120 } });
  const errors = [];
  page.on('pageerror', e => errors.push(e.message));
  page.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
  try {
    await page.goto(base, { waitUntil: 'load' });
    await page.waitForSelector('#offlineBox:not([hidden])', { timeout: 10000 });
    await page.fill('#playerName', playerName);
    await page.locator('#offlineForm button[type=submit]').click();
    await page.waitForSelector('#app:not([hidden])', { timeout: 10000 });
    await page.click('[data-work=Logistics]');
    await page.waitForSelector('#bpNotice button[data-act="bpInit"]', { timeout: 10000 });
    const notice = await page.locator('#bpNotice').innerText();
    console.log('new player:', playerName, '| notice:', notice.replace(/\n/g, ' ').slice(0, 180));
    if (!notice.includes('存档') || !notice.includes('创建空白背包')) throw new Error('missing onboarding explanation/button');
    const before = await page.evaluate(() => fetch('/api/v1/player/inventory').then(r => r.json()));
    if (before.inventory.exists) throw new Error('new-player fixture name already has playerdata: ' + playerName);
    await page.locator('#bpNotice button[data-act="bpInit"]').click();
    await page.waitForFunction(() => document.querySelector('#bpMeta').innerText.includes('0/37 格') && document.querySelector('#bpBody').hidden === false, null, { timeout: 10000 });
    const counts = await page.evaluate(() => ({ main: document.querySelectorAll('#bpMain .bp-slot').length, hot: document.querySelectorAll('#bpHotbar .bp-slot').length, armor: document.querySelectorAll('#bpArmor .bp-slot').length, meta: document.querySelector('#bpMeta').innerText }));
    console.log('after create:', JSON.stringify(counts));
    if (counts.main !== 27 || counts.hot !== 9 || counts.armor !== 4) throw new Error('unexpected empty backpack grid');
    if (!counts.meta.includes('0/37 格') || !counts.meta.includes('0 件物品')) throw new Error('new backpack not empty');
    const after = await page.evaluate(() => fetch('/api/v1/player/inventory').then(r => r.json()));
    if (!after.inventory.exists || after.inventory.source !== 'playerdata') throw new Error('initialized inventory not persisted');
    // The newly created empty backpack is not a preview: take the real chest's logs into it via UI.
    const take = page.locator('article.container .slot button', { hasText: '取到背包' }).first();
    await page.click('[data-work=Inspect]');
    await take.click();
    await page.click('[data-work=Logistics]');
    await page.waitForFunction(() => document.querySelector('#bpMeta').innerText.includes('1/37 格'), null, { timeout: 10000 });
    console.log('after take from chest:', await page.locator('#bpMeta').innerText());
    if (!(await page.locator('#backpack .bp-slot', { hasText: '橡木' }).count())) throw new Error('new backpack did not accept the chest transfer');
    await page.locator('#backpack .bp-slot', { hasText: '橡木' }).click();
    await page.locator('#bpToChest').click();
    await page.waitForFunction(() => document.querySelector('#bpMeta').innerText.includes('0/37 格') && document.querySelector('article.container')?.innerText.includes('橡木'));
    console.log('PASS new-player onboarding UI: empty GTNH playerdata created from the web and used for a real chest transfer');
    if (errors.length) throw new Error('browser errors: ' + errors.join(' | '));
    console.log('browser errors: 0');
  } finally {
    await browser.close();
  }
})().catch(err => { console.error('FAIL', err.stack || err); process.exit(1); });
