'use strict';
// No listener or external requests. Serve the repo page in an isolated Edge context.
const {before, after, test} = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const {chromium} = require('playwright-core');
const web = path.resolve(__dirname, '../src/main/resources/assets/gtnhwebterminal/web');
const origin = 'https://sync.invalid';
const key = 'gtnhwebterminal.player';
const name = 'mIxEd_09';
const player = {name, uuid:'fixture', offline:true};
const snapshot = {ready:true, revision:1, progression:true, nodes:[]};
const inventory = {uuid:player.uuid, name, exists:false};
let browser;

before(async () => { browser = await chromium.launch({channel:'msedge', headless:true}); });
after(async () => { await browser?.close(); });

async function fixture(t, authenticated = true) {
  const page = await browser.newPage({serviceWorkers:'block', viewport:{width:390, height:844}});
  const errors = [], logins = [], actions = [];
  page.setDefaultTimeout(5000);
  page.on('pageerror', e => errors.push(e.message));
  t.after(async () => { await page.close(); assert.deepEqual(errors, []); });
  await page.route('**/*', route => {
    const req = route.request(), url = new URL(req.url()), p = url.pathname;
    if (![origin,'https://other.invalid'].includes(url.origin)) return route.abort();
    const json = (data, status = 200) => route.fulfill({status, json:data});
    if (p === '/api/v1/me') return json({ok:true, authenticated, player:authenticated ? player : null});
    if (p === '/api/v1/chat') return json({ok:true, actor:player, result:{seq:0,messages:[]}});
    if (p === '/api/v1/auth/mode') return json({ok:true, onlineMode:false});
    if (p === '/api/v1/auth/offline') {
      const input = req.postDataJSON().name;
      logins.push(input);
      if (input !== name && input !== 'Next_Name') return json({ok:false,error:'rejected'}, 403);
      return json({ok:true, player:{...player,name:input}});
    }
    if (p === '/api/v1/auth/logout') return json({ok:true});
    if (p === '/api/v1/snapshot') return json(snapshot);
    if (p === '/api/v1/player/inventory') return json({inventory});
    if (p === '/api/v1/actions') {
      const {type} = req.postDataJSON();
      actions.push(type);
      const node = {id:'1',name:'Sample',status:'active',requires:[],x:0,y:0,w:24,h:24};
      const result = {
        'quest.lines':{lines:[{id:'a',name:'A',count:1}]},
        'quest.map':{nodes:[node]}, 'quest.state':{nodes:[node]}, 'quest.detail':node
      }[type];
      if (result) return json({ok:true, actor:player, result});
    }
    if (p === '/terminal3d.js') return route.fulfill({contentType:'text/javascript', body:
      'window.GTNH3D={mount:()=>({resize(){},setLayers(){},setSnapshot(){},dimensions:()=>[],getDimension:()=>0,setSelected(){},destroy(){}})}'});
    if (p === '/' || /^\/\w+\.(js|css|png)$/.test(p))
      return route.fulfill({path:path.join(web, p === '/' ? 'index.html' : p)});
    if (p !== '/favicon.ico') errors.push(p);
    return route.fulfill({status:404});
  });
  if (authenticated) {
    // Drive the real 1500 ms interval and 7500 ms timeout without wall-clock races.
    await page.clock.install({time:new Date('2026-01-01T12:00:00Z')});
    await page.clock.pauseAt(new Date('2026-01-01T12:01:00Z'));
    await page.goto(origin);
    await page.locator('#revision').filter({hasText:'#1'}).waitFor({state:'attached'});
  }
  return {page, logins, actions};
}

test('offline login remembers exact case only on success, with no implicit login', async t => {
  const {page, logins} = await fixture(t, false);
  const input = page.locator('#playerName'), enter = page.locator('#offlineForm button');
  const stored = () => page.evaluate(() => ({...localStorage}));
  await page.goto(origin);
  await input.waitFor();
  for (const [attr,value] of Object.entries({autocomplete:'off',autocorrect:'off',autocapitalize:'none'}))
    assert.equal(await input.getAttribute(attr),value);
  await input.fill(name);
  assert.deepEqual(await stored(), {});
  await enter.click();
  await page.locator('#app').waitFor();
  assert.deepEqual(await stored(), {[key]:name});
  await page.context().clearCookies();
  await page.reload(); // /me always reports no session in this fixture.
  await input.waitFor();
  assert.equal(await input.inputValue(), name);
  assert.deepEqual(logins, [name]);
  await input.fill('Rejected');
  await enter.click();
  await page.getByText(/登录失败/).waitFor();
  assert.deepEqual(await stored(), {[key]:name});
  await input.fill('bad!');
  await enter.click();
  assert.deepEqual(logins, [name,'Rejected']);
  await input.fill(name);
  await enter.click();
  await page.locator('#logout').click();
  await input.waitFor();
  assert.equal(await input.inputValue(), name);
  await page.goto('https://other.invalid');
  await input.waitFor();
  assert.equal(await input.inputValue(), '');
  await page.goto(origin);
  await input.waitFor();
  assert.equal(await input.inputValue(), name);
  await input.fill('Next_Name');
  await enter.click();
  await page.locator('#logout').click();
  await input.waitFor();
  assert.equal(await input.inputValue(), 'Next_Name');
  assert.deepEqual(await stored(), {[key]:'Next_Name'});
  await page.evaluate(() => localStorage.clear());
  await page.reload();
  await input.waitFor();
  assert.equal(await input.inputValue(), '');
  assert.deepEqual(logins,[name,'Rejected',name,'Next_Name']);
});

test('busy login preserves the name, unlocks submit and waits for an explicit retry', async t => {
  const {page, logins} = await fixture(t, false);
  const input = page.locator('#playerName'), enter = page.locator('#offlineForm button');
  const busy = '服务器正忙，请稍后重试。';
  let release;
  const held = new Promise(resolve => { release = resolve; });
  await page.route('**/api/v1/auth/offline', async route => {
    logins.push(route.request().postDataJSON().name);
    await held;
    await route.fulfill({status:503,json:{ok:false,error:busy}});
  }, {times:1});
  await page.goto(origin);
  await input.fill(name);
  await enter.click();
  assert.ok(await enter.isDisabled());
  await input.press('Enter');
  await page.evaluate(() => document.querySelector('#offlineForm').requestSubmit());
  release();
  await page.getByText('登录失败：'+busy,{exact:true}).waitFor();
  assert.ok(await enter.isEnabled());
  assert.equal(await input.inputValue(),name);
  assert.equal(await page.evaluate(k => localStorage.getItem(k),key),null);
  assert.ok(await page.locator('#app').isHidden());
  assert.deepEqual(logins,[name]);
  await enter.click();
  await page.locator('#app').waitFor();
  assert.deepEqual(logins,[name,name]);
});

test('Microsoft login stops polling a redeemed code on a busy permission check', async t => {
  const {page} = await fixture(t, false);
  const calls = [];
  await page.route('**/api/v1/auth/mode', route => route.fulfill({
    json:{ok:true,onlineMode:true,microsoftConfigured:true}
  }));
  await page.route('**/api/v1/auth/microsoft/**', route => {
    const path = new URL(route.request().url()).pathname;
    calls.push(path);
    if (path.endsWith('/start')) return route.fulfill({
      json:{ok:true,flowId:'test',interval:5,verificationUri:'https://example.invalid',userCode:'demo'}
    });
    return route.fulfill({status:503,json:{ok:false,error:'服务器正忙，请稍后重试。'}});
  });
  await page.clock.install({time:new Date('2026-01-01T12:00:00Z')});
  await page.clock.pauseAt(new Date('2026-01-01T12:01:00Z'));
  await page.goto(origin);
  await page.click('#msStart');
  await page.locator('#msFlow').waitFor();
  await page.clock.fastForward(5000);
  await page.getByText('Microsoft 登录失败：服务器正忙，请稍后重试。',{exact:true}).waitFor();
  await page.clock.fastForward(30000);
  assert.deepEqual(calls,['/api/v1/auth/microsoft/start','/api/v1/auth/microsoft/poll/test']);
  assert.ok(await page.locator('#msFlow').isHidden());
  assert.ok(await page.locator('#msStart').isEnabled());
  assert.ok(await page.locator('#app').isHidden());
});

test('invalid saved names, Microsoft identity and denied storage', async t => {
  const {page} = await fixture(t, false);
  await page.goto(origin);
  await page.evaluate(k => localStorage.setItem(k, 'bad!'), key);
  await page.reload();
  await page.locator('#playerName').waitFor();
  assert.equal(await page.inputValue('#playerName'), '');
  await page.evaluate(({key,name}) => {
    localStorage.setItem(key, name);
    showApp({name:'OnlineOnly',uuid:'fixture',offline:false});
  }, {key,name});
  assert.equal(await page.evaluate(k => localStorage.getItem(k), key), name);
  await page.addInitScript(() => Object.defineProperty(window,'localStorage',{
    get() { throw new DOMException('disabled','SecurityError'); }
  }));
  await page.reload();
  await page.fill('#playerName', name);
  await page.click('#offlineForm button');
  await page.click('#logout');
  await page.locator('#playerName').waitFor();
  assert.equal(await page.inputValue('#playerName'), '');
});

// Hold reads until explicitly resolved or their actual AbortSignal fires.
async function controlledReads(page) {
  await page.evaluate(() => {
    const original = window.fetch, schedule = window.setTimeout, clear = window.clearTimeout;
    window.pending = new Set();
    window.timers = new Set();
    window.readCount = 0;
    window.setTimeout = (fn, ms, ...args) => {
      const id = schedule(fn, ms, ...args);
      if (ms === 7500) timers.add(id);
      return id;
    };
    window.clearTimeout = id => { timers.delete(id); clear(id); };
    window.fetch = (url, opts) => {
      if (!['/api/v1/snapshot','/api/v1/player/inventory'].includes(url)) return original(url, opts);
      readCount++;
      const {signal} = opts;
      return new Promise((resolve, reject) => {
        signal.throwIfAborted();
        const read = {url, signal, resolve, reject};
        pending.add(read);
        signal.addEventListener('abort', () => {
          pending.delete(read);
          reject(signal.reason);
        }, {once:true});
      });
    };
    window.respond = (suffix, response) => {
      const read = [...pending].find(r => r.url.endsWith(suffix));
      pending.delete(read);
      if (response instanceof Error) read.reject(response);
      else read.resolve(response);
    };
    window.succeed = revision => {
      respond('snapshot', Response.json({...state.snapshot, revision}));
      respond('inventory', Response.json({inventory:{...state.inventory, name:'Bag'+revision}}));
    };
    window.metrics = () => [pending.size, timers.size, !!state.read];
    window.visibility = hidden => {
      Object.defineProperty(document,'hidden',{configurable:true,value:hidden});
      document.dispatchEvent(new Event('visibilitychange'));
    };
  });
}

const clean = [0,0,false];

test('repeated partial failures release the other request, retain both panels and retry', async t => {
  const {page} = await fixture(t);
  await controlledReads(page);
  for (let i = 0; i < 3; i++) {
    const result = await page.evaluate(async () => {
      const attempt = sync();
      respond('snapshot', new TypeError('Failed to fetch'));
      return [await attempt, metrics(), state.snapshot.revision, state.inventory.name, locked(), $('#connection').textContent];
    });
    assert.deepEqual(result,[false,clean,1,name,true,'未同步']);
  }
  assert.match(await page.textContent('#warning'), /Failed to fetch/);
  assert.deepEqual(await page.evaluate(async () => {
    const attempt = sync();
    respond('inventory', new Response('{'));
    await attempt;
    return metrics();
  }),clean);
  assert.deepEqual(await page.evaluate(async () => {
    const attempt = sync();
    respond('snapshot', Response.json({...state.snapshot,revision:2}));
    respond('inventory', Response.json({ok:false,error:'busy'},{status:503}));
    await attempt;
    return [metrics(),state.snapshot.revision,state.inventory.name,locked()];
  }),[clean,1,name,true]);
  await page.clock.runFor(1500);
  await page.evaluate(() => succeed(3));
  assert.deepEqual(await page.evaluate(() =>
    [metrics(), state.snapshot.revision, state.inventory.name, locked(), $('#warning').hidden]),[clean,3,'Bag3',false,true]);
});

test('old finally cannot cancel the replacement, the current 7500 ms timeout cancels both', async t => {
  const {page} = await fixture(t);
  await controlledReads(page);
  const result = await page.evaluate(async () => {
    const old = sync();
    const next = sync();
    const current = state.read;
    const superseded = await old;
    const during = [metrics(), current === state.read, current.signal.aborted, state.error];
    succeed(4);
    return [superseded,await next,during,metrics(),state.snapshot.revision,state.inventory.name];
  });
  assert.deepEqual(result,[false,true,[[2,1,true],true,false,''],clean,4,'Bag4']);
  await page.evaluate(() => $('#refresh').click());
  await page.clock.runFor(7499);
  assert.deepEqual(await page.evaluate(() => [metrics(), readCount]),[[2,1,true],6]);
  await page.clock.runFor(1);
  assert.deepEqual(await page.evaluate(() => [metrics(), locked()]),[clean,true]);
  assert.match(await page.textContent('#warning'),/连接超时/);
});

test('automatic polling stops on hide or uncheck, manual refresh works, pagehide clears reads', async t => {
  const {page} = await fixture(t);
  await controlledReads(page);
  await page.clock.runFor(1500);
  await page.evaluate(() => visibility(true));
  await page.clock.runFor(3000);
  assert.deepEqual(await page.evaluate(() => [metrics(),readCount]),[clean,2]);
  await page.evaluate(() => visibility(false));
  assert.deepEqual(await page.evaluate(() => metrics()),[2,1,true]);
  await page.evaluate(() => $('#auto').click());
  await page.clock.runFor(3000);
  assert.deepEqual(await page.evaluate(() => [metrics(),readCount]),[clean,4]);
  await page.evaluate(() => { $('#refresh').click(); succeed(5); });
  assert.deepEqual(await page.evaluate(() => [metrics(),state.snapshot.revision,$('#connection').textContent]),
    [clean,5,'手动同步']);
  await page.evaluate(() => { $('#auto').click(); window.dispatchEvent(new Event('pagehide')); });
  assert.deepEqual(await page.evaluate(() => [metrics(),readCount,state.error]),[clean,8,'']);
});

test('hiding during a write follow-up preserves the minimum revision check', async t => {
  const {page} = await fixture(t);
  await controlledReads(page);
  await page.clock.runFor(1500);
  await page.evaluate(() => {
    window.followUp = sync(7);
    visibility(true);
    succeed(6);
  });
  await page.clock.runFor(120);
  assert.deepEqual(await page.evaluate(() => [metrics(),state.snapshot.revision]),[[1,1,true],1]);
  assert.deepEqual(await page.evaluate(async () => {
    respond('snapshot',Response.json({...state.snapshot,revision:7}));
    return [await followUp,metrics(),state.snapshot.revision,state.inventory.name];
  }),[true,clean,7,'Bag6']);
});

test('401, identity mismatch and logout release reads and return to the gate', async t => {
  const {page} = await fixture(t);
  await controlledReads(page);
  assert.deepEqual(await page.evaluate(async () => {
    const attempt = sync();
    respond('snapshot', Response.json({ok:false},{status:401}));
    await attempt;
    return [metrics(),state.player,state.snapshot,$('#gate').hidden,$('#playerName').value];
  }),[clean,null,null,false,name]);
  assert.match(await page.textContent('#authError'),/过期/);
  await page.evaluate(({player,snapshot}) => {
    showApp(player);
    respond('snapshot',Response.json(snapshot));
    respond('inventory',Response.json({inventory:{uuid:'other'}}));
  },{player,snapshot});
  assert.deepEqual(await page.evaluate(() => [metrics(),state.player,state.inventory]),[clean,null,null]);
  assert.match(await page.textContent('#authError'),/身份已改变/);
  await page.evaluate(async player => { showApp(player); await logout(); },player);
  assert.deepEqual(await page.evaluate(() => [metrics(),state.player]),[clean,null]);
});

test('a failed write is never replayed, quest state/detail polling stays independent', async t => {
  const {page,actions} = await fixture(t);
  await page.evaluate(async () => {
    const original = window.fetch;
    window.writes = 0;
    window.fetch = (url, opts) => {
      if (url.endsWith('/actions') && JSON.parse(opts.body).type === 'plot.claim') {
        writes++;
        return Promise.reject(new TypeError('Failed to fetch'));
      }
      return original(url, opts);
    };
    await perform({type:'plot.claim'});
    $('[data-work="Quests"]').click();
  });
  await page.locator('#questAtlas aside h2').waitFor();
  const first = ['quest.lines','quest.map','quest.state','quest.detail'];
  assert.deepEqual(actions,first);
  const detail = page.waitForResponse(r => r.url().endsWith('/actions') && r.request().postDataJSON().type === 'quest.detail');
  await page.clock.runFor(1800);
  await detail;
  await page.evaluate(() => $('#questAtlas [data-close]').click());
  await page.clock.runFor(4000);
  assert.deepEqual(actions,[...first,'quest.state','quest.detail']);
  assert.equal(await page.evaluate(() => writes),1);
});
