import { chromium } from 'playwright-core';
import assert from 'node:assert/strict';
import { resolve } from 'node:path';
import { vanillaMaterials } from './terminal-artwork.mjs';
const textures = vanillaMaterials();
let degraded = false;
const web = resolve('gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web');
const origin='http://127.0.0.1:8767';
const player={name:'OfflineFixture',uuid:'offline-test'};
const slot={index:2,label:'Ore',count:4,stamp:'stack-1',role:'output'};
const mill={id:'mill',dim:0,x:2,y:200,z:3,kind:'machine',label:'Mill',working:true,active:true,input:{count:1},slots:[slot],energy:{stored:240,capacity:1024,inputVoltage:32,inputAmperage:1},eut:2,progress:3,progressMax:20};
const chest={id:'box',dim:0,x:4,y:200,z:3,kind:'container',label:'Chest',capacity:27,slots:[]};
const kiln={id:'kiln',dim:0,x:6,y:200,z:3,kind:'machine',visualType:'furnace',label:'Furnace',slots:[],input:{count:1},burnTime:40,burnTimeMax:200,progress:40,progressMax:200};
const snapshot={ready:true,claimed:true,progression:true,revision:1,nodes:[mill,chest,kiln,{...mill,id:'other',dim:-1,readOnly:true}],platforms:[{dim:0,cx:0,cz:0,roof:true,torches:[]}]};
const inventory={uuid:player.uuid,exists:true,stats:{usedSlots:0,capacity:36,totalItems:0},slots:[]};
const actions=[], errors=[];
const b=await chromium.launch({channel:'msedge',headless:true});
try{
  const p=await b.newPage({offline:true,serviceWorkers:'block',viewport:{width:1440,height:900}});
  p.setDefaultTimeout(5000);
  p.on('pageerror',e=>{errors.push(e);console.log(e)});
  // Offline context. Every request is fulfilled here or aborted, including actions.
  await p.route('**/*',route=>{
    const req=route.request(), path=new URL(req.url()).pathname;
    if(/^\/(?:\w+\.(?:js|css|png))?$/.test(path))return route.fulfill({path:resolve(web,path.slice(1)||'index.html')});
    const json=body=>route.fulfill({json:{ok:true,...body}});
    if(path==='/api/v1/artwork/texture'){
      const asset=new URL(req.url()).searchParams.get('path');
      const body=textures.get(asset);
      const selfDrawn = /^minecraft\/textures\/blocks\/(reeds|sand|clay|water_still|stone|log_oak|log_birch|gravel|destroy_stage_\d+)\.png$/;
      if(!body && !asset.startsWith('gregtech/') && !selfDrawn.test(asset) && !degraded) errors.push('Missing texture '+asset);
      return route.fulfill({status:body?200:404,contentType:'image/png',body});
    }
    if(path==='/api/v1/me')return json({authenticated:true,player});
    if(path==='/api/v1/chat')return json({actor:player,result:{seq:0,messages:[]}});
    if(path==='/api/v1/player/inventory')return json({inventory});
    if(path==='/api/v1/snapshot')return json(snapshot);
    if(path==='/api/v1/actions'){
      const body=req.postDataJSON(); actions.push(body);
      if(body.type==='machine.setWorking') mill.working=body.working;
      return json({result:{working:mill.working,moved:1}});
    }
    return route.abort();
  });
  await p.goto(origin);
  await p.waitForFunction(()=>state.view3d && state.snapshot);
  // Compare decoded RGBA against the synthetic sheets.
  const pixels = await p.evaluate(async () => {
    const atlas = state.view3d.renderer.atlas;
    const blocks = {
      'm:mc_bench:top':'crafting_table_top', 'm:mc_bench:side':'crafting_table_side',
      'm:mc_bench:front':'crafting_table_front', 'm:stone_furnace:top':'furnace_top',
      'm:stone_furnace:side':'furnace_side', 'm:stone_furnace:front':'furnace_front_off',
      'm:stone_furnace:front:active':'furnace_front_on', 'platform:planks':'planks_oak',
      'platform:cobblestone':'cobblestone', 'platform:glass':'glass', 'platform:dirt':'dirt',
      'platform:glowstone':'glowstone', 'm:mc_cauldron:top':'cauldron_top',
      'm:mc_cauldron:side':'cauldron_side', 'm:mc_cauldron:inner':'cauldron_inner',
      'm:mc_cauldron:bottom':'cauldron_bottom',
    };
    const files = Object.entries(blocks).map(([key,name])=>[key,'blocks/'+name]);
    for(const name of ['normal','trapped','normal_double','trapped_double']) {
      files.push(['chest:'+name,'entity/chest/'+name]);
    }
    let count = 0;
    for(const [key,file] of files){
      const img = new Image();
      img.src = '/api/v1/artwork/texture?path=minecraft/textures/'+file+'.png';
      await img.decode();
      const {naturalWidth:w,naturalHeight:h} = img;
      const ctx = new OffscreenCanvas(w,h).getContext('2d');
      ctx.drawImage(img,0,0);
      const source = ctx.getImageData(0,0,w,h).data;
      const [x,y] = atlas.uvOf(key).map(n=>Math.floor(n*atlas.size));
      const packed = atlas.ctx.getImageData(x,y,w,h).data;
      if(!atlas.has(key) || !source.every((v,i)=>v===packed[i])) throw new Error('Atlas pixel mismatch '+key);
      count += w*h;
    }
    return count;
  });
  assert.equal(pixels, 16*16*16 + 2*64*64 + 2*128*64);
  console.log('Native atlas RGBA pixels matched:', pixels);
  await p.click('#select3d');
  await p.click('[data-work=Inspect]');
  assert.match(await p.innerText('#machines'),/240 \/ 1,024 EU/);
  assert.match(await p.innerText('#machines'),/3 \/ 20 ticks/);
  await p.click('[data-act=setWorking]');
  await p.waitForSelector('[data-act=setWorking]:enabled');
  assert.match(await p.innerText('#machines'),/恢复工作/);
  await p.click('[data-act=setWorking]');
  await p.waitForSelector('[data-act=setWorking]:enabled');
  await p.click('[data-work=Factory]');
  await p.selectOption('#dimension3d','-1');
  assert.equal(await p.evaluate(()=>state.view3d.getDimension()),-1);
  await p.click('.view3d-label');
  assert.equal(await p.locator('[data-act=setWorking]').count(),0);
  await p.selectOption('#machinePick','kiln');
  assert.equal(await p.evaluate(()=>state.view3d.getDimension()),0);
  assert.match(await p.innerText('#workFurnace'),/40 \/ 200 ticks/);
  await p.click('[data-work=Factory]');
  await p.click('#transfer3d');
  await p.selectOption('#transferFrom','mill'); await p.selectOption('#transferSlot','2:stack-1');
  await p.click('[data-node-id=box]');
  assert.equal(await p.inputValue('#transferTo'),'box');
  await p.fill('#transferCount','1');
  await p.click('#sendStack');
  await p.waitForFunction(()=>!state.busy);
  assert.deepEqual(actions,[{type:'machine.setWorking',node:'mill',expectedWorking:true,working:false},{type:'machine.setWorking',node:'mill',expectedWorking:false,working:true},{type:'inventory.move',from:'mill',fromSlot:2,expectedFrom:'stack-1',to:'box',count:1}]);
  assert.deepEqual(errors,[]);
  for (const allMissing of [false,true]) {
    degraded = true;
    if(allMissing) textures.clear();
    else {
      textures.set('minecraft/textures/blocks/crafting_table_front.png',Buffer.from('invalid PNG'));
      textures.set('minecraft/textures/entity/chest/normal_double.png',textures.get('minecraft/textures/entity/chest/trapped.png'));
    }
    await p.reload();
    await p.waitForFunction(()=>state.view3d && state.snapshot);
    assert.equal(await p.evaluate(()=>state.view3d.renderer.atlas.has('chest:normal_double')),true);
  }
  assert.deepEqual(errors,[]);
  console.log('Offline Edge passed: dimensions, read-only selection, EU, working, furnace, transfer, material failure.');
} finally {await b.close()}
