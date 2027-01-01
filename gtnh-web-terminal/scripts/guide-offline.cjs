// No game connection. Each response is a fixture at the same boundary as terminal.js.
const assert=require('node:assert/strict');
const fs=require('node:fs'), path=require('node:path');
const {chromium}=require('playwright-core');
const web=path.resolve(__dirname,'../src/main/resources/assets/gtnhwebterminal/web');
assert.ok(!fs.existsSync(path.join(web,'guide.js')));
assert.doesNotMatch(fs.readFileSync(path.join(web,'index.html'),'utf8'),/fieldGuide|guideBody|itemDialog|closeItem|下一步|查物品|手册/);

async function flow(browser,width){
  const page=await browser.newPage({viewport:{width,height:width===390?844:960},serviceWorkers:'block'});
  const errors=[],requests=[],player={name:'TerminalFixture',uuid:'fixture'};
  page.setDefaultTimeout(5000);
  page.on('pageerror',e=>{console.error(e.message); errors.push(e.message);});
  const snapshot={ready:true,progression:true,revision:1,nodes:[],plotOffers:[{cx:0,cz:0}],claims:[]};
  const inventory={uuid:player.uuid,exists:false,slots:[],stats:{capacity:36,totalItems:0,usedSlots:0}};
  const queries=[];
  const notes={'/ae2':'AE2 子命令清单','/help':'查看网页命令与用法','/list':'查看游戏和网页在线玩家',
    '/me':'公开动作发言','/msg':'私聊在线玩家','/time':'查询主世界时间','/trophy':'已注册奖杯目录',
    '/warp':'传送点清单','/salisarcana-prereqs':'查询研究前置条件'};
  const sent=[], cursors=[], history=[{seq:1,time:1000,type:'chat',text:'<玩家> <img src=x onerror=fail()>'}];
  await page.route('**/*',r=>{
    const req=r.request(),u=new URL(req.url()),p=u.pathname;
    if(u.origin!=='https://terminal.invalid')return r.abort();
    const json=data=>r.fulfill({json:data});
    if(p==='/api/v1/me')return json({ok:true,authenticated:true,player});
    const reply=result=>json({ok:true,actor:player,result});
    if(p==='/api/v1/chat'){
      const {type,text,after}=req.postDataJSON();
      assert.equal(req.headers()['x-gtweb-player'],player.uuid);
      if(type==='poll'){
        cursors.push(after);
        return reply({seq:history.length,messages:history.slice(after)});
      }
      if(type==='complete'){
        const options=text.startsWith('/time ')?['query']:text.startsWith('/msg ')?['Alex','Ava']:
          text.startsWith('/ae2 ')?['list']:Object.keys(notes).filter(word=>word.startsWith(text));
        return reply({online:false,options,descriptions:options.map(word=>notes[word]||'')});
      }
      assert.equal(type,'send');
      assert.match(req.headers()['x-gtweb-action'],/^[a-f0-9]{32}:\d+$/);
      sent.push(text);
      history.push({seq:history.length+1,time:2000,type:'command',
        text:text==='/list'?'在线玩家 2 · Alex, Ava（仅网页）':text==='/ae2 list'?
          'Chunklogger, Supporters, profile, toggleFullAccess, toggleDebugPaths, toggleDebugTiming':'私聊已发出'});
      return reply({});
    }
    if(p==='/api/v1/snapshot')return json(snapshot);
    if(p==='/api/v1/player/inventory')return json({inventory});
    if(p==='/api/v1/player/inventory/init'){
      requests.push('init');inventory.exists=true;
      return json({ok:true,inventory:{...inventory,created:true}});
    }
    if(p==='/api/v1/recipes'){
      const q=req.postDataJSON(); queries.push(q);
      assert.equal(q.from,'player'); assert.equal(q.expectedFrom,'stamp1');
      const plank={item:'minecraft:planks',meta:0,label:'橡木木板',count:4};
      return reply({recipes:[{kind:'crafting',shaped:true,width:2,inputs:[plank,plank,plank,plank],
        outputs:[{...plank,label:'工作台',count:1}]}],more:!q.offset,nextOffset:8});
    }
    if(p==='/api/v1/actions'){
      const {type}=req.postDataJSON();
      if(type==='quest.lines')return reply({lines:[{id:'a',name:'首章',count:1}]});
      if(type==='quest.map'||type==='quest.state')return reply({nodes:[{id:'q',name:'首个任务',x:0,y:0,w:24,h:24,status:'active',requires:[]}]});
      if(type==='quest.detail')return reply({id:'q',name:'首个任务',tasks:[],rewards:[],requires:[]});
      requests.push(type);
      if(type==='plot.claim'){
        Object.assign(snapshot,{claimed:true,claims:[{active:true,built:true,requested:true,cx:0,cz:0,stamp:'s'}],plotOffers:[]});
        return json({ok:true,result:{cx:0,cz:0}});
      }
      errors.push(type);return r.abort();
    }
    if(p==='/terminal3d.js')return r.fulfill({contentType:'text/javascript',body:
      'window.GTNH3D={mount:()=>({resize(){},setLayers(){},setSnapshot(){},dimensions:()=>[],getDimension:()=>0,setSelected(){},destroy(){}})}'});
    if(p==='/'||/^\/\w+\.(js|css|png)$/.test(p))return r.fulfill({path:path.join(web,p==='/'?'index.html':p)});
    return r.fulfill({status:404});
  });
  const $=x=>page.locator(x);
  const absent = async () => {
    assert.equal(await $('#fieldGuide,#guideBody,#guideLanes,#guideFilter,#guideResults,#guideIssue,#itemDialog,#closeItem,[data-source],script[src="/guide.js"]').count(),0);
    assert.equal(await $('button').filter({hasText:/^(下一步|查物品|手册|收起|开局推荐)$/}).count(),0);
    assert.equal(await page.locator('dialog').count(),1);
  };
  const fits=async()=>assert.ok(await page.evaluate(()=>['#dockBody','body'].every(sel=>{
    const el=document.querySelector(sel);return el.scrollWidth<=el.clientWidth+1;
  })));
  await page.goto('https://terminal.invalid');
  await $('#plotClaim').waitFor();await absent();await fits();assert.deepEqual(requests,[]);
  await $('#refresh').focus();
  await page.keyboard.press('/');
  assert.equal(await $('#chatToggle').getAttribute('aria-expanded'),'true');
  assert.ok(await $('#chatInput').evaluate(e=>document.activeElement===e && e.value==='/' && e.selectionStart===1));
  await $('#chatLog').getByText(/onerror/).waitFor();
  assert.equal(await $('#chat img').count(),0);
  const input=$('#chatInput');
  await input.press('/');
  assert.equal(await input.inputValue(),'//');
  await $('#refresh').focus();
  await page.keyboard.press('/');
  assert.equal(await input.inputValue(),'/');
  await $('#chatOptions small').first().waitFor();
  assert.deepEqual(await $('#chatOptions button').evaluateAll(rows=>rows.map(b=>[b.firstChild.textContent,b.lastChild.textContent])),Object.entries(notes));
  assert.ok(await $('#chatOptions').evaluate(el=>el.scrollWidth<=el.clientWidth+1 &&
    el.scrollHeight>el.clientHeight && [...el.children].every(row=>row.scrollWidth<=row.clientWidth+1)));
  await input.press('ArrowDown');await input.press('ArrowDown');
  assert.equal(await $('#chatOptions [aria-selected=true] span').textContent(),'/help');
  await input.press('Escape');assert.ok(await $('#chatOptions').isHidden());
  await input.press('m');
  await $('#chatOptions button').first().waitFor();
  await input.press('ArrowUp');await input.press('Tab');
  assert.equal(await input.inputValue(),'/msg');
  await input.fill('/msg A');await $('#chatOptions').getByText('Alex').click();
  assert.equal(await input.inputValue(),'/msg Alex');
  await input.fill('/msg Alex 你好');
  await input.dispatchEvent('keydown',{key:'Enter',isComposing:true,bubbles:true});
  await input.press('Backquote');
  assert.ok(await $('#questAtlas').isHidden());assert.deepEqual(sent,[]);
  await input.fill('/msg Alex 你好');await input.press('Enter');
  await $('#chatLog').getByText(/私聊已发出/).waitFor();
  assert.deepEqual(sent,['/msg Alex 你好']);assert.ok(cursors.includes(1));
  assert.equal(await $('#chatLog div').count(),2);
  await input.fill('/time q');await $('#chatOptions').getByText('query').click();
  assert.equal(await input.inputValue(),'/time query');
  await input.fill('/li');await $('#chatOptions').getByText('/list').click();
  await input.press('Enter');
  await $('#chatLog').getByText(/在线玩家 2 · Alex, Ava（仅网页）/).waitFor();
  assert.deepEqual(sent,['/msg Alex 你好','/list']);
  await input.fill('/a');await $('#chatOptions').getByText('AE2 子命令清单').click();
  assert.equal(await input.inputValue(),'/ae2');
  await input.press('Space');await $('#chatOptions button').first().waitFor();
  await input.press('Tab');assert.equal(await input.inputValue(),'/ae2 list');
  await input.press('Enter');
  await $('#chatLog [data-type=command]').filter({hasText:'toggleDebugTiming'}).waitFor();
  assert.deepEqual(sent,['/msg Alex 你好','/list','/ae2 list']);
  await fits();
  assert.ok(await $('#chatPanel').evaluate(el=>el.scrollWidth<=el.clientWidth+1 && el.getBoundingClientRect().right<=innerWidth));
  await $('#chatClose').click();
  await $('#refresh').focus();
  await page.keyboard.press('Shift+Backquote');
  await $('.qa-node').waitFor();
  await page.keyboard.press('/');
  assert.ok(await $('#chatPanel').isHidden());
  await page.keyboard.press('Backquote');await $('#questAtlas').waitFor({state:'hidden'});
  await $('[data-work=Quests]').click();await $('.qa-node').waitFor();
  await $('#questAtlas input').press('Backquote');assert.ok(await $('#questAtlas').isVisible());
  await $('#questAtlas [data-close]').click();
  await $('[data-work=Logistics]').click();
  await $('[data-act=bpInit]').click(); await $('#bpBody').waitFor();
  await $('#filter').press('/');
  assert.equal(await $('#filter').inputValue(),'/');
  await $('#filter').fill('');
  assert.ok(await $('#chatPanel').isHidden());
  await $('#refresh').focus();
  await page.keyboard.press('Control+/');
  await $('#refresh').dispatchEvent('keydown',{key:'/',isComposing:true,bubbles:true});
  assert.ok(await $('#chatPanel').isHidden());
  await page.keyboard.press('/');
  assert.equal(await input.inputValue(),'/');
  await $('#chatClose').click();
  await $('[data-work=Platform]').click(); await $('#plotClaim').click();
  await $('[data-work=Craft]').waitFor();
  await $('[data-work=Logistics]').click();
  inventory.slots=[{item:'minecraft:planks',label:'橡木木板',section:'hotbar',count:4,meta:0,stamp:'stamp1',index:0}];
  snapshot.revision++;
  await $('#refresh').click();
  const slot=$('#bpHotbar [data-slot="0"]');
  await slot.click(); await $('#inspectItem').click();
  await $('#pageNo').getByText('第 1 页').waitFor();
  assert.ok(await $('#dockBody > #slotRecipes').isVisible());
  await $('#nextPage').click();await $('#pageNo').getByText('第 2 页').waitFor();
  await page.keyboard.press('u');await $('#pageNo').getByText('第 1 页').waitFor();
  assert.equal(await $('#uses').getAttribute('aria-pressed'),'true');
  assert.deepEqual(queries.map(q=>[q.uses,q.offset]),[[false,0],[false,8],[true,0]]);
  await fits();await absent();
  await page.keyboard.press('Escape');assert.equal(await $('#slotRecipes').count(),0);
  await slot.focus();await page.keyboard.press('r');await $('#pageNo:not(:empty)').waitFor();
  await page.keyboard.press('Backquote');await $('.qa-node').waitFor();
  await page.keyboard.press('Backquote');await $('#questAtlas').waitFor({state:'hidden'});
  inventory.slots[0].stamp='stamp2';snapshot.revision++;await $('#refresh').click();
  await $('#slotRecipes').waitFor({state:'detached'});
  assert.deepEqual(requests,['init','plot.claim']);assert.deepEqual(errors,[]);
  await page.close(); console.log('PASS Edge '+width+' chat, completion, quest map, direct claim and slot recipe paging');
}
if (process.argv.includes('--logic-only')) console.log('PASS removed tutorial markup and script');
else (async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true});
  try{for(const w of [1440,390])await flow(browser,w);}finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
