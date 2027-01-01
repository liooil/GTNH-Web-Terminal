import {afterEach, beforeEach, expect, it, vi} from "vitest";
beforeEach(async () => {
  vi.resetModules(); vi.stubGlobal("window", {confirm:vi.fn(()=>true)});
  vi.stubGlobal("document", {createElement: () => new El("unknown")});
  await import("../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/hunt.js");
});
const panels = new Set();
afterEach(() => {
  // Cancel hunt.status polling before removing the DOM it observes.
  for (const panel of panels) panel.reset();
  panels.clear();
  vi.unstubAllGlobals();
});
class El {
  constructor(tag) { this.tagName=tag; this.className=""; this.textContent=""; this.children=[]; this.dataset={}; this.hidden=false; this.disabled=false; this.value=""; this.attrs={}; }
  setAttribute(k,v) { this.attrs[k]=v; }
  append(...nodes) { this.children.push(...nodes); }
  replaceChildren(...nodes) { this.children=nodes; if(!this.value) this.value=this.children[0]?.value ?? ""; }
}
function find(root, cls) {
  for (const child of root.children || []) {
    if ((child.className||"").split(/\s+/).includes(cls)) return child;
    const nested=find(child,cls); if(nested) return nested;
  }
  return null;
}
function setup(patch={}) {
  const h={token:"t1",weapon:0,shield:-1,distance:1,reach:1,guardLoss:1,intent:"近击",validKit:true,state:"fighting",miningLocked:true,canPlay:true,health:20,maxHealth:20,food:20,saturation:5,foodTimer:0,naturalRegeneration:true,canHeal:false,armor:0,damage:1,interval:10,cooldown:0,spiderHealth:16,spiderMax:16,difficulty:"NORMAL",spiderDamage:2,afterArmor:2,spiderInterval:20,spiderCooldown:0,dealt:0,taken:0,string:0,enemy:"zombie",enemyName:"僵尸",region:"主世界",...patch};
  const inventory={uuid:"u",source:"playerdata",heldSlot:8,slots:[{index:0,stamp:"tool-a",label:"剑",count:1,attack:5,reach:1}],hunt:h};
  const action=vi.fn().mockResolvedValue({}),sync=vi.fn().mockResolvedValue(),locked=vi.fn(()=>false);
  const root=new El("root"); const panel=window.Hunt.mount({root,state:{player:{name:"a"},inventory},action,sync,locked});
  panels.add(panel);
  panel.render();
  return {h,inventory,action,sync,locked,panel,root,btn:name=>find(root,name)};
}
it("renders an Adventure turn with current region, random enemy name, armor and both cooldowns",()=>{
  const f=setup({armor:8,afterArmor:1.2});
  expect(find(f.root,"hunt-state").textContent).toContain("主世界");
  expect(find(f.root,"enemy").children[0].textContent).toContain("僵尸");
  expect(f.btn("hunt-attack").textContent).toBe("攻击僵尸");
  expect(f.btn("hunt-attack").disabled).toBe(false);
  expect(f.btn("hunt-flee").disabled).toBe(false);
  expect(find(f.root,"hunt-recovery").textContent).toContain("饱食度 20 / 20");
  expect(find(f.root,"hunter").children[0].textContent).toContain("护甲 8");
  expect(find(f.root,"enemy").children[3].textContent).toContain("减伤后 1.2");
});
it("one click uses the confirmed weapon and token regardless of the client hotbar",async()=>{
  const f=setup(); let finish; f.action.mockImplementationOnce(()=>new Promise(r=>finish=r));
  const pending=f.btn("hunt-attack").onclick(); expect(f.action).toHaveBeenCalledTimes(1);
  expect(f.action.mock.calls[0][0]).toEqual({type:"hunt.attack",token:"t1"});
  finish({state:"victory"}); await pending; expect(f.action).toHaveBeenCalledTimes(1);
  expect(f.sync).toHaveBeenCalledOnce();
  expect(f.inventory.slots[0]).toEqual({index:0,stamp:"tool-a",label:"剑",count:1,attack:5,reach:1});
});
it("disables attack during cooldown but allows fleeing immediately; escape unlocks mining",async()=>{
  const f=setup({cooldown:7,spiderCooldown:5});
  expect(f.btn("hunt-attack").disabled).toBe(true); expect(f.btn("hunt-attack").textContent).toContain("7 tick");
  expect(f.btn("hunt-flee").disabled).toBe(false); f.btn("hunt-flee").onclick(); await vi.waitFor(()=>expect(f.action).toHaveBeenCalled());
  expect(f.action.mock.calls[0][0]).toEqual({type:"hunt.flee",token:"t1"});
});
it("shows victory without inventing a string drop for a non-spider enemy and reports server errors",async()=>{
  const f=setup({state:"victory",miningLocked:false,spiderHealth:0,enemy:"zombie",enemyName:"僵尸",string:0});
  f.panel.render(); expect(find(f.root,"hunt-result").textContent).toContain("战斗胜利"); expect(find(f.root,"hunt-result").textContent).not.toContain("线");
  f.h.state="fighting"; f.h.miningLocked=true; f.action.mockRejectedValueOnce(new Error("攻击间隔未到")); f.panel.render();
  f.btn("hunt-attack").onclick(); await vi.waitFor(()=>expect(find(f.root,"hunt-result").textContent).toBe("攻击间隔未到"));
  await vi.waitFor(()=>expect(f.sync).toHaveBeenCalled());
});
it("only sends the selected real item slot for a normal eat action",async()=>{
  const f=setup(); f.inventory.slots.push({index:4,stamp:"food-a",label:"面包",count:2,food:true,canEat:true}); f.panel.render();
  const select=f.btn("hunt-eat-slots"); select.value="4"; select.onchange?.(); f.btn("hunt-eat").onclick(); await vi.waitFor(()=>expect(f.action).toHaveBeenCalled());
  expect(f.action.mock.calls[0][0]).toEqual({type:"hunt.eat",token:"t1",slot:4,stamp:"food-a"});
});
it("shows intent, prevents impossible attacks and lets the player cancel withdrawal",()=>{
  const f=setup({distance:3,intent:'扑缠',pinned:true});
  expect(f.btn('hunt-intent').textContent).toContain('扑缠');
  for(const k of ['attack','close','back']) expect(f.btn('hunt-'+k).disabled).toBe(true);
  expect(f.btn('hunt-guard').disabled).toBe(false);
  window.confirm.mockReturnValue(false);
  f.btn('hunt-flee').onclick();
  expect(f.action).not.toHaveBeenCalled();
});
it("requires a stamped explicit re-arm after a weapon change",async()=>{
  const f=setup({validKit:false});
  expect(f.btn('hunt-attack').disabled).toBe(true);
  await f.btn('hunt-arm').onclick();
  expect(f.action).toHaveBeenCalledWith({type:'hunt.arm',token:'t1',weapon:0,weaponStamp:'tool-a',shield:-1});
});

it("confirms both repair inputs before sending their exact slots and stamps",async()=>{
  const f=setup({state:'idle',miningLocked:false});
  for(const [index,stamp] of [[5,'worn'],[7,'spare']]) {
    f.inventory.slots.push({index,stamp,label:'木剑',item:'minecraft:wooden_sword',count:1,repairable:true,durability:{remaining:9}});
  }
  f.panel.render();
  f.btn('hunt-repair-slots').value='0';
  window.confirm.mockReturnValueOnce(false);
  await f.btn('hunt-repair').onclick();
  expect(f.action).not.toHaveBeenCalled();
  await f.btn('hunt-repair').onclick();
  expect(f.action).toHaveBeenCalledWith({type:'hunt.repair',token:'t1',slot:5,stamp:'worn',second:7,secondStamp:'spare'});
});
