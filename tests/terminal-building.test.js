import { beforeAll, afterAll, describe, expect, it, vi } from 'vitest';
import { buildTerminalScene } from '../src/terminal/adapter';
import { Renderer } from '../src/render/renderer';

beforeAll(async () => {
  vi.stubGlobal('window', {confirm: () => true});
  vi.stubGlobal('Option', class { constructor(_, value) { this.value = value; } });
  await import('../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/building.js');
});
afterAll(() => vi.unstubAllGlobals());

function fixture() {
  const controls = {};
  const root = { querySelector(selector) {
    const id = selector.slice('.bld-'.length);
    return controls[id] ??= { classList:{toggle() {}}, value:({mode:'place',plan:'bench',x:'1',z:'1'})[id],
      options: {}, dataset: {},
      querySelector(key) { return this.options[key] ??= {disabled:false}; },
      replaceChildren(first) { this.value = first?.value || ''; } };
  }};
  const view = { setPlacement: vi.fn(), setPreview: vi.fn() };
  const state = {view3d:view, player:{uuid:'a'}, inventory:{exists:true, slots:[{stamp:'1',count:1}]},
    snapshot:{nodes:[],platforms:[{dim:0,cx:-2,cz:0,torches:[{x:3,z:3}]}]} };
  const request = vi.fn(async (_, body) => ({result:{ remove:false, ...body, canBuild:true,
    materials:[{name:'工作台',need:1,have:1,missing:0}] }}));
  const action = vi.fn(async () => ({minRevision:9})), sync = vi.fn();
  const panel = window.Building.mount({root,state,request,action,sync,locked:()=>false,toast:vi.fn(),openMap:async()=>view});
  return Object.assign(controls, { state, view, request, action, sync, panel });
}

function smeltery(body, fuelCheck, canBuild = true) {
  const blocks = [['smeltery',0,1,0],['tank',-1,1,1],['drain',1,1,1],['brick',0,0,1],
    ['brick',0,1,2],['faucet',2,1,1],['basin',2,0,1]].map(([kind,x,y,z]) =>
    ({kind,x:body.x+x,y:body.y+y,z:body.z+z}));
  return {result:{...body,y:201,blocks,remove:false,canBuild,fuelCheck,
    materials:[{name:'控制器',need:1,have:+canBuild,missing:+!canBuild}], reason:canBuild?'':'缺控制器'}};
}

function foundryFixture() {
  const f = fixture();
  f.plan.value = 'smeltery'; f.plan.onchange();
  f.x.value = '6'; f.z.value = '5';
  return f;
}

describe('smeltery preflight', () => {
  it('shows the candidate independently of missing materials and ignores late replies', async () => {
    const f = foundryFixture();
    let late;
    f.request.mockImplementationOnce((_,b)=>new Promise(resolve=>{
      late=()=>resolve(smeltery(b,{source:'none',backpackFuel:true}));
    })).mockImplementationOnce(async (_,b)=>smeltery(b,{source:'candidate',backpackFuel:false},false));
    f.check.onclick(); f.x.value='7'; f.x.onchange(); f.check.onclick(); await Promise.resolve();
    late(); await Promise.resolve(); f.panel.render();
    expect(f.condition.textContent).toContain('候选岩浆源');
    expect(f.detail.textContent).toContain('不保证');
    expect(f.note.textContent).toBe('缺控制器');
    expect(f.submit.disabled).toBe(true);
    expect(f.request).toHaveBeenCalledTimes(2);
  });

  it('requires explicit consent tied to one quote and one unchanged inventory', async () => {
    const f = foundryFixture();
    f.request.mockImplementation(async (_,b)=>smeltery(b,{source:'none',backpackFuel:false}));
    f.check.onclick(); await Promise.resolve();
    expect(f.risk.hidden).toBe(false);
    expect(f.submit.disabled).toBe(true);
    await f.submit.onclick(); expect(f.action).not.toHaveBeenCalled();
    f.accept.checked=true; f.accept.onchange(); f.panel.render();
    expect(f.submit.disabled).toBe(false);
    f.state.inventory.slots[0].stamp='new'; f.panel.render();
    expect(f.fuel.hidden).toBe(true);
    f.check.onclick(); await Promise.resolve();
    expect(f.accept.checked).toBe(false);
    f.accept.checked=true; f.accept.onchange();
    const confirm = vi.spyOn(window,'confirm').mockReturnValueOnce(false);
    try {
      await f.submit.onclick(); expect(f.action).not.toHaveBeenCalled();
      expect(confirm.mock.lastCall[0]).toContain('网页不能拆炉');
      await f.submit.onclick();
      expect(f.action).toHaveBeenCalledWith(expect.objectContaining({
        type:'build.place',y:200,expectedLavaSource:'none',confirmNoFuel:true
      }));
    } finally { confirm.mockRestore(); }
  });

  it.each([{source:'candidate',backpackFuel:false},{source:'none',backpackFuel:true},undefined])(
    'allows usable fuel and legacy quotes without sending a risk override (%j)', async check => {
      const f = foundryFixture();
      f.request.mockImplementation(async (_,b)=>smeltery(b,check));
      f.check.onclick(); await Promise.resolve();
      expect(f.risk.hidden).toBe(true);
      if (check?.backpackFuel) expect(f.condition.textContent).toContain('背包有可用燃料');
      await f.submit.onclick();
      expect(f.action.mock.lastCall[0]).toEqual({type:'build.place',blueprint:'smeltery',x:-26,y:200,z:5,
        facing:'north',...(check ? {expectedLavaSource:check.source} : {})});
    });

  it('fails closed for unavailable, malformed and rejected checks', async () => {
    const f = foundryFixture();
    f.request.mockImplementationOnce(async (_,b)=>smeltery(b,{source:'unavailable'}))
      .mockImplementationOnce(async (_,b)=>smeltery(b,{source:'none',backpackFuel:'false'}))
      .mockRejectedValueOnce(Object.assign(new Error('未加载'),{status:403}));
    for (let i=0;i<3;i++) {
      f.check.onclick(); await Promise.resolve();
      expect(f.condition.textContent).toContain('无法检查');
      expect(f.submit.disabled).toBe(true);
    }
    expect(f.note.textContent).toContain('未加载');
  });

  it('shows only reported furnace outputs and burn time, even on a shortage', async () => {
    const f = fixture(); f.plan.value='furnace'; f.plan.onchange();
    f.request.mockImplementation(async (_,body)=>({result:{...body,remove:false,canBuild:false,materials:[],
      furnaceCheck:{available:true,oakBurnTicks:123,cobblestone:{label:'石头',count:2}}}}));
    f.check.onclick(); await Promise.resolve();
    expect(f.condition.textContent).toContain('123 tick');
    expect(f.detail.textContent).toContain('石头 ×2');
    expect(f.detail.textContent).toContain('陶桶坯 → 未找到炉方');
  });
});

describe('workshop building', () => {
  it('prevents single-block removal of the two-layer smeltery', () => {
    const f = fixture();
    f.plan.value = 'smeltery'; f.plan.onchange(); f.panel.render();
    expect(f.mode.querySelector('[value=remove]').disabled).toBe(true);
    f.plan.value = 'bench'; f.plan.onchange(); f.panel.render();
    expect(f.mode.querySelector('[value=remove]').disabled).toBe(false);
  });
  it('previews all orientations locally and preserves the chosen anchor across polls', async () => {
    const f = fixture();
    f.plan.value = 'workshop'; f.plan.onchange(); await f.map.onclick();
    const map = f.view.setPlacement.mock.calls[0][0];
    map.hover({x:-25,z:7});
    for (const [x,z] of [[-22,7],[-25,10],[-28,7],[-25,4]]) {
      const preview = f.view.setPreview.mock.lastCall[0];
      expect(preview.blocks.map(b=>b.kind)).toEqual(['bench','furnace','chest','chest']);
      expect(preview.blocks.at(-1)).toMatchObject({x,z});
      map.rotate();
    }
    expect(f.request).not.toHaveBeenCalled();
    map.pick({x:-25,z:7}); await Promise.resolve();
    map.hover({x:-20,z:9}); f.panel.render(); f.panel.render();
    expect(f.request).toHaveBeenCalledTimes(1);
    expect(f.view.setPreview.mock.lastCall[0].mode).toBe('place');
    await f.submit.onclick();
    expect(f.action).toHaveBeenCalledWith({type:'build.place',blueprint:'workshop',facing:'north',x:-25,y:200,z:7});
    expect(f.sync).toHaveBeenCalledWith(9);
    f.panel.reset(); expect(f.view.setPlacement).toHaveBeenLastCalledWith(null);
  });

  it('keeps a pinned draft across dock tabs and temporarily releases the canvas for transfer', async () => {
    const f = fixture();
    await f.panel.begin('place');
    const handlers = f.view.setPlacement.mock.lastCall[0];
    handlers.pick({x:-25,z:7});
    await Promise.resolve();
    const point = f.point.textContent;
    f.panel.suspend(true);
    expect(f.view.setPlacement).toHaveBeenLastCalledWith(null);
    f.panel.render();
    f.panel.suspend(false);
    await f.panel.begin();
    expect(f.view.setPlacement).toHaveBeenLastCalledWith(handlers);
    expect(f.point.textContent).toBe(point);
    expect(f.view.setPreview.mock.lastCall[0].mode).toBe('place');
    expect(f.request).toHaveBeenCalledTimes(1);
    await f.panel.begin('remove');
    expect(f.mode.value).toBe('remove');
    expect(f.submit.disabled).toBe(true);
    expect(f.view.setPreview).toHaveBeenLastCalledWith(null);
    expect(f.action).not.toHaveBeenCalled();
    f.panel.stopPlacement();
    expect(f.view.setPlacement).toHaveBeenLastCalledWith(null);
  });

  it('rejects torches, footprint overflow and expired quotes', async () => {
    const f = fixture();
    f.plan.value = 'double_chest';
    f.x.value = '2'; f.z.value = '3'; f.check.onclick();
    f.x.value = '14'; f.check.onclick();
    expect(f.request).not.toHaveBeenCalled();
    f.x.value = '5'; f.check.onclick(); await Promise.resolve();
    expect(f.submit.disabled).toBe(false);
    f.state.inventory.slots[0].stamp = 'changed'; f.panel.render();
    await f.submit.onclick(); expect(f.action).not.toHaveBeenCalled();
  });

  it('prevents a rejected quote from sending a write and clears previews after closing the map', async () => {
    const f = fixture(); await f.map.onclick();
    f.request.mockImplementationOnce(async (_, body) => ({result:{...body, remove:false,canBuild:false,reason:'材料不足',materials:[]}}));
    f.view.setPlacement.mock.calls[0][0].pick({x:-31,z:1}); await Promise.resolve();
    expect(f.note.textContent).toBe('材料不足');
    await f.submit.onclick(); expect(f.action).not.toHaveBeenCalled();
    f.state.view3d = null; f.panel.render();
    expect(f.view.setPlacement).toHaveBeenLastCalledWith(null);
  });

  it('keeps removal quote-only until confirmation and ignores late responses', async () => {
    const f = fixture(); let release;
    f.request.mockImplementationOnce(()=>new Promise(resolve=>{ release = resolve; }));
    f.check.onclick(); f.mode.value = 'remove'; f.mode.onchange(); await Promise.resolve();
    release({result:null}); await Promise.resolve();
    expect(f.request.mock.lastCall[1]).toMatchObject({type:'build.quote',remove:true});
    expect(f.action).not.toHaveBeenCalled(); await f.submit.onclick();
    expect(f.action).toHaveBeenCalledWith({type:'build.remove',blueprint:'bench',x:-31,y:200,z:1,facing:'north'});
  });

  it('uses actual negative chunk offsets, world facing and clears the temporary mesh', () => {
    const scene = buildTerminalScene({nodes:[{id:'f',dim:0,x:-29,z:4,y:200,kind:'machine',visualType:'furnace',facing:'north'}]},0);
    expect(scene.origin).toEqual({x:-32,z:0});
    expect(scene.state.nodes[0]).toMatchObject({x:3,y:4,rot:2});
    const renderer = Object.assign(Object.create(Renderer.prototype), {
      upload: (_,data) => data, atlas:{uvOf:()=>[0,0,1,1],has:()=>true},
    });
    renderer.setBlueprint([{x:3,y:4,visual:scene.visuals.get('f')}],2,'remove');
    expect(renderer.blueprintBuf.slice(0,3)).toEqual([3,4,1]);
    renderer.setBlueprint([],0,'plan'); expect(renderer.blueprintBuf).toEqual([]);
  });
});
