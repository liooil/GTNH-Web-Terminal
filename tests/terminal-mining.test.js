import { afterEach, beforeEach, expect, it, vi } from 'vitest';

class Element extends EventTarget {
  style = {}; dataset = {}; children = [];
  focus() {}
  getBoundingClientRect() { return {left:10, top:20, width:64, height:64}; }
  toDataURL() { return 'data:image/png;base64,fixture'; }
  getContext() { return {fillRect() {}, drawImage() {}, getImageData: () => ({data: new Uint8Array(1024).fill(255, 4)})}; }
  setAttribute(k, v) { this[k] = v; }
  append(...children) { this.children.push(...children); }
  insertBefore(child, next) { child.parent=this; this.children.splice(this.children.indexOf(next),0,child); }
  remove() { this.parent.children.splice(this.parent.children.indexOf(this),1); }
  replaceChildren(...children) { this.children = children; }
  closest() { return this.hidden; }
  setPointerCapture(id) { this.pointer = id; }
  hasPointerCapture(id) { return this.pointer === id; }
  releasePointerCapture() { this.pointer = null; }
}

beforeEach(async () => {
  vi.useFakeTimers();
  vi.resetModules();
  vi.stubGlobal('window', new EventTarget());
  vi.stubGlobal('document', Object.assign(new EventTarget(), {createElement: () => new Element(), hasFocus: () => true}));
  await import('../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/mining.js');
});
afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); });

const result = (completed = 0, progress = 0) => ({id: 'one', active:true, resource:'gravel', completed, collected:completed, progress, progressMax:24});
const emit = (target, type, pointerId = 1) => target.dispatchEvent(Object.assign(new Event(type), {pointerId}));
const advance = (ms = 0) => vi.advanceTimersByTimeAsync(ms);
function fixture(slots = []) {
  const root = new Element();
  const state = {inventory: {exists:true, slots}, player:{uuid:1}};
  const action = vi.fn(async () => result());
  const sync = vi.fn(), locked = vi.fn(() => false);
  const panel = window.Mining.mount({root, action, state, sync, locked});
  const [bar, status, zone, grid] = root.children;
  const cards = grid.children;
  const f = {bar, zone, cards, state, panel, root, status, action, sync, locked};
  // No network image ever loads. Synchronous fallback masks must be enough to play.
  function select(card) {
    f.hold = card.children[0];
    f.tools = card.children.at(-1);
    f.cracks = f.hold.children[0].children[1];
    document.elementFromPoint = () => f.hold;
    action.mockResolvedValue({...result(), resource:card.dataset.resource});
  }
  select(cards[1]);
  f.select = select;
  f.down = (clientX = 40, clientY = 40) => f.hold.onpointerdown({clientX, clientY, pointerId:1, button:0, preventDefault() {}});
  f.up = () => emit(window, 'pointerup');
  return f;
}

it('requires a hit on visible pixels, not a caption, gap, overlay or transparent pixel', async () => {
  const f = fixture();
  expect(f.root.children).toHaveLength(4);
  expect(f.cards[0].onpointerdown).toBeUndefined();
  f.down(9, 24); f.down(74, 35); f.down(10, 21);
  document.elementFromPoint = () => f.cards[0];
  f.down();
  expect(f.action).not.toHaveBeenCalled();
});

it.each([[75,44,1], [11,21,1], [30,40,0]])('cancels even with capture at %i,%i buttons=%i', async (clientX, clientY, buttons) => {
  const f = fixture();
  f.down(); await advance();
  expect(f.cracks.hidden).toBe(false);
  window.dispatchEvent(Object.assign(new Event('pointermove'), {pointerId:1,clientX,clientY,buttons}));
  expect(f.cracks.hidden).toBe(true);
  await advance(5000);
  expect(f.action.mock.calls.map(([p]) => p.type)).toEqual(['mine.start','mine.stop']);
});

it('stops on occlusion even if the pointer is stationary', async () => {
  const f = fixture();
  f.down(); await advance();
  document.elementFromPoint = () => f.cards[0];
  await advance(180);
  expect(f.action).toHaveBeenLastCalledWith({type:'mine.stop', id:'one'});
});

it('keeps keyboard activation a hold on the block and ignores repeat', async () => {
  const f = fixture();
  f.hold.onkeydown({key:' ', preventDefault() {}});
  f.hold.onkeydown({key:' ', repeat:true, preventDefault() {}});
  await advance(200);
  window.dispatchEvent(Object.assign(new Event('keyup'), {key:' '}));
  await advance(500);
  expect(f.action.mock.calls.map(([p]) => p.type)).toEqual(['mine.start','mine.heartbeat','mine.stop']);
});

it('offers starter resources and only matching unbroken backpack tools, including slot zero', async () => {
  const f = fixture([
    {item:'TConstruct:pickaxe', index:0, label:'燧石镐', stamp:'v1', count:1},
    {item:'minecraft:iron_pickaxe', index:3, count:1, durability:{remaining:0}},
    {item:'minecraft:iron_axe', index:4, count:1},
    {item:'minecraft:iron_pickaxe', index:36, count:1}
  ]);
  expect(f.cards.map(c => c.dataset.resource)).toEqual(['log','gravel','reeds','sand','dirt','clay','water','cobblestone']);
  f.select(f.cards.at(-1));
  f.down(); expect(f.action).not.toHaveBeenCalled();
  expect(f.tools.children.map(o => o.value)).toEqual(['', '0']);
  f.tools.value = '0'; f.down();
  expect(f.action).toHaveBeenCalledWith({type:'mine.start',resource:'cobblestone',seq:0,toolSlot:0,toolStamp:'v1'});
  await advance(); f.panel.reset();
  expect(f.tools.value).toBe('');
  expect(f.status.textContent).toBe('');
});

it('counts clay balls and accepts a shovel or bare hands', async () => {
  const f = fixture([
    {item:'minecraft:clay_ball', index:0, count:7},
    {item:'TConstruct:shovel', index:1, count:1}
  ]);
  await loadRegion(f);
  const card = f.cards.find(c => c.dataset.resource === 'clay');
  f.select(card);
  expect(card.children[2].textContent).toBe('黏土球 × 7');
  expect(card.children[1].textContent).toBe('黏土');
  expect(f.tools.children.map(o => o.value)).toEqual(['', '1']);
  f.action.mockResolvedValueOnce({...result(),resource:'clay'}).mockResolvedValueOnce({...result(1),resource:'clay',collected:4});
  f.down();
  expect(f.action).toHaveBeenCalledWith({type:'mine.start', resource:'clay',region:1,revision:0,seq:0});
  await advance(200);
  expect(f.status.textContent).toContain('黏土球入包 4 件');
  expect(f.sync).toHaveBeenCalledTimes(1);
  f.up();
});

it('fills one fired bucket per hold, including stacked empties, and stops on completion', async () => {
  const f = fixture([
    {item:'IguanaTweaksTConstruct:clayBucketUnfired', index:0, count:1},
    {item:'IguanaTweaksTConstruct:clayBucketWater', index:1, count:1},
    {item:'IguanaTweaksTConstruct:clayBucketFired', index:2, count:3, stamp:'v2'},
    {item:'minecraft:bucket', index:3, count:1}
  ]);
  const card = f.cards.find(c => c.dataset.resource === 'water');
  f.select(card); f.down();
  expect(card.children[2].textContent).toBe('陶制水桶 × 1');
  expect(card.children[1].textContent).toBe('水');
  expect(f.action).not.toHaveBeenCalled();
  expect(f.tools.children.map(o => o.value)).toEqual(['', '2']);
  f.action.mockResolvedValueOnce({...result(),resource:'water'}).mockResolvedValueOnce({...result(1),resource:'water', active:false, done:true});
  f.tools.value = '2'; f.down();
  await advance(1500);
  expect(f.action).toHaveBeenCalledWith({type:'mine.start', resource:'water', seq:0, toolSlot:2, toolStamp:'v2'});
  expect(f.action.mock.calls.filter(([body]) => body.type === 'mine.heartbeat')).toHaveLength(1);
  expect(f.sync).toHaveBeenCalledTimes(1);
});

it('does not advance locally, overlap pulses or restart after a release', async () => {
  const f = fixture();
  let finish;
  f.action.mockResolvedValueOnce(result()).mockResolvedValueOnce(result(0, 5))
    .mockImplementationOnce(() => new Promise(resolve => { finish = resolve; }))
    .mockResolvedValueOnce(result(2));
  f.down(); await advance(1500);
  expect(f.action).toHaveBeenCalledTimes(3);
  expect(f.cracks.src).toContain('data:image/png');
  expect(f.sync).not.toHaveBeenCalled();
  finish(result(1)); await advance(200);
  expect(f.sync).toHaveBeenCalledTimes(2);
  expect(f.status.textContent).toContain('入包 2 件');
  f.up(); await advance(5000);
  expect(f.action.mock.calls.map(([p]) => p.type)).toEqual([
    'mine.start','mine.heartbeat','mine.heartbeat','mine.heartbeat','mine.stop']);
  expect(f.cracks.hidden).toBe(true);
});

it('compensates a late start and serializes an immediate re-press', async () => {
  const f = fixture();
  let finish;
  f.action.mockImplementationOnce(() => new Promise(resolve => { finish = resolve; }));
  f.down(); f.up(); f.down();
  expect(f.action).toHaveBeenCalledTimes(1);
  finish({...result(), id:'old'}); await advance(200);
  expect(f.action.mock.calls.map(([p]) => p)).toEqual([
    {type:'mine.start',resource:'gravel',seq:0}, {type:'mine.stop',id:'old'},
    {type:'mine.start',resource:'gravel',seq:0}, {type:'mine.heartbeat',id:'one',seq:1}]);
  f.up();
});

it.each(['blur','pagehide','visibilitychange','lostpointercapture','pointercancel','reset','lock','account','hidden'])('stops on %s and never resumes from a stale heartbeat', async reason => {
  const f = fixture();
  let finish;
  f.action.mockResolvedValueOnce(result()).mockImplementationOnce(() => new Promise(resolve => { finish = resolve; }));
  f.down(); await advance(200);
  emit(window, 'pointerup', 2);
  expect(f.action).toHaveBeenCalledTimes(2);
  if (reason === 'reset') f.panel.reset();
  else if (reason === 'lock') f.locked.mockReturnValue(true);
  else if (reason === 'account') f.state.player = {uuid:2};
  else if (reason === 'hidden') f.root.hidden = true;
  else if (reason === 'visibilitychange') { document.hidden = true; emit(document, reason); }
  else emit(reason === 'lostpointercapture' ? f.hold : window, reason);
  f.panel.render();
  finish(result(1)); await advance(5000);
  const mutations = f.action.mock.calls.map(([p]) => p).filter(p => p.type !== 'mine.list');
  expect(mutations.map(p => p.type)).toEqual(['mine.start','mine.heartbeat','mine.stop']);
  expect(mutations.at(-1)).toEqual({type:'mine.stop',id:'one'});
  expect(f.hold.pointer).toBeNull();
  expect(f.cracks.hidden).toBe(true);
  if (reason === 'account') expect(f.sync).not.toHaveBeenCalled();
  else expect(f.sync).toHaveBeenCalledTimes(1);
});

it('stops permanently after breakage or a rejected request, refreshing the inventory', async () => {
  const f = fixture();
  f.action.mockResolvedValueOnce(result()).mockResolvedValueOnce({...result(1),done:true,active:false,reason:'损坏'});
  f.down(); await advance(2000);
  expect(f.status.textContent).toContain('损坏');
  f.action.mockResolvedValueOnce(result()).mockRejectedValueOnce(new Error('背包已满'));
  f.down(); await advance(2000);
  expect(f.status.textContent).toContain('背包已满');
  expect(f.sync).toHaveBeenCalledTimes(2);
  expect(f.action).toHaveBeenCalledTimes(6);
});

const region = {number:1, revision:0, depth:1, down:'石头', along:{1:'黄铜矿'}, exposed:0, outcrops:[],
  surface:{clay:2,'log:0':3,reeds:0},biome:'普通森林'};
async function loadRegion(f) {
  f.action.mockResolvedValueOnce({latest:1,records:[region]}).mockResolvedValueOnce(region);
  f.panel.render();
  await advance();
  f.action.mockClear();
}

it('keeps limited cards disabled before exploration and submits one CAS request for a double click', async () => {
  const f = fixture();
  for (const index of [0,2,5]) expect(f.cards[index].children[0].disabled).toBe(true);
  f.action.mockResolvedValueOnce({latest:0,records:[]});
  f.panel.render(); await advance();
  const button = f.bar.children[0].children[0];
  f.action.mockResolvedValueOnce(region).mockResolvedValueOnce({latest:1,records:[region]});
  button.onclick(); button.onclick();
  await advance();
  expect(f.action.mock.calls.map(([body]) => body)).toEqual([
    {type:'mine.list'}, {type:'mine.explore',latest:0}, {type:'mine.list'}]);
  expect(f.cards[2].children[0].disabled).toBe(true);
  f.select(f.cards[0]); f.down();
  expect(f.action).toHaveBeenLastCalledWith({type:'mine.start',resource:'log',seq:0,wood:0,region:1,revision:0});
  f.up(); await advance();
});

it('holds for one shaft step, releases and revisits the next exposed side without auto-drilling', async () => {
  const f = fixture([{item:'minecraft:iron_pickaxe',stamp:'A',count:1,index:0}]);
  await loadRegion(f);
  const [,revisit,card] = f.zone.children;
  f.select(card);
  f.tools.value = '0';
  const advanced = {...region,depth:2,path:['铁','石头'],revision:1,down:'黄铁矿',along:{1:'黄铜矿',2:'石头'}};
  f.action.mockResolvedValueOnce({...result(),resource:'dig'})
    .mockResolvedValueOnce({...result(1),resource:'dig',region:advanced,last:'圆石 ×1'});
  f.down(); await advance(185);
  expect(f.action.mock.calls[0][0]).toMatchObject({face:'down',toolSlot:0,revision:0});
  expect(card.children[1].textContent).toBe('黄铁矿');
  f.up(); await advance(2000);
  expect(f.status.textContent).toContain('圆石 ×1');
  expect(revisit.children[1].textContent).toContain('孔内 铁 · 沿层 黄铜矿');
  revisit.value='1';revisit.onchange();
  expect(card.children[1].textContent).toBe('黄铜矿');
  expect(f.action.mock.calls).toHaveLength(3);
  f.down(); await advance();
  expect(f.action).toHaveBeenLastCalledWith({type:'mine.start',resource:'dig',face:'along',
    level:1,region:1,revision:1,toolSlot:0,toolStamp:'A',seq:0});
  f.up(); await advance();
});

it('ignores previous account reads and prevents deletion while a surface ore is held', async () => {
  const f = fixture([{item:'minecraft:iron_pickaxe',stamp:'B',count:1,index:0}]);
  const exposed = {...region, exposed:2,outcrops:[{key:'out:Iron',label:'铁',count:2}]};
  f.action.mockResolvedValueOnce({latest:1,records:[exposed]}).mockResolvedValueOnce(exposed);
  f.panel.render();await advance();
  const card = f.cards[0];
  f.select(card);f.tools.value='0';f.tools.onchange();f.down();await advance();
  expect(f.action).toHaveBeenLastCalledWith(expect.objectContaining({face:'out:Iron'}));
  const [, ,refresh,remove] = f.bar.children[1].children;
  expect(remove.disabled).toBe(true);
  f.up();await advance();
  let resolve;
  f.action.mockImplementationOnce(()=>new Promise(r=>{resolve=r;}));
  refresh.onclick();await advance();
  f.state.player={uuid:2};f.panel.reset();
  resolve({latest:1,records:[exposed]});await advance();
  expect(f.zone.hidden).toBe(true);
  expect(f.cards.some(c=>c.dataset.face)).toBe(false);
  expect(f.bar.children[1].children[0].children).toHaveLength(0);
});

it('binds each outcrop to its face, retains the held node and uses only authoritative counts',async()=>{
  const f=fixture([{item:'minecraft:iron_pickaxe',index:0,stamp:'A',count:1,durability:{remaining:8,max:10}}]);
  const ore={key:'out:~Coal',label:'贫瘠煤',count:2}, other={key:'out:Tin',label:'锡',count:1};
  const initial={...region,outcrops:[ore,other],exposed:3};
  f.action.mockResolvedValueOnce({latest:1,records:[initial]}).mockResolvedValueOnce(initial);
  f.panel.render();await advance();
  expect(f.zone.children).toHaveLength(3);
  expect(f.bar.children[0].children[1].textContent).toBe('');
  const [coal,tin]=f.cards;
  expect(coal.dataset.face).toBe(ore.key);
  expect(coal.children[2].textContent).toBe('可采 2');
  f.select(coal);
  expect(f.hold.disabled).toBe(true);
  expect(f.tools.children[1].textContent).toContain('8/10');
  f.tools.value='0'; f.tools.onchange();
  expect(tin.children.at(-1).value).toBe('');
  f.action.mockResolvedValueOnce({...result(),resource:'dig'})
    .mockResolvedValueOnce({...result(1),resource:'dig',region:{...initial,revision:1,outcrops:[{...ore,count:1},other]}})
    .mockResolvedValueOnce({...result(2),resource:'dig',active:false,done:true,region:{...initial,revision:2,outcrops:[other]}});
  f.down();await advance();
  expect(f.action).toHaveBeenLastCalledWith({type:'mine.start',resource:'dig',face:ore.key,level:0,region:1,revision:0,seq:0,toolSlot:0,toolStamp:'A'});
  expect(tin.children.at(-1).disabled).toBe(true);
  expect(f.cracks.hidden).toBe(false);
  await advance(180);
  expect(f.cards[0]).toBe(coal);
  expect(coal.children[2].textContent).toBe('可采 1');
  await advance(180);
  expect(coal.children[2].textContent).toBe('已采完');
  expect(f.hold.disabled && f.tools.disabled && f.cracks.hidden).toBe(true);
  expect(f.sync).toHaveBeenCalledTimes(2);
  f.select(tin);f.tools.value='0';f.tools.onchange();f.down();await advance();
  expect(f.action).toHaveBeenLastCalledWith(expect.objectContaining({face:other.key,revision:2}));
  f.up();await advance();
});
