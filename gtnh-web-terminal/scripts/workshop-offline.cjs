'use strict';
// Headless, no HTTP listener. Every request including the document is fulfilled in memory.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const web = path.resolve(__dirname, '../src/main/resources/assets/gtnhwebterminal/web');
const assets = process.env.GTWEB_MC_ASSETS;
const index = assets && JSON.parse(fs.readFileSync(path.join(assets, 'indexes/1.7.10.json'))).objects;
const origin = 'https://workshop.invalid';
const player = {uuid:'local', name:'Local'};
const inventory = {uuid:player.uuid, exists:true, heldSlot:0,
  stats:{usedSlots:0,capacity:36,totalItems:0}, slots:[{index:0,section:'hotbar',stamp:'empty',count:0}]};
const platform = {dim:0, cx:-1, cz:0, floor:'grass', roof:false, lighting:'torch', torches:[]};
const snapshot = {ready:true, revision:1, progression:true, claimed:true, platforms:[platform],
  claims:[{cx:-1,cz:0,active:true,built:true,requested:true,stamp:'one'}],starterAvailable:false,
  platformSites:[{cx:-1,cz:0,upgrade:true,stamp:'one'},{cx:0,cz:0,upgrade:false,stamp:'two'}], nodes:[]};

async function main() {
  const browser = await chromium.launch({channel:'msedge',headless:true,args:['--enable-unsafe-swiftshader']});
  const page = await browser.newPage({viewport:{width:1440,height:960},serviceWorkers:'block'});
  const actions = [], errors = [], sounds = [];
  const $ = s => page.locator(s);
  page.setDefaultTimeout(10000);
  page.on('pageerror', error => { errors.push(error.message); console.error(error); });
  await page.addInitScript(() => {
    window.samples = [];
    const start = AudioBufferSourceNode.prototype.start;
    AudioBufferSourceNode.prototype.start = function (...args) {
      window.samples.push(this.buffer.duration);
      return start.apply(this, args);
    };
  });
  let task, ticks;
  const planks = {item:'minecraft:planks',key:'minecraft:planks@0',count:4,label:'橡木木板',meta:0};
  let logs, made, issued, nonce = 0, failExecute = false, failSync = false;
  const ranch={revision:0,bound:false};
  const wildPig={species:'PIG',id:1,age:0,origin:'野外发现',hp:10};
  const herd={alarm:0,recovery:0};
  await page.route('**/*', async route => {
    const url = new URL(route.request().url()), p = url.pathname;
    const asset = url.searchParams.get('path');
    const json = data => route.fulfill({json:data});
    if (url.origin !== origin) return route.abort();
    if (p === '/api/v1/me') return json({ok:true,authenticated:true,player});
    if (p === '/api/v1/chat') return json({ok:true,actor:player,result:{seq:0,messages:[]}});
    if (p === '/api/v1/snapshot') return json(snapshot);
    if (p === '/api/v1/player/inventory/init') {
      assert.equal(route.request().headers()['x-gtweb-player'],player.uuid);
      inventory.exists=true;
      return json({inventory:{...inventory,created:true}});
    }
    if (p === '/api/v1/player/inventory') {
      if (failSync) {
        failSync = false;
        return route.fulfill({status:503,json:{ok:false,error:'背包读取失败'}});
      }
      return json({inventory});
    }
    if (p === '/api/v1/artwork/texture') return route.fulfill({status:404});
    if (p === '/api/v1/artwork/sound') {
      if (!index) return route.fulfill({status:404});
      const {hash,size} = index['minecraft/sounds/' + asset];
      const body = fs.readFileSync(path.join(assets,'objects',hash.slice(0,2),hash));
      assert.equal(body.length,size);
      assert.equal(crypto.createHash('sha1').update(body).digest('hex'),hash);
      assert(body.subarray(0,4).equals(Buffer.from('OggS')) && body.includes('vorbis'));
      sounds.push(asset);
      return route.fulfill({body, contentType:'audio/ogg'});
    }
    if (p === '/api/v1/actions') {
      const a = route.request().postDataJSON();
      actions.push(a);
      if (a.type === 'plot.claim') {
        assert.equal(route.request().headers()['x-gtweb-player'],player.uuid);
        assert(inventory.exists);
        Object.assign(snapshot,{claimed:true,starterAvailable:false,platforms:[platform],plotOffers:[],
          claims:[{cx:-1,cz:0,active:true,requested:true,built:true,stamp:'new'}]});
        return json({result:{claimed:true,cx:-1,cz:0}});
      }
      if (a.type === 'plot.pause' || a.type === 'plot.resume') {
        const active = a.type === 'plot.resume';
        Object.assign(snapshot.claims[0], {active,requested:active,stamp:active?'three':'two'});
        return json({result:{cx:-1,cz:0}});
      }
      if (a.type.startsWith('ranch.')) {
        if (a.type!=='ranch.status') {
          assert.equal(a.revision,ranch.revision);
          assert.equal(a.stamp,snapshot.claims[0].stamp);
          ranch.revision++;
        }
        if (a.type==='ranch.settle') Object.assign(ranch,{bound:true,cx:-1,cz:0,pen:false,ticks:20,
          readyAt:0,herds:[null,null,null,null],animals:[],note:'循迹发现野群'});
        if(a.type==='ranch.settle')Object.assign(ranch,{crops:[{key:'CARROT',label:'胡萝卜',plant:'minecraft:carrot@0',seconds:120,root:true}],
          garden:{beds:Array(6).fill(null),revisit:{},light:12,water:2,note:'田埂'}});
        if(a.type==='ranch.settle')ranch.expedition={site:-1,load:0,ready:0,routes:[{id:0,label:'古树坡',clue:'林地',seconds:40,tool:'axe',known:false}]};
        const e=ranch.expedition;
        if(a.type==='ranch.trail.depart')Object.assign(e,{site:0,scouting:true,load:0});
        if(a.type==='ranch.trail.enter'){e.scouting=false;Object.assign(e.routes[0],{known:true,left:10,plants:2});}
        if(a.type==='ranch.trail.bundle'){assert.equal(a.expectedFrom,'hatchet');e.routes[0].left-=4;e.load=4;}
        if(a.type==='ranch.trail.return')e.site=-1;
        if(a.type==='ranch.garden.survey'){assert.equal(a.crop,'CARROT');ranch.garden.trip=a.crop;ranch.garden.returnAt=20;}
        if(a.type==='ranch.garden.gather'){ranch.garden.trip=null;inventory.slots.push({index:7,item:'minecraft:carrot',count:1,stamp:'fresh',food:true,label:'胡萝卜'});}
        if (a.type==='ranch.scout') {ranch.herds[0]=herd;ranch.animals=[wildPig];}
        if (a.type==='ranch.track') Object.assign(ranch,{target:1,distance:0,trust:0,fright:2});
        if (a.type==='ranch.strike') {
          assert.equal(a.expectedFrom,'empty');assert.equal(a.slot,0);
          wildPig.hp=9;
        }
        if (a.type==='ranch.leave') ranch.target=0;
        if (a.type==='ranch.butcher') ranch.animals=[];
        return json({result:ranch});
      }
      if (a.type === 'platform.quote') return json({result:{cost:a.upgrade ? {clearGlass:256} : {[a.floor]:256,fence:60,torch:17},
        missing:{}, capacity:187, enabled:true}});
      const region = {number:1,revision:0,biome:'平原河岸',exposed:0,outcrops:[],depth:0,
        down:'石头',along:{},surface:{clay:12,reeds:8}};
      if (a.type === 'mine.list') return json({result:{latest:1,records:[region]}});
      if (a.type === 'mine.read') return json({result:region});
      if (a.type === 'mine.stop') return json({result:{active:false}});
      if (a.type === 'mine.start') { task = a.resource; ticks = 0; }
      if (a.type === 'mine.heartbeat') ticks += 4;
      if (a.type.startsWith('mine.')) return json({result:{active:true,resource:task,id:'lease',progress:ticks%12,
        progressMax:12,completed:Math.floor(ticks/12),collected:Math.floor(ticks/12)*(task === 'clay' ? 4 : 1)}});
      if (a.type.startsWith('hunt.') && a.type!=='hunt.eat') {
        const h=inventory.hunt;
        assert.equal(a.token,h.token);
        if(a.type==='hunt.start'){
          assert.equal(a.route,1);
          Object.assign(h,{state:'scout',miningLocked:true,distance:3,intent:'拉弓',potential:'箭、骨头'});
        }else if(a.type==='hunt.arm'){
          assert.equal(a.weapon,6);assert.equal(a.weaponStamp,'spear');
          Object.assign(h,{weapon:6,damage:4,reach:2});
        }else if(a.type==='hunt.engage')h.state='fighting';
        else if(a.type==='hunt.close')Object.assign(h,{distance:2,intent:'放箭',turn:1});
        else if(a.type==='hunt.attack')Object.assign(h,{state:'victory',miningLocked:false,pendingLoot:true,note:'腾出背包'});
        else if(a.type==='hunt.collect')Object.assign(h,{pendingLoot:false,note:'已入包 · 骨头 ×1'});
        else throw Error(a.type);
        h.token+='x';
        return json({result:{state:h.state}});
      }
      if (a.type==='craft.menu') return json({result:{heat:[],dishes:[{key:'minecraft:bowl@0',label:'碗'}]}});
      if (a.key === planks.key && a.type === 'craft.plan') {
        const runs = a.count, perRun = planks.count, output = {...planks,count:runs*perRun};
        assert.ok(Number.isInteger(runs) && runs>=1 && runs<=64);
        const ready = logs.count >= runs, missing = ready ? [] : [{...logs,count:runs-logs.count}];
        issued = ready ? {runs,stamp:'plan-'+(++nonce)} : null;
        return json({result:{ready,bench:true,missing,planStamp:issued?.stamp,runs,perRun,output,
          steps:[{depth:0,times:runs,width:1,station:'随身',inputs:[{...logs,count:1}],output}]}});
      }
      if (a.key === planks.key && a.type === 'craft.execute') {
        assert.equal(a.count,2);
        assert.ok(issued && a.planStamp === issued.stamp && issued.runs===a.count && logs.count >= a.count);
        issued = null;
        if (failExecute) {
          failExecute = false;
          return route.fulfill({status:504,json:{ok:false,error:'Server action not confirmed'}});
        }
        logs.count -= a.count;
        logs.stamp = 'logs-'+logs.count;
        const output = {...planks,count:planks.count*a.count};
        made.count += output.count;
        made.stamp = 'made-'+made.count;
        return json({result:{executed:true,output,runs:a.count,perRun:planks.count,minRevision:++snapshot.revision}});
      }
      if (a.type==='craft.plan') return json({result:{output:{label:'碗'},steps:[{station:'工坊',inputs:[{label:'木板'}],output:{label:'碗'},times:1}],planStamp:'checked',ready:true}});
      if (a.type==='craft.execute') {assert.equal(a.planStamp,'checked');return json({result:{executed:true}});}
      if (a.type==='hunt.eat') {assert.equal(a.stamp,'fresh');assert.equal(a.slot,7);inventory.slots.pop();return json({result:{}});}
      if (a.type === 'craft.search') {
        const choices = [planks,{item:'minecraft:wooden_pickaxe',key:'minecraft:wooden_pickaxe@0',count:1,label:'木镐',meta:0},
          ...Array.from({length:23}, (_,i) => ({item:'fixture:part',key:'fixture:part@'+i,count:1,label:'零件'+i,meta:i}))];
        const matches = choices.filter(item => item.label.includes(a.query));
        const items = matches.slice(a.offset,a.offset+24), nextOffset = a.offset + items.length;
        return json({result:{items,nextOffset,more:nextOffset < matches.length,bench:true}});
      }
      if (a.type === 'build.quote') return json({result:{...a,materials:[],canBuild:false}});
    }
    if (p === '/' || /^\/\w+\.(css|html|js|png)$/.test(p)) return route.fulfill({path:path.join(web,p === '/'?'index.html':p)});
    if (p !== '/favicon.ico') errors.push(p);
    return route.fulfill({status:404});
  });
  async function checkGarden(mobile){
    inventory.slots.push({index:4,count:1,item:'minecraft:wooden_axe',stamp:'hatchet',label:'木斧'});
    logs = {index:2,section:'hotbar',item:'minecraft:log',label:'原木',count:4,stamp:'logs-4',meta:0};
    made = {...planks,index:3,section:'hotbar',count:0,stamp:'empty'};
    inventory.slots.push(logs,made);
    await $('#auto').uncheck();
    await $('#refresh').click();
    await page.waitForFunction(()=>state.inventory.slots.some(s=>s.stamp==='logs-4') && !state.read);
    await $('[data-work=Craft]').click();
    await $('.craft-next:enabled').waitFor();
    assert.equal(await $('.craft-results').textContent(),'全部可合成物品 · 第 1 页');
    assert.equal(await $('.craft-choice').count(),24);
    await $('.craft-next').click();
    await $('.craft-prev:enabled').waitFor();
    assert.equal(await $('.craft-results').textContent(),'全部可合成物品 · 第 2 页');
    assert.equal(await $('.craft-choice').count(),1);
    await $('.craft-prev').click();
    await $('.craft-next:enabled').waitFor();
    await $('.craft-search input').fill('木镐');
    await $('.craft-search button[type=submit]').click();
    await $('.craft-choice').first().waitFor();
    assert.equal(await $('.craft-results').textContent(),'搜索结果 · 第 1 页');
    assert.equal(await $('.craft-choice').count(),1);
    assert.equal(await $('.craft-starters').count(),0);
    assert.equal(await $('.craft-search button').count(),1);
    await $('.craft-search input').fill('');
    await $('.craft-next:enabled').waitFor();
    assert.equal(await $('.craft-results').textContent(),'全部可合成物品 · 第 1 页');
    assert.equal(await $('.craft-choice').count(),24);
    assert.equal(actions.filter(x=>x.type==='craft.search').at(-1).query,'');
    await $('.craft-choice').first().click();
    await $('.craft-execute:enabled').waitFor();
    assert.match(await $('.craft-controls label').textContent(),/合成次数/);
    assert.doesNotMatch(await $('body').textContent(),/至少新增/);
    const runs = $('.craft-controls input');
    await runs.fill('65');
    await $('.craft-status').filter({hasText:'合成次数须为'}).waitFor();
    assert.ok(await $('.craft-execute').isDisabled());
    await runs.fill('5');
    await $('.craft-missing').waitFor();
    assert.match(await $('.craft-missing').textContent(),/原木×1/);
    assert.ok(await $('.craft-execute').isDisabled());
    const start = actions.length;
    const batches = () => actions.slice(start).filter(x=>x.key===planks.key);
    await runs.fill('2');
    for (let batch=1;batch<=2;batch++) {
      await $('.craft-status').filter({hasText:'预计新增 橡木木板 ×8 · 2 次，每次 ×4'}).waitFor();
      await $('.craft-execute:enabled').click();
      await page.waitForFunction(n=>state.inventory.slots.some(s=>s.stamp==='made-'+8*n),batch);
      assert.equal(logs.count,4-2*batch);
      assert.equal(made.count,8*batch);
      if (batch===1) {
        await $('.craft-execute:enabled').waitFor();
        assert.equal(await runs.inputValue(),'2');
        assert.equal(await $('.craft-plan .craft-step').count(),1);
        assert.match(await $('.craft-plan .craft-step').textContent(),/2 次/);
      }
    }
    await $('.craft-missing').waitFor();
    assert.match(await $('.craft-missing').textContent(),/原木×2/);
    assert.ok(await $('.craft-execute').isDisabled());
    assert.deepEqual(batches().map(x=>x.type),['craft.plan','craft.execute','craft.plan','craft.execute','craft.plan']);
    assert.ok(batches().every(x=>x.count===2));
    assert.notEqual(batches()[1].planStamp,batches()[3].planStamp);

    // A lost response and a failed inventory read must both leave the spent plan disabled.
    logs.count=2; logs.stamp='logs-2';
    await $('#refresh').click();
    await page.waitForFunction(()=>state.inventory.slots.some(s=>s.stamp==='logs-2') && !state.read);
    await $('.craft-refresh').click();
    await $('.craft-execute:enabled').waitFor();
    failExecute=!mobile; failSync=mobile;
    await $('.craft-execute').click();
    await $('.craft-status').filter({hasText:mobile?'背包同步失败':'结果未确认'}).waitFor();
    await page.waitForFunction(()=>!state.read);
    await $('#refresh').click();
    await page.waitForFunction(()=>!state.read && !state.error);
    assert.ok(await $('.craft-execute').isDisabled());
    assert.deepEqual(batches().slice(5).map(x=>x.type),['craft.plan','craft.execute']);
    inventory.slots.splice(-2);
    await $('#auto').check();
    await $('[data-work=Garden]').click();
    await $('[data-g=trail]').click();
    await $('[data-g=depart]').click();
    await $('[data-g=enter]').click();
    await $('[data-g=bundle]').click();
    await page.waitForFunction(()=>document.querySelector('#workGarden').innerText.includes('4 / 16'));
    assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    await $('[data-g=return]').click();
    await $('[data-g=farm]').click();
    await $('[data-g=survey]').click();
    await $('[data-g=gather]').click();
    await $('[data-g=survey]').waitFor();
    assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    await $('[data-g=kitchen]').click();
    await $('[data-g=plan]').click();
    await $('[data-g=cook]').click();
    await page.waitForFunction(()=>document.querySelector('#workGarden').innerText.includes('制作完成'));
    assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    if(mobile){
      await $('[data-g=table]').click();
      await $('[data-g=eat]').click();
      await page.waitForFunction(()=>document.querySelector('#workGarden').innerText.includes('已吃一份'));
    }else inventory.slots.pop();
    inventory.slots.pop();
  }
  try {
    await page.goto(origin);
    await page.waitForFunction(() => state.view3d && !document.querySelector('#view3d-empty').offsetWidth);
    const pageIs = async key => {
      assert.equal(await $('#app > nav#workTabs [aria-pressed=true]').getAttribute('data-work'),key);
      assert.equal(await $('#map').isVisible(),key==='Factory');
      assert.equal(await $('#dock').isVisible(),key!=='Factory');
      assert.equal(await $('#plotBadge').isVisible(),key==='Platform');
      assert.ok(await page.evaluate(()=>['body','#workTabs','#studio','#dockBody'].every(s=>{
        const el=document.querySelector(s);return el.scrollWidth<=el.clientWidth+1;
      })), 'horizontal overflow in '+key);
    };
    await pageIs('Factory');
    await page.evaluate(()=>{window.firstView=state.view3d;});
    const view=$('#factory3d-canvas');
    await view.hover({position:{x:300,y:110}});
    assert.equal(await view.getAttribute('title'),null);
    assert.equal(await view.getAttribute('aria-describedby'),'view3d-meta');
    assert.equal(await view.getAttribute('aria-label'),'GTNH 工厂 3D 视图');
    assert.equal(await view.getAttribute('tabindex'),'0');
    assert.equal(await $('#roof3d[title],#zoom3d[title],#recenter3d[title]').count(),0);
    const camera=()=>page.evaluate(()=>[...state.view3d.renderer.center,state.view3d.renderer.zoom]);
    await view.focus();
    await page.keyboard.press('Home');
    const originCamera=await camera();
    await page.keyboard.press('ArrowRight');
    assert.notDeepEqual((await camera()).slice(0,2),originCamera.slice(0,2));
    await page.keyboard.press('-');
    assert.ok((await camera())[2]<originCamera[2]);
    await page.keyboard.press('+');
    assert.ok(Math.abs((await camera())[2]-originCamera[2])<1e-6);
    await page.keyboard.press('Home');
    assert.deepEqual(await camera(),originCamera);
    assert.ok(await view.evaluate(el=>el===document.activeElement && !el.closest('[title]')));
    await $('#zoomIn3d').click();
    const zoom = await $('#zoom3d').textContent();
    await $('[data-work=Mining]').click();
    await pageIs('Mining');
    await $('[data-work=Factory]').click();
    await pageIs('Factory');
    assert.equal(await $('#zoom3d').textContent(),zoom);
    await $('#recenter3d').click();
    await page.waitForFunction(() => {
      const c = document.querySelector('#factory3d-canvas'), gl = c.getContext('webgl2');
      const p = new Uint8Array(32 * 32 * 4);
      gl.readPixels(c.width/2-16,c.height/2-16,32,32,gl.RGBA,gl.UNSIGNED_BYTE,p);
      return new Set(new Uint32Array(p.buffer)).size > 2 && p[1] > p[0] && gl.getError() === gl.NO_ERROR;
    });
    await $('[data-work=Animals]').click();
    await pageIs('Animals');
    await $('[data-op=settle]').click();
    await $('[data-op=scout]').click();
    await $('[data-op=track]').click();
    await $('[data-op=strike]').click();
    await page.waitForFunction(()=>document.querySelector('#workAnimals').innerText.includes('生命 9'));
    await $('[data-op=leave]').click();
    await $('[data-op=track]').waitFor();
    await checkGarden(false);
    await $('[data-work=Factory]').click();
    await $('#minimap3d').click();
    await $('#roof3d').click();
    await $('#names3d').click();
    assert(await $('#view3d-labels').isHidden());
    await $('#names3d').click();
    await $('#recenter3d').click();
    await $('[data-work=Mining]').click();
    assert.equal(await $('#workMining progress').count(),0);
    const clay = $('[data-resource="clay"] .mining-target');
    await $('[data-resource="clay"] strong').click();
    assert.equal(actions.filter(a=>a.type==='mine.start').length,0);
    await page.waitForFunction(() => !document.querySelector('[data-resource=clay] .mining-target').disabled);
    await clay.hover();
    await page.mouse.down();
    await page.waitForFunction(() => document.querySelector('.mining-status').textContent.includes('黏土球入包 4 件'));
    assert(await clay.locator('.mining-cracks').isVisible());
    assert(await clay.locator('.mining-chip').count());
    const box = await clay.boundingBox();
    await page.mouse.move(box.x - 1, box.y + 8);
    await page.mouse.up();
    if (index) {
      await page.waitForFunction(() => window.samples.length >= 2);
      assert(sounds.some(x => /^step\/gravel/.test(x)) && sounds.some(x => /^dig\/gravel/.test(x)));
    } else assert.equal(await page.evaluate(() => window.samples.length), 0);
    await page.waitForTimeout(450);
    assert.equal(actions.at(-1).type,'mine.stop');
    assert(await clay.locator('.mining-cracks').isHidden());
    const cane = $('[data-resource=reeds] .mining-target');
    const hole = await cane.evaluate(el => {
      const ctx = document.createElement('canvas').getContext('2d');
      ctx.drawImage(el.querySelector('img'),0,0);
      const pixels = ctx.getImageData(0,0,16,16).data;
      const i = pixels.findIndex((a,i) => i%4 === 3 && !a) >> 2;
      return {x: (i%16)*4+2, y: Math.floor(i/16)*4+2};
    });
    const previous = actions.length;
    await cane.click({position:hole});
    assert.equal(actions.length,previous);
    await cane.focus();
    await page.keyboard.down('Space');
    await page.waitForFunction(() => !document.querySelector('[data-resource="reeds"] .mining-cracks').hidden);
    await $('[data-work="Craft"]').click();
    await page.keyboard.up('Space');
    await page.waitForTimeout(300);
    assert.equal(actions.filter(x => x.type.startsWith('mine.')).at(-1).type,'mine.stop');
    await $('[data-work="Building"]').click();
    await $('.bld-map').click();
    await $('#rotate3d').waitFor();
    await pageIs('Factory');
    const stage=$('#factory3d-canvas'), rect=await stage.boundingBox();
    await stage.click({position:{x:Math.floor(rect.width/2)+24,y:Math.floor(rect.height/2)}});
    await $('#review3d').waitFor();
    const pinned=await $('#view3d-meta').textContent();
    await $('[data-work=Logistics]').click();
    await page.keyboard.press('f');
    await pageIs('Factory');
    assert.equal(await $('#view3d-meta').textContent(),pinned);
    await $('#review3d').click();
    await pageIs('Building');
    await $('.bld-stop').waitFor();
    await $('.bld-stop').click();
    await $('[data-work="Foundry"]').click();
    assert.equal(await $('.fdy-help').count(),0);
    await $('[data-work="Hunt"]').click();
    assert(await $('#workHunt .hunt-start').isDisabled());
    async function adventure(){
      inventory.hunt={token:'live',state:'idle',canPlay:true,miningLocked:false,health:20,maxHealth:20,food:18,saturation:3,
        damage:1,weapon:-1,shield:-1,validKit:true,reach:1,enemy:'skeleton',enemyName:'骷髅',spiderHealth:4,spiderMax:20,
        spiderDamage:2,afterArmor:2,guardLoss:1,armor:0,interval:10,spiderInterval:40,cooldown:0};
      inventory.slots.push({index:6,item:'battlegear2:spear.wood',label:'木矛',count:1,attack:4,reach:2,stamp:'spear',durability:{remaining:12,max:16}});
      await $('#refresh').click();
      await $('[data-work="Hunt"]').click();
      const click=async k=>$('#workHunt .hunt-'+k).click();
      await $('#workHunt .hunt-route').selectOption('1');
      await click('start');
      await $('#workHunt .hunt-engage').waitFor();
      await $('[data-work="Mining"]').click();
      assert(await clay.isDisabled());
      await $('[data-work="Hunt"]').click();
      await $('.hunt-weapons').selectOption('6');
      await click('arm');
      await page.waitForFunction(()=>document.querySelector('.hunter').textContent.includes('12/16'));
      page.once('dialog',d=>d.dismiss());
      await click('engage');
      assert.equal(inventory.hunt.state,'scout');
      page.once('dialog',d=>d.accept());
      await click('engage');
      await $('.hunt-close').waitFor();
      assert(await $('.hunt-attack').isDisabled());
      await click('close');
      await page.waitForFunction(()=>document.querySelector('.hunt-intent').textContent.includes('放箭'));
      assert(await $('#workHunt').evaluate(e=>e.scrollWidth<=e.clientWidth+1));
      await click('attack');
      await $('.hunt-collect').waitFor();
      assert.deepEqual(actions.filter(a=>a.type==='hunt.attack').at(-1),{type:'hunt.attack',token:'livexxxx'});
      await click('collect');
      await page.waitForFunction(()=>document.querySelector('.hunt-result').textContent.includes('已入包'));
      assert((await $('.hunt-result').textContent()).includes('胜利'));
      inventory.slots.pop();
    }
    await adventure();
    await $('[data-work="Mining"]').click();
    await page.waitForFunction(() => !document.querySelector('[data-resource=clay] .mining-target').disabled);
    await $('[data-work="Platform"]').click();
    await pageIs('Platform');
    assert.equal(await $('#plotBadge').textContent(),'已申领 1 个区块');
    await page.waitForFunction(() => document.querySelector('#platformFloor').disabled);
    assert.equal(await $('#platformFloor').inputValue(),'grass');
    platform.floor = 'dirt';
    await $('#refresh').click();
    await page.waitForFunction(() => document.querySelector('#platformFloor').value === 'dirt');
    await $('#platformSite').selectOption('0,0:false');
    assert.equal(await $('#platformFloor').inputValue(),'grass');
    await page.waitForFunction(() => document.querySelector('#platformCost').textContent.includes('草方块 ×256'));
    assert(actions.some(a => a.type === 'platform.quote' && a.stamp === 'two'));
    await $('[data-plot=pause]').click();
    await $('[data-plot=resume]').click();
    await $('[data-plot=pause]').waitFor();
    assert.deepEqual(actions.filter(a=>a.type.startsWith('plot.')), [
      {type:'plot.pause',cx:-1,cz:0,stamp:'one'}, {type:'plot.resume',cx:-1,cz:0,stamp:'two'}]);
    await $('[data-work="Mining"]').click();
    const common = {kind:'machine', dim:0, y:200, z:8, slots:[], progress:0, progressMax:200};
    snapshot.nodes = [
      {...common, id:'table', x:-13, visualType:'bench', label:'工作台', readOnly:true},
      {...common, id:'kiln', x:-5, visualType:'furnace', label:'熔炉', burnTime:0, burnTimeMax:0},
      {...common, id:'box', x:-8, kind:'container', label:'箱子', capacity:27},
    ];
    await $('#refresh').click();
    await $('[data-work=Factory]').click();
    await $('.view3d-label[data-node-id=kiln]').click();
    assert.equal(await $('#machinePick').inputValue(), 'kiln');
    assert(await $('#workFurnace').isVisible());
    await $('[data-work=Factory]').click();
    await $('.view3d-label[data-node-id=box]').click();
    assert.equal(await $('#chestPick').inputValue(), 'box');
    await $('[data-work="Logistics"]').click();
    assert(await $('#backpack').isVisible());
    await pageIs('Logistics');
    await $('[data-work=Factory]').click();
    assert(await $('#dock').isHidden() && await $('#map').isVisible());
    await $('#refresh').click();
    await page.waitForFunction(() => !state.read);
    assert(await $('#dock').isHidden() && await $('#map').isVisible());
    await $('.view3d-label[data-node-id=kiln]').waitFor();
    await $('[data-work=Logistics]').click();
    await page.setViewportSize({width:390,height:844});
    await pageIs('Logistics');
    await $('[data-work=Factory]').click();
    await pageIs('Factory');
    await page.waitForFunction(()=>{
      const c=document.querySelector('#factory3d-canvas');
      return firstView===state.view3d && c.clientHeight>100 && c.clientWidth>300 &&
        Math.abs(c.width/c.height-c.clientWidth/c.clientHeight)<.01 && !c.getContext('webgl2').isContextLost();
    });
    assert.equal(await page.evaluate(()=>state.view3d.getSelected()),'box');
    const canvas=$('#factory3d-canvas'), z=await $('#zoom3d').textContent();
    await canvas.hover({position:{x:180,y:150}});
    assert.equal(await canvas.getAttribute('title'),null);
    await page.mouse.wheel(0,-125);
    await page.waitForFunction(prev=>document.querySelector('#zoom3d').textContent!==prev,z);
    const beforePan=await page.evaluate(()=>[...state.view3d.renderer.center]);
    const bounds=await canvas.boundingBox();
    await page.mouse.move(bounds.x+130,bounds.y+95);
    await page.mouse.down();
    await page.mouse.move(bounds.x+156,bounds.y+112,{steps:4});
    await page.mouse.up();
    assert.notDeepEqual(await page.evaluate(()=>state.view3d.renderer.center),beforePan);
    await $('#recenter3d').click();
    await $('.view3d-label[data-node-id=kiln]').click();
    await pageIs('Inspect');
    await $('[data-work=Mining]').click();
    await pageIs('Mining');
    await $('[data-work=Craft]').click();
    await pageIs('Craft');
    await adventure();
    await $('[data-work="Platform"]').click();
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    Object.assign(snapshot,{claimed:false,starterAvailable:true,claims:[],plotOffers:[{cx:-1,cz:0}],
      platforms:[],nodes:[],platformSites:[]});
    inventory.exists=false;
    await page.reload();
    await $('#plotClaim').click();
    await $('[data-plot=pause]').waitFor();
    assert.deepEqual(actions.find(a=>a.type==='plot.claim'),{type:'plot.claim',cx:-1,cz:0});
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    Object.assign(ranch,{pen:true,capacity:10,food:12,water:24,eggs:1,grass:true,fed:true});
    Object.assign(wildPig,{penned:true,hp:10});
    await $('[data-work=Animals]').click();
    await $('[data-mode=yard]').click();
    await $('[data-op=butcher]').waitFor();
    assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    page.once('dialog',dialog=>dialog.dismiss());
    await $('[data-op=butcher]').click();
    assert(!actions.some(a=>a.type==='ranch.butcher'));
    page.once('dialog',dialog=>dialog.accept());
    await $('[data-op=butcher]').click();
    await $('[data-op=butcher]').waitFor({state:'detached'});
    assert.equal(actions.filter(a=>a.type==='ranch.butcher').length,1);
    await checkGarden(true);
    snapshot.claimed=false;
    snapshot.claims[0].active=false;
    await $('#refresh').click();
    await $('[data-work=Animals]').waitFor({state:'hidden'});
    assert.equal(await $('#workAnimals .pasture-content').innerHTML(),'');
    assert.deepEqual(errors,[]);
    console.log('PASS Edge offline workshop, WebGL, hold, hit mask, Ogg decoding, tabs, hunt platform quotes, pause/resume mobile first claim, expedition, craft twice with fresh stamps, shortage, 504, sync failure, garden & kitchen desktop + 390px, eating, wildlife, ranch confirmation and suspension', sounds);
  } finally {
    await browser.close();
  }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
