// Standalone offline smoke. Every browser request is fulfilled locally, no HTTP listener or login.
const { chromium } = require('playwright-core');
const { readFileSync } = require('node:fs');
const assert = require('node:assert/strict');
const art = 'gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal';
async function smoke(browser,width){
  const mobile=width<500;
  const page=await browser.newPage({viewport:{width,height:850},hasTouch:mobile});
  const errors=[];
  page.setDefaultTimeout(4500);
  page.on('pageerror',e=>errors.push(e.message));
  await page.route('**/*', route=>{
    const u=new URL(route.request().url());
    if (u.pathname==='/') return route.fulfill({contentType:'text/html',body:`<!doctype html>
      <meta charset=utf-8><link rel=stylesheet href=/terminal.css>
      <div id=startPanel class=panel style="width:${mobile?width:420}px;max-width:100%;height:720px;overflow:auto">
      <div id=workMining></div></div><script src=/mining.js></script>`});
    if (['/terminal.css','/mining.js'].includes(u.pathname)) return route.fulfill({
      contentType:u.pathname.endsWith('.css')?'text/css':'application/javascript',body:readFileSync(art+'/web'+u.pathname)});
    if (u.pathname === '/api/v1/artwork/texture') return route.fulfill({status: mobile ? 404 : 200,
      contentType:'image/png',body:mobile ? '' : 'corrupt'});
    errors.push(u.pathname+u.search);
    return route.abort();
  });
  await page.goto('http://offline.invalid/');
  await page.evaluate(()=>{
    window.AudioContext=undefined;
    const player={uuid:'offline'},slots=[{item:'minecraft:iron_pickaxe',index:0,stamp:'test',count:1,
      label:'铁镐',durability:{remaining:13,max:20}}];
    const ores=[['Coal','煤',26],['Lignite','褐煤',5],['Tin','锡',1],['Copper','铜',2],['Nickel','镍',2]];
    let current=null,id=0,face;
    window.calls=[];
    const action=async p=>{
      calls.push(p);
      switch(p.type){
        case 'mine.list':return {latest:current?1:0,records:current?[current]:[]};
        case 'mine.explore':return current={number:1,revision:0,depth:0,down:'石头',biome:'普通森林',
          surface:{'log:0':2,'log:2':1,reeds:3,clay:5},exposed:36,
          outcrops:ores.map(([key,label,count])=>({key:'out:~'+key,label:'贫瘠'+label,count})),along:{}};
        case 'mine.remove':current=null;return {removed:true};
        case 'mine.stop':return {active:false};
        case 'mine.start':id++;face=p.face;break;
        case 'mine.heartbeat':
          if(face.startsWith('out:')){
            const ore=current.outcrops.find(o=>o.key===face);
            ore.count--;current.revision++;current.exposed--;
            current.outcrops=current.outcrops.filter(o=>o.count);
            return {id:String(id),active:!!ore.count,done:!ore.count,resource:'dig',progress:0,
              progressMax:12,completed:p.seq,collected:p.seq,last:ore.label+' ×1',region:current};
          }
          if(p.seq===1) current={...current,depth:1,revision:current.revision+1,down:'铁',along:{1:'贫瘠铜'}};
          break;
        default:throw Error(p.type);
      }
      return {id:String(id),active:true,resource:'dig',progress:1,progressMax:12,
        completed:p.seq?1:0,collected:p.seq?1:0,region:current};
    };
    Mining.mount({root:document.querySelector('#workMining'),state:{player,inventory:{exists:true,slots}},
      sync:async()=>{},locked:()=>false,action}).render();
  });
  await page.locator('.mine-new').click();
  const cards=page.locator('.mining-grid [data-face]');
  await cards.first().waitFor();
  assert.deepEqual(await cards.locator('strong').allTextContents(),['贫瘠煤','贫瘠褐煤','贫瘠锡','贫瘠铜','贫瘠镍']);
  assert.deepEqual(await cards.locator('.mine-stock').allTextContents(),[26,5,1,2,2].map(n=>'可采 '+n));
  assert.equal(await page.locator('[aria-label="选择地表露头"]').count(),0);
  assert.doesNotMatch(await page.locator('.mine-info').textContent(),/裸露|贫瘠/);
  assert.equal(await page.locator('.mining-surface img:first-child').evaluateAll(images =>
    images.every(img => img.src.startsWith('data:image/png') && img.naturalWidth === 16)), true);
  await page.locator('.mine-zone .mining-tool').selectOption('0');
  const target=page.locator('.mine-zone .mining-target');
  await target.scrollIntoViewIfNeeded();
  const b=await target.boundingBox();
  const x=b.x+b.width/2,y=b.y+b.height/2;
  const cdp=await page.context().newCDPSession(page);
  if(mobile) await cdp.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x,y}]});
  else {await page.mouse.move(x,y);await page.mouse.down();}
  await page.waitForFunction(()=>calls.some(p=>p.type==='mine.heartbeat'));
  if(mobile) await cdp.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
  else await page.mouse.up();
  await page.locator('.mine-zone .mine-row button').nth(1).click();
  assert.equal(await target.getAttribute('data-ore'),'small');
  await target.focus();
  await page.keyboard.down('Space');
  await page.waitForFunction(()=>calls.some(p=>p.face==='along'));
  await page.keyboard.up('Space');
  await page.waitForTimeout(300);
  const result=await page.evaluate(()=>({actions:calls.map(p=>p.type),faces:calls.filter(p=>p.face).map(p=>p.face),
    overflow:document.querySelector('#workMining').scrollWidth-document.querySelector('#workMining').clientWidth}));
  console.log(width,result,errors);
  assert.deepEqual(result.faces,['down','along']);
  assert.equal(result.actions.filter(t=>t==='mine.stop').length,2);
  assert.equal(result.overflow,0);
  const coal=cards.first(), block=coal.locator('button'), pick=coal.locator('select');
  assert.ok(await block.isDisabled());
  assert.match(await pick.textContent(),/需选择镐.*铁镐.*13\/20/);
  await pick.selectOption('0');
  await block.scrollIntoViewIfNeeded();
  const pos=await block.boundingBox();
  const point={x:pos.x+pos.width/2,y:pos.y+pos.height/2};
  if(mobile)await cdp.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[point]});
  else {await page.mouse.move(point.x,point.y);await page.mouse.down();}
  await coal.locator('.mine-stock').filter({hasText:'可采 25'}).waitFor();
  if(mobile)await cdp.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
  else await page.mouse.up();
  assert.equal(await pick.inputValue(),'0');
  assert.match(await page.locator('.mining-status').textContent(),/贫瘠煤 ×1/);
  const tin=cards.nth(2);
  await tin.locator('select').selectOption('0');
  await tin.locator('button').focus();
  await page.keyboard.down('Enter');
  await tin.locator('.mine-stock').filter({hasText:'已采完'}).waitFor();
  await page.keyboard.up('Enter');
  assert.ok(await tin.locator('button').isDisabled());
  assert.ok(await tin.locator('select').isDisabled());
  const starts=await page.evaluate(()=>calls.filter(p=>p.face?.startsWith('out:')));
  assert.deepEqual(starts.map(s=>s.face),['out:~Coal','out:~Tin']);
  assert.ok(starts.every(s=>s.resource==='dig'&&s.toolSlot===0&&s.toolStamp==='test'&&s.seq===0));
  assert.equal(starts[1].revision,starts[0].revision+1);
  page.once('dialog',d=>d.accept());
  await page.locator('.mine-remove').click();
  await page.locator('.mine-zone').waitFor({state:'hidden'});
  assert.equal(await cards.count(),0);
  assert.deepEqual(errors,[]);
  await page.close();
}
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.EDGE_PATH||'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',headless:true});
  try{for(const width of [1440,390]) await smoke(browser,width);}
  finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
