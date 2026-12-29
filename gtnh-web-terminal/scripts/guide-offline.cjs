// No game connection. Each response is a fixture at the same boundary as terminal.js.
const assert=require('node:assert/strict');
const fs=require('node:fs'), path=require('node:path'), vm=require('node:vm');
const {chromium}=require('playwright-core');
const web=path.resolve(__dirname,'../src/main/resources/assets/gtnhwebterminal/web');
const source=fs.readFileSync(path.join(web,'guide.js'),'utf8');
const window={};
vm.runInNewContext(source,{window});
const {suggest,recovery,book}=window.FieldGuide;
assert.doesNotMatch(source,/\bquest|questId|setComplete|localStorage|\.execute|plot\.claim|online|offline/i);
assert.deepEqual([...source.matchAll(/type:'([^']+)'/g)].map(x=>x[1]),['guide.save']);
assert.match(book.find(x=>x[1]==='harvestcraft:pamappleSapling')[3],/不能直接野采/);
assert.match(book.find(x=>x[1]==='flint')[3],/砂砾/);
assert.match(book.find(x=>x[1]==='wool')[3],/未验证/);
const slots=obj=>Object.entries(obj).map(([item,count],index)=>({index,section:'hotbar',stamp:item+count,item:'minecraft:'+item,label:item,count,meta:0}));
const fixture=(obj={},home={},hunt={},nodes=[])=>Object.freeze({
  snapshot:{claimed:true,progression:true,homestead:home,nodes},inventory:{exists:true,slots:slots(obj),hunt}
});
const next=(data,lane='home')=>{
  const before=JSON.stringify(data), a=suggest(data,lane);
  assert.equal(before,JSON.stringify(data));
  assert.ok(a.length>=1&&a.length<=3);
  return a[0];
};
const bench={visualType:'bench',kind:'machine',id:'b',label:'工作台',slots:[],readOnly:true};
const furnace={visualType:'furnace',kind:'machine',id:'f',label:'炉',slots:[],burnTime:0};
const chest={kind:'container',id:'c',label:'箱',slots:[],capacity:27};
for(const [inv,nodes,key] of [
  [{},[],'log'],[{log:2},[],'gravel'],[{log:2,gravel:6},[],'flint'],
  [{log:2,flint:2},[],'crafting_table'],[{},[bench],'wooden_pickaxe'],
  [{wooden_pickaxe:1},[bench],'cobblestone'],[{cobblestone:6},[bench],'furnace'],
  [{},[bench,furnace],'chest'],[{},[bench,furnace,chest],'planks']
])assert.equal(next(fixture(inv,{},{},nodes)).material,key);
assert.equal(next(fixture({crafting_table:1})).to,'Building');
const packed=fixture({});
packed.inventory.slots=Array.from({length:36},(_,index)=>({index,item:'minecraft:stone',count:64}));
assert.equal(next(packed).to,'Logistics');
assert.equal(next({snapshot:{progression:true,claims:[{active:false}]},inventory:{exists:true}}).to,'Platform');
assert.equal(next(fixture({},{},{state:'fighting'})).to,'Hunt');
assert.match(next(fixture({},{},{pendingLoot:true})).title,/战利品/);
assert.equal(next(fixture({},{unavailable:true}),'food').to,'refresh');
assert.match(next(fixture({},{stock:3,fed:false})).title,/牧栏/);
assert.equal(next(fixture({wooden_axe:1},{running:true}),'wild').to,'trail');
for(const [summary,pattern] of [[{light:5},/光照/],[{dry:1},/缺水/],[{ripe:2},/留种/],[{survey:true},/行程/]])
  assert.match(next(fixture({},{running:true,light:12,beds:2,planted:1,...summary}),'food').title,pattern);
assert.equal(next({snapshot:{progression:false},inventory:{}}).to,'Logistics');
assert.match(next({snapshot:{progression:true,plotOffers:[]},inventory:{exists:true}}).title,/暂无/);
for(const [message,status,target] of [['背包满',409,'Logistics'],['无权',403,'Platform'],['光照不足',409,'farm'],
  ['需要工作台',409,'Building'],['缺料',409,'Craft'],['配方被移除',409,'Craft'],['没有饲料',409,'Mining'],
  ['无法接战',409,'Hunt'],['断线',504,'refresh']])assert.equal(recovery(message,status)[1],target);

async function flow(browser,width){
  const page=await browser.newPage({viewport:{width,height:width===390?844:960},serviceWorkers:'block'});
  const errors=[],requests=[],player={name:'GuideFixture',uuid:'fixture'};
  page.setDefaultTimeout(5000);
  page.on('pageerror',e=>{console.error(e.message); errors.push(e.message);});
  const snapshot={ready:true,progression:true,revision:1,nodes:[],plotOffers:[{cx:0,cz:0}],claims:[]};
  const inventory={uuid:player.uuid,exists:false,slots:[],stats:{capacity:36,totalItems:0,usedSlots:0}};
  let broken=false;
  await page.route('**/*',r=>{
    const req=r.request(),u=new URL(req.url()),p=u.pathname;
    if(u.origin!=='https://guide.invalid')return r.abort();
    const json=data=>r.fulfill({json:data});
    if(p==='/api/v1/me')return json({ok:true,authenticated:true,player});
    if(p==='/api/v1/snapshot')return broken?r.abort():json(snapshot);
    if(p==='/api/v1/player/inventory')return json({inventory});
    if(p==='/api/v1/player/inventory/init'){
      requests.push('init');inventory.exists=true;
      return json({ok:true,inventory:{...inventory,created:true}});
    }
    if(p==='/api/v1/actions'){
      const {type,choice}=req.postDataJSON();
      requests.push(type);
      if(type==='guide.save'){snapshot.guidePref=choice;return json({ok:true,result:{choice}});}
      if(type==='plot.claim'){
        Object.assign(snapshot,{claimed:true,claims:[{active:true,built:true,requested:true,cx:0,cz:0,stamp:'s'}],plotOffers:[]});
        return json({ok:true,result:{cx:0,cz:0}});
      }
      if(type==='craft.menu')return json({ok:true,result:{nutrition:{},dishes:[]}});
      if(type==='mine.list')return json({ok:true,result:{latest:0,records:[]}});
      if(type==='ranch.status')return json({ok:true,result:{bound:false,revision:0}});
      if(type==='craft.search'){
        const items=req.postDataJSON().query==='minecraft:crafting_table'?
          [{label:'工作台',key:'minecraft:crafting_table@0',item:'minecraft:crafting_table',count:1,meta:0}]:[];
        return json({ok:true,result:{items}});
      }
      if(type==='craft.plan'){
        assert.equal(req.postDataJSON().key,'minecraft:crafting_table@0');
        return json({ok:true,result:{ready:false,bench:false,steps:[],missing:[
          {item:'minecraft:flint',label:'燧石',count:2,meta:0}
        ],reason:'背包材料不足'}});
      }
      errors.push(type);return r.abort();
    }
    if(p==='/terminal3d.js')return r.fulfill({contentType:'text/javascript',body:
      'window.GTNH3D={mount:()=>({resize(){},setLayers(){},setSnapshot(){},dimensions:()=>[],getDimension:()=>0,setSelected(){},destroy(){}})}'});
    if(p==='/'||/^\/\w+\.(js|css|png)$/.test(p))return r.fulfill({path:path.join(web,p==='/'?'index.html':p)});
    return r.fulfill({status:404});
  });
  const $=x=>page.locator(x);
  const check=async text=>$('#guideResults').getByText(text,{exact:false}).first().waitFor();
  const first=()=>$('#guideResults [data-go]').first().click();
  const open=()=>$('#fieldGuide [data-page=next]').click();
  const refresh=async (obj={},nodes=[],homestead={})=>{
    inventory.slots=slots(obj);Object.assign(snapshot,{nodes,homestead});snapshot.revision++;
    await $('#refresh').click();await $('#revision').filter({hasText:'#'+snapshot.revision}).waitFor({state:'attached'});
  };
  const fits=async()=>assert.ok(await page.evaluate(()=>['#fieldGuide','#dockBody','body'].every(sel=>{
    const el=document.querySelector(sel);return el.scrollWidth<=el.clientWidth+1;
  })));
  await page.goto('https://guide.invalid');
  await check('建立空白背包');await fits();assert.deepEqual(requests,[]);
  await first();await $('[data-act=bpInit]').waitFor();assert.deepEqual(requests,[]);
  await $('[data-act=bpInit]').click();await open();await check('选一块地安家');
  await first();assert.deepEqual(requests,['init']);
  await $('#plotClaim').click();await open();await check('找第一批原木');await first();
  await $('#workMining').waitFor();await open();
  await refresh({log:2});await check('采砂砾换燧石');
  await refresh({log:2,gravel:8});await check('把砂砾制成燧石');await first();
  await $('#workCraft').getByText(/未找到可执行候选/).waitFor();
  assert.equal(await $('.craft-search input').inputValue(),'minecraft:flint');
  await $('[data-page=book]').click();await $('#guideQuery').fill('工作台');
  await $('#guideResults article').filter({hasText:'minecraft:crafting_table'}).locator('[data-go=Craft]').click();
  await $('.craft-choice').click();await $('.craft-source-link').filter({hasText:'燧石 ×2'}).click();
  await check('砂砾转燧石');assert.ok(await $('.craft-execute').isDisabled());
  await open();await refresh({crafting_table:1});await check('放置工作台');
  await refresh({},[bench]);await check('备一把采石镐');
  await refresh({cobblestone:6},[bench]);await check('合成普通炉');
  await refresh({},[bench,furnace]);await check('留出储物空间');
  await refresh({planks:5},[bench,furnace,chest]);await check('查看炉和储物箱');
  await $('[data-lane=food]').click();await first();await $('#workGarden [data-g=settle]').waitFor();
  await open();await refresh({dirt:2},[bench],{running:true,beds:0});await check('开第一张农床');
  await refresh({carrot:2},[bench],{running:true,beds:1,planted:1,dry:1,light:11});await check('缺水');
  inventory.hunt={state:'idle',health:20,maxHealth:20,food:10,saturation:1,canPlay:true,damage:1,armor:0};
  inventory.slots[0].food=inventory.slots[0].canEat=true;
  await $('#refresh').click();await check('先补给');await first();
  await $('#workGarden').getByText(/吃一份/).waitFor();await open();
  await $('[data-lane=wild]').click();await check('为侦察备剑');
  await refresh({wooden_axe:1,wooden_sword:1,carrot:2},[bench],{running:true});
  await check('侦察后再决定');await first();
  await $('#workHunt').getByText(/先选路线/).waitFor();await open();
  await $('#guideFold').click();
  await page.waitForFunction(()=>document.querySelector('#guideBody').hidden);
  for(let i=0;i<50&&snapshot.guidePref!=='wild:0';i++)await new Promise(resolve=>setTimeout(resolve,20));
  assert.equal(snapshot.guidePref,'wild:0');await page.reload();
  await $('#revision').filter({hasText:'#'+snapshot.revision}).waitFor({state:'attached'});
  assert.ok(await $('#guideBody').isHidden());await open();
  assert.equal(await $('[data-lane=wild]').getAttribute('aria-pressed'),'true');
  await $('[data-page=book]').click();await fits();await $('#guideQuery').fill('胡萝卜');await check('持有 2');
  await $('#guideQuery').fill('铁桶');await check('未验证');
  await $('[data-page=help]').click();await check('不会遥控');await fits();
  await page.evaluate(()=>guidance.fail('背包已满',409));await $('#guideIssue').getByText(/转存/).waitFor();
  await $('[data-dismiss]').click();
  broken=true;await $('#refresh').click();await $('#guideIssue').getByText(/不要重复/).waitFor();
  broken=false;await $('#guideIssue [data-go=refresh]').click();await $('#guideIssue').waitFor({state:'hidden'});
  assert.deepEqual(requests.filter(x=>!['guide.save','ranch.status','craft.search','craft.plan','mine.list','craft.menu'].includes(x)),['init','plot.claim']);
  assert.deepEqual(errors,[]);await page.close();console.log('Guide Edge '+width+' OK');
}
if (process.argv.includes('--logic-only')) console.log('PASS offline guide logic and recovery, entries:', book.length);
else (async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true});
  try{for(const w of [1440,390])await flow(browser,w);}finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
