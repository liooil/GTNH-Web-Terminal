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
    const player={uuid:'offline'},slots=[{item:'minecraft:iron_pickaxe',index:0,stamp:'test',count:1}];
    let current=null,id=0;
    window.calls=[];
    const action=async p=>{
      calls.push(p);
      switch(p.type){
        case 'mine.list':return {latest:current?1:0,records:current?[current]:[]};
        case 'mine.explore':return current={number:1,revision:0,depth:0,down:'石头',biome:'普通森林',
          surface:{'log:0':2,'log:2':1,reeds:3,clay:5},exposed:1,outcrops:[{key:'out:Iron',label:'铁',count:1}],along:{}};
        case 'mine.remove':current=null;return {removed:true};
        case 'mine.stop':return {active:false};
        case 'mine.start':id++;break;
        case 'mine.heartbeat':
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
  page.once('dialog',d=>d.accept());
  await page.locator('.mine-remove').click();
  await page.locator('.mine-zone').waitFor({state:'hidden'});
  assert.deepEqual(errors,[]);
  await page.close();
}
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.EDGE_PATH||'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',headless:true});
  try{for(const width of [1440,390]) await smoke(browser,width);}
  finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
