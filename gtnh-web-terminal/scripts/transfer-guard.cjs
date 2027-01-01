// Disposable world only. Start with gtweb backpackfixture WebTester.
'use strict';
const assert = require('node:assert/strict');
const { chromium } = require('playwright-core');
const base = process.env.GTW_URL || 'http://127.0.0.1:8766/';
const path = require('node:path');
(async () => {
  const browser = await chromium.launch({channel:'msedge',headless:true});
  try {
    const context = await browser.newContext();
    const a = await context.newPage(), b = await context.newPage();
    const slot = (p,i) => p.locator(`[data-slot="${i}"]`);
    const bag = async () => (await (await context.request.get(base + "api/v1/player/inventory")).json()).inventory;
    await a.goto(base);
    await a.fill('#playerName','WebTester'); await a.click('#offlineForm button');
    await a.click('[data-work=Logistics]'); await a.waitForSelector('#bpMain button');
    await b.goto(base); await b.click('[data-work=Logistics]'); await b.waitForSelector('#bpMain button');
    await a.uncheck('#auto'); await b.uncheck('#auto');
    assert.equal((await bag()).slots[10].count,2);
    await slot(b,10).click();
    await slot(a,10).dragTo(slot(a,9));
    await a.waitForSelector('[data-slot="9"] .bp-icon');
    const stale = b.waitForResponse(r => r.url().endsWith("/actions"));
    await slot(b,12).click(); assert.equal((await stale).status(),409);
    await b.waitForSelector('[data-slot="9"] .bp-icon');
    const inv = await bag();
    assert.equal(inv.stats.totalItems,82); assert.equal(inv.slots[9].count,2); assert.equal(inv.slots[12].count,4);
    const badTarget = await context.request.post(base + "api/v1/actions", {data:{type:"inventory.move", from:"player", fromSlot:9, to:"player", toSlot:12, expectedFrom:inv.slots[9].stamp, expectedTo:"empty"}});
    assert.equal(badTarget.status(),409); assert.deepEqual((await bag()).slots, inv.slots);
    console.log("PASS stale source / destination, no loss or wrong swap");
    await slot(a,9).click(); await a.click('[data-qty="half"]'); await slot(a,10).click();
    await a.waitForSelector('[data-slot="10"] .bp-icon');
    assert.equal((await bag()).slots[9].count,1);
    await a.fill("#filter","苹果"); assert.equal(await a.locator(".matched").count(),3);
    await a.fill("#filter","");
    await a.locator("#filter").blur();
    await a.locator("#toasts .toast").waitFor({state:"hidden"});
    for (const width of [1280, 768, 390, 320]) {
      await a.setViewportSize({width,height:844});
      assert.ok(await a.locator(".tools button").evaluateAll(buttons => buttons.every(b => b.scrollWidth <= b.clientWidth)), `quantity controls clipped at ${width}`);
      assert.ok(await a.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `overflow at ${width}`);
      if (width === 390) await a.screenshot({path:path.resolve(__dirname,"../../docs/assets/gtnh-web-terminal-mobile.png"),fullPage:true});
    }
    console.log("PASS drag, half split, search and 4 viewport widths");
  } finally { await browser.close(); }
})().catch(e => { console.error(e); process.exitCode = 1; });
