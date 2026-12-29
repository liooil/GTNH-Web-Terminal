'use strict';
// No network or server. Use the pack's compressed default definitions, never the world.
const {chromium} = require('playwright-core');
const fs = require('node:fs'), path = require('node:path'), assert = require('node:assert/strict');
const web = path.resolve(__dirname,'../src/main/resources/assets/gtnhwebterminal/web');
const pack = process.env.QUEST_JSON || path.resolve(__dirname,'../../../play/gtnh-runtime/terminal-import-8767/config/betterquesting/DefaultQuests.json.gz');
const raw = require('node:zlib').gunzipSync(fs.readFileSync(pack)).toString('utf8');
const db = JSON.parse(raw.replace(/("(?:quest|questLine)ID(?:Low|High):4"\s*:\s*)(-?\d+)/g,'$1"$2"'));
const id = (q,type='quest') => {
  const hex = ['High','Low'].map(k=>BigInt.asUintN(64,BigInt(q[type+'ID'+k+':4'])).toString(16).padStart(16,'0')).join('');
  return hex.replace(/(.{8})(.{4})(.{4})(.{4})(.{12})/,'$1-$2-$3-$4-$5');
};
const values=Object.values, props=q=>q['properties:10']['betterquesting:10'];
const all = new Map(values(db['questDatabase:9']).map(q=>[id(q),q]));
const chapters=values(db['questLines:9']).sort((a,b)=>a['order:3']-b['order:3']);
// Generate independent test labels from field identity, exercising empty source and formatting.
const keys=new Set();
let empty=0;
function project(q,type='quest') {
  const encoded=Buffer.from(id(q,type).replaceAll('-',''),'hex').toString('base64url');
  const out={};
  for (const [suffix,field] of [['name','name'],['desc','description']]) {
    const key='betterquesting.'+type.toLowerCase()+'.'+encoded+'.'+suffix;
    keys.add(key);
    const source=props(q)[suffix+':8'].replace(/§./g,'');
    if(!source) empty++;
    const name=type==='questLine'?'夹具章节':'夹具任务';
    const sample=!source?'':field==='name'?name+(encoded==='AAAAAAAAAAAAAAAAAAAAAA'?'首例':encoded):'示例说明%n%n'+key.slice(-10);
    const value=sample.replace(/%[n%]/g,s=>s==='%n'?'\n':'%').replace(/§./g,'');
    if(source) assert.ok(value.trim() && value!==key,key);
    out[field]=value;
    if(value!==source) out[field+'Original']=source;
  }
  return out;
}
const texts=new Map([...all].map(([key,q])=>[key,project(q)]));
const maps=chapters.map(line=>values(line['quests:9']).map(pos=>{
  const q=all.get(id(pos)), hidden=['SECRET','HIDDEN'].includes(props(q)['visibility:8']);
  const {name,nameOriginal}=texts.get(id(pos));
  return {id:id(pos),x:pos['x:3'],y:pos['y:3'],w:pos['sizeX:3'],h:pos['sizeY:3'],status:'locked',
    ...(hidden?{name:'隐藏任务'}:{name,nameOriginal}),
    requires:values(q['preRequisites:9']).map(x=>({id:id(x),kind:'NORMAL'}))};
}));
const lines=chapters.map((line,i)=>({...project(line,'questLine'),id:String(i),count:maps[i].length}));
assert.equal(keys.size,7688);assert.equal(empty,7);
assert.match(lines[0].name,/夹具章节/);
console.log('PASS 7688 synthetic fields, 7 empty descriptions preserved');
assert.equal(all.size,3798);assert.equal(lines.length,46);
assert.equal(maps.flat().length,3926);
assert.equal(new Set(maps.flat().map(n=>n.id)).size,3728);
assert.equal(new Set(values(db['questDatabase:9']).flatMap(q=>values(q['tasks:9']).map(t=>t['taskID:8']))).size,8);
assert.equal(new Set(values(db['questDatabase:9']).flatMap(q=>values(q['rewards:9']).map(t=>t['rewardID:8']))).size,4);
const first=maps[0].find(n=>n.id==='00000000-0000-0000-0000-000000000000');
first.status='active';
assert.equal(first.name,'夹具任务首例');
assert.equal(first.nameOriginal,'Your First Night');
const firstText=texts.get(first.id);
const big = maps.reduce((b,x,i)=>x.length>maps[b].length?i:b,0);
if (!process.argv.includes('--logic-only')) (async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true});
  try {
    for (const width of [1280,390]) {
      const page=await browser.newPage({viewport:{width,height:844}});
      const errors=[];page.on('pageerror',e=>errors.push(e.message));
      await page.route('**/*',route=>route.abort());
      await page.setContent('<dialog id="questAtlas"></dialog>');
      for(const file of ['terminal.css','quests.css']) await page.addStyleTag({path:path.join(web,file)});
      await page.addScriptTag({path:path.join(web,'quests.js')});
      const start=Date.now();
      await page.evaluate(({maps,lines,firstText})=>{
        window.calls=[];window.status='active';
        const state={player:{uuid:'fixture'}};
        window.QuestAtlas.open({state,sync:async()=>{
          if(innerWidth===1280) throw new Error('fixture sync failed');
        },request:async(path,body)=>{
          window.calls.push(body);
          if(window.drop) {window.drop=false;throw new Error('fixture offline');}
          const {type,line,id}=body;
          let result;
          if(type==='quest.lines') result={lines};
          else if(type==='quest.map'||type==='quest.state') result={nodes:maps[line].map(n=>({...n,status:n.status==='active'?window.status:n.status}))};
          else {
            if(type==='quest.claim' && !window.pendingTrade) window.status='claimed';
            const current=maps.flat().find(n=>n.id===id);
            if(current.status!=='active') {
              result={id,name:current.name,status:current.status,description:'只读示例'};
            } else result={id,...firstText,status:window.status,stamp:'stamp',
              description:firstText.description+' [url]<img onerror=fail()>[/url]',
              descriptionOriginal:firstText.descriptionOriginal+'<img onerror=fail()>',
              requires:[{id,name:'前置示例',status:'complete'}],
              tasks:[{index:0,type:'bq_standard:retrieval',done:true,values:['泥土 ×8']}],
              rewards:[{index:4,type:'bq_standard:choice',values:['苹果','面包']},
                {index:5,type:'bq_standard:questcompletion',values:['完成 联动示例']}]};
            if(type==='quest.claim') result=innerWidth===390
              ? {id,committed:true,pending:false,questWarning:'本次操作已提交，后续任务同步未确认，请勿重复提交'}
              : {...result,committed:true};
            if(type==='quest.claim' && window.pendingTrade)
              result={id,committed:false,pending:true,questWarning:'背包已写入，任务交易待核对，请勿重复提交'};
          }
          return {actor:window.changedAccount?{uuid:'someone-else'}:state.player,result};
        }});
      },{maps,lines,firstText});
      await page.waitForSelector('.qa-tag');
      assert.equal(await page.locator('.qa-node').count(),46);
      assert.equal(await page.locator('aside img').count(),0);
      assert.equal(await page.locator('select option').count(),46);
      assert.match(await page.locator('select option:checked').textContent(),/夹具章节/);
      await page.click('.qa-chapter > summary');
      await page.click('.qa-chapter .qa-original summary');
      const chapter=await page.locator('.qa-chapter').textContent();
      assert.ok(chapter.includes(lines[0].description) && chapter.includes('And So, It Begins') && chapter.includes(lines[0].descriptionOriginal));
      await page.click('.qa-chapter > summary');
      const current=page.locator('.qa-node[aria-current=true]');
      assert.equal(await current.getAttribute('title'),'夹具任务首例 · 进行中');
      assert.equal(await current.getAttribute('aria-label'),await current.getAttribute('title'));
      assert.equal(await page.locator('aside h2').textContent(),first.name);
      assert.match(await page.locator('aside > p').textContent(),/示例说明\n\n/);
      assert.match(await page.locator('aside button').first().textContent(),/前置示例/);
      assert.match(await page.locator('aside').textContent(),/完成 联动示例/);
      await page.click('aside .qa-original summary');
      assert.match(await page.locator('aside .qa-original').innerText(),/Your First Night/);
      assert.equal(await page.locator('aside img').count(),0);
      assert.ok(await page.locator('aside').evaluate(a=>a.scrollWidth<=a.clientWidth));
      await page.click('aside .qa-original summary');
      assert.ok(await page.locator('svg path').count()>0);
      const before=await page.locator('.qa-plane').getAttribute('style');
      await page.click('[data-plus]');
      assert.notEqual(await page.locator('.qa-plane').getAttribute('style'),before);
      const area=await page.locator('.qa-map').boundingBox();
      const zoomed=await page.locator('.qa-plane').getAttribute('style');
      await page.mouse.move(area.x+26,area.y+16);
      await page.mouse.down();
      await page.mouse.move(area.x+103,area.y+67,{steps:5});
      await page.mouse.up();
      assert.notEqual(await page.locator('.qa-plane').getAttribute('style'),zoomed);
      for (const query of ['yOUR First Night','夹具任务首例']) {
        await page.fill('input[type=search]','');
        await page.click('[data-find]');
        await page.waitForSelector('.qa-tag');
        assert.notEqual(await current.getAttribute('title'),'夹具任务首例 · 进行中');
        assert.equal(await page.locator('aside .qa-original').count(),0);
        await page.fill('input[type=search]',query);
        await page.press('input[type=search]','Enter');
        await page.waitForSelector('.qa-tag');
        assert.equal(await current.getAttribute('title'),'夹具任务首例 · 进行中');
      }
      await page.click('aside .qa-original summary');
      await page.evaluate(()=>{window.status='ready';window.drop=true;window.QuestAtlas.changed();});
      await page.waitForFunction(()=>document.querySelector('[role=status]').textContent.includes('自动重试'));
      await page.waitForSelector('aside input[type=radio]',{timeout:5000});
      assert.equal(await page.locator('aside .qa-original[open]').count(),1);
      assert.equal(await current.getAttribute('aria-label'),'夹具任务首例 · 可领取');
      await page.click('aside .qa-original summary');
      await page.locator('aside input').last().check();
      await page.locator('aside .primary').dblclick({timeout:2500}).catch(()=>{});
      await page.waitForSelector('.qa-tag[data-status=claimed]',{timeout:5000});
      const receipt=await page.locator('[role=status]').textContent();
      assert.match(receipt,width===390?/本次操作已提交.*请勿重复提交/:/已领取.*页面同步延迟/);
      assert.equal(await page.locator('aside .primary').count(),0);
      const claims=await page.evaluate(()=>window.calls.filter(b=>b.type==='quest.claim'));
      assert.equal(claims.length,1);assert.equal(claims[0].choice4,1);
      if(width===390) {
        // The server still reports ready while the NBT barrier is in place. Don't offer a retry.
        await page.evaluate(()=>{window.pendingTrade=true;window.status='ready';window.QuestAtlas.changed();});
        await page.waitForSelector('aside input[type=radio]');
        await page.locator('aside input').first().check();
        await page.click('aside .primary');
        await page.waitForSelector('.qa-tag[data-status=ready]');
        assert.match(await page.locator('aside').textContent(),/交易待核对/);
        assert.equal(await page.locator('aside .primary, aside input').count(),0);
      }
      await page.selectOption('select',String(big));
      assert.equal(await page.locator('.qa-chapter[open]').count(),0);
      assert.ok((await page.locator('.qa-chapter').textContent()).includes(lines[big].description));
      await page.waitForFunction(n=>document.querySelectorAll('.qa-node').length===n,maps[big].length);
      assert.ok(await page.evaluate(()=>document.querySelector('dialog').scrollWidth<=innerWidth));
      await page.waitForSelector('.qa-tag');
      if(width===390) {
        await page.evaluate(()=>{window.changedAccount=true;window.QuestAtlas.changed();});
        await page.waitForFunction(()=>!document.querySelector('dialog').open);
        assert.equal(await page.locator('aside').count(),0);
      } else await page.click('[data-close]');
      const n=await page.evaluate(()=>window.calls.length);
      await page.waitForTimeout(2000);
      assert.equal(await page.evaluate(()=>window.calls.length),n);
      assert.deepEqual(errors,[]);
      console.log('PASS',width,'46 chapters, 3926 positions, largest',maps[big].length,'poll, choice, double-click, receipt after sync failure, cleanup',Date.now()-start,'ms');
      await page.close();
    }
  } finally { await browser.close(); }
})().catch(e=>{console.error(e);process.exitCode=1});
