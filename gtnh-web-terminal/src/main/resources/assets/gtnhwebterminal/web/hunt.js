(function () {
  'use strict';
  const number = value => String(Math.round(value * 100) / 100);
  const levels = {PEACEFUL:'和平', EASY:'简单', NORMAL:'普通', HARD:'困难'};
  const roles = ['靴子','护腿','胸甲','头盔'];
  const phase = {idle:'准备冒险', scout:'侦察完成', fighting:'战斗中', victory:'胜利', defeat:'战败', fled:'已撤离'};
  function el(tag, cls, text = '') {
    const e = document.createElement(tag);
    e.className = cls;
    e.textContent = text;
    return e;
  }
  function mount({root, state, sync, locked, action}) {
    let pending = false, generation = 0, timer;
    const message = el('div', 'hunt-result');
    message.setAttribute('role','status');
    const banner = el('strong','hunt-state');
    const row = el('div','hunt-vs');
    function fighter(cls) {
      const box = el('section', 'hunt-side ' + cls), title = el('b',''), hp = el('span','hunt-hp');
      const bar = el('progress',''), stats = el('div',''), tempo = el('small','');
      box.append(title, hp, bar, stats, tempo);
      row.append(box);
      return (name, health, max, detail, interval, remaining) => {
        title.textContent = name;
        hp.textContent = '生命 ' + number(health) + ' / ' + number(max);
        bar.setAttribute('aria-label',name + '生命');
        bar.max = max;
        bar.value = health;
        stats.textContent = detail;
        tempo.textContent = '间隔 ' + interval + ' tick · ' + (remaining ? '冷却剩余 ' + remaining + ' tick' : '就绪');
      };
    }
    const player = fighter('hunter'), enemy = fighter('enemy');
    const note = el('p','hunt-note'), intent=el('div','hunt-intent');
    const route=el('select','hunt-route');
    route.setAttribute('aria-label','侦察路线');
    ['林缘 · 距 2 · 僵尸与蜘蛛','废矿 · 距 3 · 蜘蛛与弓手','断壁遗迹 · 距 4 · 远射与闪现'].forEach((label,i)=>{
      const opt=el('option','',label); opt.value=String(i);route.append(opt);
    });
    const recovery = el('p','hunt-recovery');
    function button(key, label) {
      const b = el('button','hunt-' + key,label);
      b.type = 'button';
      b.onclick = () => { if (!b.disabled) return send(key); };
      return b;
    }
    const moves=el('div','hunt-moves'), actions={};
    for(const [key,label] of Object.entries({start:'侦察',engage:'迎战',ambush:'伏击 · 贴身',attack:'攻击',draw:'拉弓',
        close:'进逼',back:'后退',guard:'防守',flee:'撤离',collect:'领取战利品'})){
      actions[key]=button(key,label);moves.append(actions[key]);
    }
    const {start,attack,flee}=actions;
    const arm=button('arm','确认装备'), weapons=el('select','hunt-weapons'),guard=el('select','hunt-shield');
    weapons.setAttribute('aria-label','冒险武器');guard.setAttribute('aria-label','冒险盾牌');
    const loadout=el('div','hunt-loadout');
    loadout.append(weapons,guard,arm);
    const wear=s=>s?.durability?' · 耐久 '+s.durability.remaining+'/'+s.durability.max:'';
    function list(select,slots,label,active){
      const key=JSON.stringify([active,...slots.map(s=>[s.index,s.stamp])]);
      if(key===select.dataset.key)return;
      select.dataset.key=key;
      const empty=el('option','',label);empty.value='-1';
      select.replaceChildren(empty,...slots.map(s=>{
        const o=el('option','','#'+s.index+' '+(s.label||s.item)+wear(s)+(s.attack?
          ' · 攻 '+number(s.attack)+' / 距 '+s.reach:' · 挡 '+s.block));
        o.value=String(s.index);return o;
      }));
      select.value=String(slots.some(s=>s.index===active)?active:-1);
    }
    weapons.onchange=guard.onchange=()=>render();
    const kit = el('div','hunt-kit');
    function picker(key, label, title) {
      const wrap = el('div','hunt-pick'), select = el('select','hunt-' + key + '-slots'), btn = button(key,label);
      select.setAttribute('aria-label',title);
      wrap.append(select,btn);
      kit.append(wrap);
      return {select,btn};
    }
    const food = picker('eat','吃一个','选择背包食物');
    const gear = picker('equip','穿戴','选择背包盔甲');
    const worn = picker('unequip','卸下','选择已穿盔甲');
    const repair=picker('repair','合修两件','选择要消耗的两件同类装备');
    let pairs=[];
    const hint=el('small','hunt-note','工坊可补做剑盾，背包有两件同类、无标签的可修装备时可合修。武器与盾牌需确认才生效。穿甲、换武器和进食都耗一回合。拉弓后下一步须放箭。');
    root.replaceChildren(banner,route,row,intent,note,moves,message,loadout,recovery,kit,hint);

    function choices(picker, slots, empty, blocked) {
      const {select,btn} = picker;
      const signature = JSON.stringify(slots.map(s=>[s.index,s.stamp,s.label]));
      if (signature !== picker.signature) {
        picker.signature = signature;
        const last = select.value;
        const options = slots.map(s => {
          const position = s.section === 'armor' ? roles[s.index - state.inventory.armorStart] : '#' + s.index;
          const opt = el('option','', position + ' · ' + (s.label || s.item) + ' ×' + s.count + wear(s));
          opt.value = String(s.index);
          return opt;
        });
        select.replaceChildren(...(slots.length ? options : [el('option','',empty)]));
        select.value = options.find(o=>o.value === last)?.value ?? options[0]?.value ?? '';
      }
      select.disabled = btn.disabled = blocked || !slots.length;
    }
    const selected = picker => state.inventory.slots.find(s=>String(s.index) === picker.select.value);
    food.select.onchange = () => render();
    function render() {
      clearTimeout(timer);
      const bag = state.inventory, h = bag?.hunt;
      const busy = pending || locked(), blocked = busy || !h?.canPlay;
      if(!h){
        note.textContent=intent.textContent=message.textContent=recovery.textContent='';
        banner.textContent='等待同步角色状态';
        row.hidden=kit.hidden=loadout.hidden=moves.hidden=route.hidden=true;
        start.disabled=true;
        return;
      }
      row.hidden=kit.hidden=loadout.hidden=moves.hidden=false;
      const fight=h.state==='fighting', scout=h.state==='scout', free=!fight&&!scout;
      const find=i=>bag.slots.find(s=>s.index===i), weapon=find(h.weapon), shield=find(h.shield);
      const cooling=h.cooldown>0, stale=h.validKit===false, noTurn=blocked||cooling||stale;
      const desc=s=>s?'#'+s.index+' '+(s.label||s.item)+wear(s):'空手';
      const equipped=bag.slots.filter(s=>s.index<36&&s.count);
      list(weapons,equipped.filter(s=>s.attack>0),'空手 · 攻 1',h.weapon);
      list(guard,equipped.filter(s=>s.block>0),'不举盾',h.shield);
      const twoHands=find(+weapons.value)?.reach>1;
      if(twoHands)guard.value='-1';
      arm.disabled=weapons.disabled=blocked||(fight&&cooling);
      guard.disabled=arm.disabled||twoHands;
      arm.textContent=fight?'换装 · 1 回合':'确认装备';
      route.hidden=!free||!!h.pendingLoot;
      route.disabled=busy;
      for(const [key,btn] of Object.entries(actions)){
        btn.hidden=key==='start'?!free||!!h.pendingLoot:key==='collect'?!h.pendingLoot:key==='flee'?free:
          ['engage','ambush'].includes(key)?!scout:!fight||(key==='draw'&&(!h.bow||h.drawn));
        btn.disabled=noTurn;
      }
      start.disabled=blocked||!free||cooling||h.health<=1||h.difficulty==='PEACEFUL';
      start.textContent=cooling?'休整 '+h.cooldown+' tick':'侦察';
      actions.collect.disabled=blocked;
      actions.ambush.disabled ||= h.food<7;
      actions.close.disabled ||= h.pinned||h.distance<=1;
      actions.back.disabled ||= h.pinned||h.distance>=4;
      actions.draw.disabled ||= !h.ammo;
      flee.disabled=busy||free;
      flee.textContent=scout?'绕行':'撤离';
      const far=h.distance>h.reach;
      attack.disabled ||= !fight||far||!h.damage||!!(h.bow&&(!h.drawn||!h.ammo));
      attack.textContent=cooling?'冷却中 · '+h.cooldown+' tick':far?'超出射程':h.bow?'放箭':'攻击'+(h.enemyName||'敌人');
      banner.textContent=phase[h.state]+' · '+(h.region||'近郊')+' · '+(h.miningLocked?'手采暂停，工厂可用':'可手动采集');
      player('玩家 · 护甲 '+h.armor,h.health,h.maxHealth,
        stale?'装备变化，请重新确认':desc(weapon)+' · 伤害 '+number(h.damage)+' / 距 '+h.reach+
          (shield?' · '+desc(shield)+' 挡 '+h.block:'')+(h.bow?' · 箭 '+h.ammo:''),h.interval,h.cooldown);
      enemy((h.enemyName||'未知')+' · '+(levels[h.difficulty]||''),h.spiderHealth||0,h.spiderMax||1,
        '攻击 '+number(h.spiderDamage)+' · 减伤后 '+number(h.afterArmor)+' · 防守 '+number(h.guardLoss),h.spiderInterval,h.spiderCooldown);
      intent.textContent=free?'先选路线，再侦察。每次只遭遇一个目标。':
        '第 '+((h.turn||0)+1)+'/30 回合 · 距离 '+h.distance+' / 4 · 敌方将'+h.intent+(h.pinned?' · 缠身，无法进退':'');
      note.textContent=!h.canPlay?'需要可行动的生存角色。':stale?'原装备槽位已改变，重新选择或撤离。':
        h.pendingLoot?'背包空间不足，整组已保留。腾出格子再领取。':
        free?(h.health<=1?'生命过低，请先吃饭休养。':h.difficulty==='PEACEFUL'?'和平难度无法侦察。':'侦察消耗体力。绕行需休整 40 tick，撤离 80 tick。'):
        '可能掉落 '+h.potential+'。'+(scout?'迎战保持距离。伏击消耗 3 疲劳，需饱食度 ≥ 7，可抢先一拍。':
        '进退一格，后退避近击。防守减半伤害、挡扑缠。每步耗体力，等待不跳过敌方意图。'+(h.bow&&!h.ammo?' 缺少普通箭。':''));
      if(!pending&&!message.dataset.error)message.textContent=(h.state==='victory'?'战斗胜利 · '+h.enemyName+' · ':'')+
        (h.note||'')+(h.turn?'  /  造成 '+number(h.dealt)+' · 受到 '+number(h.taken):'');
      const slots = bag.slots.filter(s=>s.count > 0 && s.index < 36);
      pairs=[];
      for(const a of slots)if(a.repairable)for(const b of slots)
        if(b.repairable&&a.item===b.item&&a.index<b.index)pairs.push({a,b});
      const pairKey=JSON.stringify(pairs.map(({a,b})=>[a.index,a.stamp,b.index,b.stamp]));
      if(pairKey!==repair.signature){
        repair.signature=pairKey;
        repair.select.replaceChildren(...pairs.map(({a,b},i)=>{
          const o=el('option','','#'+a.index+' + #'+b.index+' '+a.label+' · 剩余 '+a.durability?.remaining+' + '+b.durability?.remaining);
          o.value=String(i);return o;
        }));
      }
      repair.select.disabled=repair.btn.disabled=blocked||fight||!!h.pendingLoot||!pairs.length;
      repair.select.hidden=repair.btn.hidden=!pairs.length;
      choices(food, slots.filter(s=>s.food), '背包没有可食用的食物', blocked||(fight&&(cooling||stale)));
      choices(gear, slots.filter(s=>Number.isInteger(s.armorIndex)), '背包没有可穿的盔甲', blocked||(fight&&(cooling||stale)));
      choices(worn, bag.slots.filter(s=>s.section === 'armor' && s.count), '未穿戴盔甲', blocked||(fight&&(cooling||stale)));
      const full = selected(food)?.canEat === false;
      food.btn.disabled ||= full || h.mealCooldown>0;
      food.btn.textContent = h.mealCooldown>0 ? h.mealCooldown+' tick' : full ? '已吃饱' : '吃一个';
      const status = !h.naturalRegeneration ? '自然恢复已关闭' : h.health >= h.maxHealth ? '生命已满'
        : h.canHeal ? '约 ' + (80 - h.foodTimer) + ' tick 后恢复 1 点生命' : '饱食度达到 18 后等待恢复';
      recovery.textContent = '饱食度 ' + h.food + ' / 20 · 饱和度 ' + number(h.saturation) + ' · ' + status;
      // Only a server reply can end a cooldown. No automatic attacks or replay of failed writes.
      if (!busy && !root.hidden && (h.cooldown || h.mealCooldown || h.canHeal)) {
        const epoch = generation;
        timer = setTimeout(async () => {
          if (epoch !== generation || pending || document.hidden || root.hidden || state.inventory !== bag) return;
          try {
            const status = await action({type:'hunt.status'});
            if (epoch !== generation || pending || state.inventory !== bag) return;
            if (status.token !== h.token) return sync();
            bag.hunt = status;
            render();
          } catch (_) { if (epoch === generation) await sync(); }
        }, h.cooldown || h.mealCooldown ? 200 : 1000);
      }
    }

    async function send(key) {
      const bag = state.inventory, h = bag?.hunt;
      if (pending || locked() || !h) return;
      const body = {type:'hunt.' + key, token:h.token};
      if(h.state==='fighting'&&['eat','arm','equip','unequip'].includes(key)&&
          !window.confirm('这会消耗一个回合，敌方将行动。继续？'))return;
      if(['flee','ambush','engage'].includes(key) && !window.confirm(key==='flee'?
        '放弃本次遭遇和战利品，返回工坊休整？':'战斗会消耗真实生命、装备和食物。确认接战？'))return;
      if(key==='repair'){
        const pair=pairs[Number(repair.select.value)];
        if(!pair||!window.confirm('合修将消耗两件受损装备，只保留一件。确认继续？'))return;
        Object.assign(body,{slot:pair.a.index,stamp:pair.a.stamp,second:pair.b.index,secondStamp:pair.b.stamp});
      }
      if(key==='start')body.route=Number(route.value);
      if(key==='arm'){
        body.weapon=Number(weapons.value);body.shield=Number(guard.value);
        for(const k of ['weapon','shield'])if(body[k]>=0)body[k+'Stamp']=bag.slots.find(s=>s.index===body[k])?.stamp;
      }
      const slot = key==='eat'?selected(food):key==='equip'?selected(gear):null;
      if (slot) Object.assign(body,{slot:slot.index,stamp:slot.stamp});
      if (key === 'equip' || key === 'unequip') {
        const armor = key === 'equip' ? bag.slots.find(s=>s.index === bag.armorStart + slot.armorIndex) : selected(worn);
        if (!armor?.stamp) return;
        Object.assign(body,{armor:armor.index - bag.armorStart,armorStamp:armor.stamp});
      }
      const epoch = ++generation;
      pending = true;
      message.textContent = '正在结算…';
      delete message.dataset.error;
      render();
      try {
        await action(body);
        if (state.inventory?.uuid === bag.uuid && state.player) await sync();
      } catch (err) {
        if (epoch === generation) {
          message.dataset.error = 'true';
          message.textContent = err.message;
          await sync();
        }
      } finally {
        if (epoch === generation) { pending = false; render(); }
      }
    }
    return {render, reset() {
      clearTimeout(timer);
      generation++;
      pending = false;
      route.value='0';
      delete weapons.dataset.key;delete guard.dataset.key;
      message.textContent = '';
      delete message.dataset.error;
    }};
  }
  window.Hunt = {mount};
})();
