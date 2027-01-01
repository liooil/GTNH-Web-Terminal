import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

const source = readFileSync('gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/craft.js','utf8');
const output = { key:'minecraft:planks@0', item:'minecraft:planks', meta:0, label:'橡木木板', count:4 };
const batch = runs => ({...output,count:output.count*runs});
const plan = (stamp, runs=1) => ({ result:{ ready:true, planStamp:stamp, runs, perRun:output.count,
  output:batch(runs), missing:[], steps:[] } });
const advance = (ms = 0) => vi.advanceTimersByTimeAsync(ms);
beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

function deferred() {
  let resolve;
  const promise = new Promise(done => { resolve = done; });
  return { promise, resolve };
}

// The real mount, selection, timers and request handlers run against small DOM doubles.
class Element {
  children = [];
  classList = {add(){},remove(){},toggle(){}};
  setAttribute(key,value) { this[key] = value; }
  append(...items) { this.children.push(...items); }
  replaceChildren() { this.children = []; }
  closest() { return null; }
  querySelector(selector) {
    if (selector === '[aria-pressed=true]') return this.children.find(el => el['aria-pressed']==='true');
    return this[selector] ||= new Element();
  }
  get valueAsNumber() { return Number(this.value); }
  get validity() { return {valid:this.valueAsNumber >= 1 && this.valueAsNumber <= 64}; }
}

async function fixture() {
  const root = new Element(), window = {};
  runInNewContext(source,{window, document:{createElement:()=>new Element()}, availableArt:()=>false,
    setTimeout,clearTimeout});
  const get = key => root.querySelector('.craft-'+key);
  const state = {player:{uuid:'one'}, inventory:{exists:true,slots:[{stamp:'initial'}]}};
  const plans = vi.fn(async ({count})=>plan('second',count)).mockResolvedValueOnce(plan('first'));
  const action = vi.fn(async ({count})=>({executed:true,output:batch(count),minRevision:7}));
  const toast = vi.fn();
  const sync = vi.fn(async revision => {
    state.inventory.slots[0].stamp = 'updated-'+revision;
    craft.render();
    return true;
  });
  const request = async (_, body) => body.type === 'craft.search'
    ? {result:{items:[output]}} : plans(body);
  const craft = window.Craft.mount({root,state,action,sync,toast,request,locked:()=>!!state.error});
  craft.render();
  await advance();
  get('list').children[0].onclick();
  await advance();
  const execute = get('execute');
  expect(execute.disabled).toBe(false);
  return {root,state,craft,action,plans,sync,toast,execute,count:get('controls').querySelector('input'),
    status:get('status'),refresh:get('refresh'),details:get('plan')};
}

it('waits for inventory and snapshot sync, then plans exactly once and uses the fresh stamp',async()=>{
  const f = await fixture(), read = deferred();
  expect(f.root.innerHTML).toContain('合成次数');
  expect(f.root.innerHTML).not.toContain('至少新增');
  f.count.value = '2';
  f.count.oninput();
  await advance(300);
  expect(f.status.textContent).toContain('预计新增 橡木木板 ×8 · 2 次，每次 ×4');
  f.plans.mockResolvedValueOnce(plan('third',2));
  f.sync.mockImplementationOnce(()=>read.promise);
  const first = f.execute.onclick();
  await f.execute.onclick();
  expect(f.sync).toHaveBeenCalledWith(7);
  expect(f.toast).toHaveBeenCalledWith('已合成 橡木木板 ×8');
  expect(f.action).toHaveBeenCalledTimes(1);
  expect(f.count.disabled && f.execute.disabled && f.refresh.disabled).toBe(true);
  f.state.inventory.slots[0].stamp = 'two-logs-left';
  f.craft.render();
  await advance();
  expect(f.plans).toHaveBeenCalledTimes(2);
  read.resolve(true);
  await first;
  expect(f.execute.disabled).toBe(true);
  await advance();
  expect(f.status.textContent).toContain('预计新增 橡木木板 ×8');
  expect(f.execute.disabled).toBe(false);
  f.plans.mockResolvedValueOnce({result:{...plan(null,2).result,ready:false,missing:[{item:'minecraft:log',count:2}]}});
  await f.execute.onclick();
  await advance();
  expect(f.action.mock.calls.map(([a])=>[a.count,a.planStamp])).toEqual([[2,'second'],[2,'third']]);
  expect(f.plans.mock.calls.slice(1)).toEqual(Array(3).fill([{type:'craft.plan',key:output.key,count:2}]));
  expect(f.details.children[0].textContent).toBe('缺料');
  expect(f.execute.disabled).toBe(true);
  expect(f.refresh.disabled).toBe(false);
});

it.each([1,5,64])('shows the total yield for %i runs',async runs=>{
  const f=await fixture();
  f.count.value=String(runs);
  f.count.oninput();
  await advance(300);
  expect(f.plans).toHaveBeenLastCalledWith({type:'craft.plan',key:output.key,count:runs});
  expect(f.status.textContent).toContain('预计新增 橡木木板 ×'+4*runs);
  expect(f.execute.disabled).toBe(false);
});

it.each(['0','1.5','65',''])('rejects invalid run count %s before planning',async value=>{
  const f=await fixture();
  f.count.value=value;
  f.count.oninput();
  await advance(300);
  expect(f.status.textContent).toContain('合成次数');
  expect(f.execute.disabled).toBe(true);
  expect(f.plans).toHaveBeenCalledTimes(1);
});

it.each([{runs:2},{perRun:2},{runs:undefined}])('rejects an incompatible plan %o',async fields=>{
  const f=await fixture();
  f.plans.mockResolvedValueOnce({result:{...plan('bad').result,...fields}});
  f.refresh.onclick();
  await advance();
  expect(f.status.textContent).toContain('不符');
  expect(f.execute.disabled).toBe(true);
});

it('retains the requested count, and a later count edit supersedes the automatic preview',async()=>{
  const f = await fixture(), slow = deferred();
  f.count.value = '3';
  f.count.oninput();
  await advance(300);
  f.plans.mockReturnValueOnce(slow.promise).mockResolvedValueOnce(plan('edited',4));
  await f.execute.onclick();
  await advance();
  expect(f.action).toHaveBeenCalledWith({type:'craft.execute',key:output.key,count:3,planStamp:'second'});
  expect(f.plans).toHaveBeenLastCalledWith({type:'craft.plan',key:output.key,count:3});
  f.count.value = '4';
  f.count.oninput();
  await advance(300);
  slow.resolve(plan('late',3));
  await advance();
  await f.execute.onclick();
  expect(f.action).toHaveBeenLastCalledWith({type:'craft.execute',key:output.key,count:4,planStamp:'edited'});
});

it.each([504,500,0,409,'unconfirmed'])('does not automatically plan or replay after execution failure %s',async status=>{
  const f = await fixture();
  if (status==='unconfirmed') f.action.mockResolvedValueOnce({executed:false});
  else f.action.mockRejectedValueOnce(Object.assign(new Error('执行被拒绝'),{status}));
  await f.execute.onclick();
  await advance(3000);
  f.craft.render();
  await f.execute.onclick();
  expect(f.status.textContent).toContain(status===409?'合成失败':'结果未确认');
  expect(f.action).toHaveBeenCalledTimes(1);
  expect(f.plans).toHaveBeenCalledTimes(1);
  expect(f.execute.disabled).toBe(true);
});

it.each(['failed','replaced','rejected'])('requires a successful sync before replanning (%s)',async mode=>{
  const f = await fixture();
  f.sync.mockImplementationOnce(async()=>{
    if (mode==='rejected') throw new Error('offline');
    if (mode==='failed') f.state.error = '断线';
    f.craft.render();
    return false;
  });
  await f.execute.onclick();
  f.state.error = '';
  f.craft.render();
  await advance();
  expect(f.status.textContent).toContain('背包同步失败');
  expect(f.status.textContent).toContain('已合成');
  expect(f.execute.disabled).toBe(true);
  expect(f.plans).toHaveBeenCalledTimes(1);
  expect(f.action).toHaveBeenCalledTimes(1);
});

it.each(['pause','login'])('discards a pending sync after %s',async change=>{
  const f = await fixture(), read = deferred();
  f.sync.mockReturnValueOnce(read.promise);
  const submitted = f.execute.onclick();
  await advance();
  if (change==='pause') { f.state.suspended=true; f.craft.reset(); f.state.suspended=false; }
  else f.state.player = {uuid:'two'};
  f.craft.render();
  read.resolve(true);
  await submitted;
  await advance();
  expect(f.plans).toHaveBeenCalledTimes(1);
  expect(f.execute.disabled).toBe(true);
});

it.each(['missing','reused','bench','offline','changed'])('cannot execute an invalid automatic preview (%s)',async mode=>{
  const f = await fixture();
  if (mode==='bench') f.plans.mockResolvedValueOnce({result:{...plan('new').result,needsBench:true,bench:false}});
  else if (mode==='offline') f.plans.mockRejectedValueOnce(new Error('断线'));
  else if (mode==='changed') f.plans.mockImplementationOnce(async()=>{
    f.state.inventory.slots[0].stamp='moved';
    return plan('stale');
  });
  else f.plans.mockResolvedValueOnce(plan(mode==='reused'?'first':undefined));
  await f.execute.onclick();
  await advance();
  if (mode==='bench') expect(f.details.children[0].textContent).toContain('工作台');
  else expect(f.status.textContent).toMatch(/计划凭据无效|计划失败|背包已变化/);
  expect(f.execute.disabled).toBe(true);
  expect(f.refresh.disabled).toBe(false);
  f.refresh.onclick();
  await advance();
  expect(f.execute.disabled).toBe(false);
  expect(f.action).toHaveBeenCalledTimes(1);
});
