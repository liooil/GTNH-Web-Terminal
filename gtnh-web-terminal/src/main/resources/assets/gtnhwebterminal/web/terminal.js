'use strict';
const $ = selector => document.querySelector(selector);
const state = { player:null, inventory:null, snapshot:null, selected:null, busy:false, error:'',
  machine:'', chest:'', loginAttempt:0, authBusy:false, read:null, view3d:null, dragging:false };
  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (ch) {
      return ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[ch];
    });
  }
  function attr(value) { return esc(value); }
  function pct(a, b) { return b > 0 ? Math.max(0, Math.min(100, a / b * 100)) : 0; }
  function num(value) { return typeof value === 'number' ? value.toLocaleString('en-US') : String(value == null ? '–' : value); }

function toast(text, bad = false) {
  const el = document.createElement('div'); el.className = bad ? 'toast bad' : 'toast';
  el.textContent = text; $('#toasts').replaceChildren(el); setTimeout(() => el.remove(), bad ? 5500 : 2500);
}
function activity(text) {
  const li = document.createElement('li'); li.textContent = new Date().toLocaleTimeString() + '　' + text;
  $('#latest').textContent = li.textContent; $('#activity').prepend(li);
  if ($('#activity').childElementCount > 10) $('#activity').lastChild.remove();
}

// Only integrated hosts advertise this context. A page never adopts another world's stamp.
const game = { run:'', sequence:0, page:'', action:0, checking:false, reloading:false, manual:false };
function actionId() {
  game.page ||= Array.from(crypto.getRandomValues(new Uint8Array(16)), n => n.toString(16).padStart(2,'0')).join('');
  return game.page + ':' + (++game.action);
}
function suspendGame(message, manual = false) {
  game.manual ||= manual;
  const banner = $('#gameStatus');
  banner.textContent = message;
  banner.hidden = false;
  if (state.suspended) return;
  state.suspended = true;
  $('#app').inert = true;
  $('#gate').inert = true;
  state.read?.abort(); state.read = null;
  if (state.player) {
    window.TerminalChat?.stop();
    state.dragging = false;
    clearSelection();
    workshop.reset(); // closes the quest dialog and stops held inputs and their timers
    platformPanel.reset();
    window.SlotRecipes?.close();
    $('#connection').textContent = '已暂停操作';
    $('#connection').className = '';
  }
}

function observeGame(data) {
  if (game.manual || game.reloading) return;
  if (game.run && data.worldRunId !== game.run) {
    suspendGame('原世界已退出，请刷新页面并确认当前世界。', true);
    return;
  }
  if (!data.worldRunId) return;
  if (!game.run) {
    game.run = data.worldRunId;
    game.sequence = data.pauseSequence;
    setInterval(checkGame, 1000);
  }
  if (data.gameState !== 'READY') {
    const text = { PAUSED:'游戏已暂停，返回游戏后继续。', RESYNC:'正在等待游戏同步…',
      BUSY:'游戏暂未响应，正在等待服务端…', STOPPING:'世界正在关闭。' };
    suspendGame(text[data.gameState] || '正在等待游戏…');
  } else if (state.suspended || game.sequence !== data.pauseSequence) {
    if (state.player) {
      // Discard every old continuation, including init -> claim and pending previews.
      // The new GET probes /me and completes both reads before locked() can become false.
      suspendGame('游戏已恢复，正在重新同步身份、背包和工厂…');
      game.reloading = true;
      location.reload();
    } else {
      game.sequence = data.pauseSequence;
      state.suspended = false;
      $('#gate').inert = $('#app').inert = false;
      $('#gameStatus').hidden = true;
    }
  }
}

async function checkGame() {
  if (!game.run || game.checking || game.manual || game.reloading) return;
  game.checking = true;
  try {
    const res = await fetch('/health', {cache:'no-store', signal:AbortSignal.timeout(4000)});
    if (!res.ok) throw new Error();
    observeGame(await res.json());
  } catch { suspendGame('暂时无法连接世界，正在等待恢复。请勿重复提交。'); }
  finally { game.checking = false; }
}

async function request(path, body, signal) {
  const business = path !== 'auth/logout';
  const chatRead = path === 'chat' && body?.type !== 'send';
  if (business && state.suspended) throw new Error('游戏尚未恢复同步');
  const opts = { cache:'no-store', signal:signal || AbortSignal.timeout(10000) };
  if (body) Object.assign(opts, { method:'POST', headers:{ 'Content-Type':'application/json',
    'X-GTWeb-Player':state.player.uuid }, body:JSON.stringify(body) });
  if (!game.run && path === 'chat' && body?.type === 'send') opts.headers['X-GTWeb-Action'] = actionId();
  if (game.run && business) {
    opts.headers ||= {};
    opts.headers['X-GTWeb-Run'] = game.run + ':' + game.sequence;
    if (body) opts.headers['X-GTWeb-Action'] = actionId();
  }
  let res, data;
  try {
    res = await fetch('/api/v1/' + path, opts);
    data = await res.json();
  } catch (error) {
    if (game.run && business && body && !chatRead && path !== 'recipes' && !signal?.aborted && !state.suspended)
      suspendGame('操作结果未确认，请刷新并核对实际状态，勿重复提交。', true);
    throw error;
  }
  if (game.run && business) {
    if ((!chatRead && data.code === 'UNCONFIRMED') || data.code === 'PAGE_LIMIT')
      suspendGame(data.code === 'PAGE_LIMIT' ? data.error : '操作结果未确认，请刷新核对，勿重复提交。', true);
    else if (data.gameState) observeGame(data);
    if (state.suspended) throw new Error('已暂停操作，请等待同步');
  }
  if (!res.ok || data.ok === false) throw Object.assign(new Error(data.error || 'HTTP ' + res.status), {status:res.status});
  if (path === 'actions' && body && !['mine.list','craft.search','ranch.status','craft.menu','craft.plan'].includes(body.type) && !body.type?.startsWith('quest.')) {
    if (data.result?.questWarning) toast(data.result.questWarning, true);
    window.QuestAtlas?.changed();
  }
  return data;
}

// One read generation covers both panels. Writes cancel older reads, never the other way around.
let automaticRead = null;
function stopAutomaticRead() {
  if (automaticRead && state.read === automaticRead) {
    state.read = null;
    automaticRead.abort();
  }
}
// Only a read that applied both responses may authorize follow-up work such as replanning.
async function sync(minRevision = 0, automatic = false) {
  if (state.suspended || !state.player || state.dragging) return false;
  const player = state.player;
  state.read?.abort();
  const read = state.read = new AbortController();
  if (automatic) automaticRead = read;
  const timer = setTimeout(() => read.abort(), 7500);
  try {
    let [snapshot, {inventory}] = await Promise.all([
      request('snapshot', null, read.signal), request('player/inventory', null, read.signal)
    ]);
    for (let attempt = 0; snapshot.revision < minRevision && attempt < 6; attempt++) {
      await delay(120); snapshot = await request('snapshot', null, read.signal);
    }
    if (read !== state.read || player !== state.player || state.dragging) return false;
    if (inventory.uuid !== player.uuid) { showGate('登录身份已改变，请重新登录。'); return false; }
    if (!snapshot.ready || snapshot.revision < minRevision) throw new Error('等待新的工厂快照，请刷新');
    state.snapshot = snapshot; state.inventory = inventory; state.error = '';
    if (state.selected && state.selected.stamp !== slotAt(state.selected.index)?.stamp) {
      clearSelection(); toast('选中的物品已变化，请重新选择。', true);
    }
    render();
    return true;
  } catch (err) {
    if (read !== state.read || player !== state.player) return false;
    if (err.status === 401) { showGate('会话已过期，请重新登录。'); return false; }
    state.error = '同步失败，已暂停操作。' + (err.name === 'AbortError' ? '连接超时' : err.message);
    render();
    return false;
  } finally {
    clearTimeout(timer);
    // Promise.all can reject while the other response is still in flight.
    read.abort();
    if (automaticRead === read) automaticRead = null;
    if (state.read === read) state.read = null;
  }
}

async function perform(body, init = false) {
  if (locked()) return;
  const player = state.player;
  state.read?.abort(); state.read = null; state.busy = true; render();
  let revision = 0;
  try {
    const data = await request(init ? 'player/inventory/init' : 'actions', body);
    if (player !== state.player) return;
    revision = data.result?.minRevision || 0;
    const r = data.result;
    const note = init ? (data.inventory.created ? '已创建空白背包' : '已载入已有背包')
      : body.type === 'plot.claim' ? `已领取露天区块 (${r.cx}, ${r.cz})`
      : body.type.startsWith('plot.') ? '已更新区块 (' + r.cx + ', ' + r.cz + ')'
      : body.type === 'platform.build' ? `主世界区块 (${body.cx}, ${body.cz}) ${body.upgrade ? '已补玻璃顶' : '已建造'}`
      : body.type === 'machine.setWorking' ? (r.working ? '机器已恢复工作' : '机器已暂停')
      : r.swapped ? `已交换 ${r.label} 和 ${r.toLabel}`
      : `${r.label} ×${r.moved} · ${endpoint(r.from)} → ${endpoint(r.to)}` + (r.partial ? `（仅移动部分，请求 ${r.requested}）` : '');
    clearSelection(); toast(note); activity(note);
  } catch (err) {
    if (player !== state.player) return;
    if (err.status === 401) return showGate('会话已失效，请重新登录。');
    const note = !err.status || err.status === 504
      ? (body.type === 'platform.build' ? '建造结果未确认，请核对区块和背包后再操作。' : '结果未确认，请核对背包和箱子后再操作。')
      : /Slot has changed|Source slot is empty/.test(err.message) ? '槽位已变化，未移动，请重新选择。'
      : /compatible space/.test(err.message) ? '目标格无法接收。请检查剩余空间、物品类型和数量。'
      : '操作失败：' + err.message;
    if (err.status === 409) clearSelection(); toast(note,true); activity(note);
  } finally {
    if (player === state.player) { await sync(revision); state.busy = false; render(); }
  }
}

const locked = () => state.suspended || !state.player || state.busy || !!state.error || !state.snapshot;
const nodes = () => state.snapshot?.nodes || [];
const byId = id => nodes().find(n => n.id === id);
const endpoint = id => id === 'player' ? '背包' : byId(id)?.label || id;
const slotAt = index => state.inventory?.slots.find(s => s.index === index);
const quantity = () => $('#bpCount');
function clearSelection() { state.selected = null; quantity().value = ""; }
function choose(slot) {
  if (locked() || !slot) return;
  if (!state.selected) {
    if (!slot.count) return;
    state.selected = slot; renderSelection(); return;
  }
  if (slot.index === state.selected.index) { clearSelection(); renderSelection(); return; }
  move('player', state.selected, 'player', slot);
}
function move(from, source, to, target, countField) {
  if (locked() || !source || !to) return;
  if (!source.stamp || (target && !target.stamp)) return toast('请刷新，当前服务端未提供槽位校验。',true);
  const action = { type:'inventory.move', from, fromSlot:source.index, expectedFrom:source.stamp, to };
  if (target) Object.assign(action, { toSlot:target.index, expectedTo:target.stamp });
  if (countField || from === 'player') {
    const field = countField || quantity();
    if (!field.validity.valid || Number(field.value) > source.count) return toast('请输入 1 至 ' + source.count + ' 的整数，或留空移动整组。',true);
    if (field.value) action.count = Number(field.value);
  }
  perform(action);
}

// One-shot moves. Never silently substitute a new stack or endpoint after a poll.
const transfers = (() => {
  const from = $('#transferFrom'), slot = $('#transferSlot'), to = $('#transferTo');
  const count = $('#transferCount'), send = $('#sendStack');
  const sources = () => from.value === 'player'
    ? (state.inventory?.slots || []).filter(s => s.section === 'main' || s.section === 'hotbar')
    : (byId(from.value)?.slots || []).filter(s => {
        const n = byId(from.value);
        return n.kind === 'container' || n.visualType === 'furnace' || s.role === 'output';
      });
  const key = s => s.index + ':' + s.stamp;
  function choices(el, list, placeholder, selected = el.value) {
    update(el, '<option value="">' + placeholder + '</option>' +
      list.map(([id,label]) => `<option value="${attr(id)}">${esc(label)}</option>`).join(''));
    el.value = list.some(([id]) => id === selected) ? selected : '';
    el.disabled = locked() || !list.length;
  }
  function draw() {
    const available = nodes().filter(n => !n.readOnly && ['container','machine'].includes(n.kind));
    $('#transferHint').textContent = available.length
      ? '可点击设备选择目标，放入数量由服务器核验。'
      : '暂无可转移的设备。';
    const label = n => [n.id, n.label + ' · D' + n.dim + ' / ' + [n.x,n.y,n.z].join(',')];
    const bag = state.inventory?.exists ? [['player','玩家背包']] : [];
    choices(from, [...bag,...available.map(label)], '选择来源');
    const items = sources().filter(s => s.count && s.stamp);
    choices(slot, items.map(s => [key(s), '#' + s.index + ' · ' + s.label + ' ×' + s.count]),
      items.length ? '选择物品' : '没有可取物品');
    const targets = available.filter(n => n.kind === 'container' || n.input?.count).map(label);
    choices(to, [...bag,...targets].filter(([id]) => id !== from.value), '选择目标');
    send.disabled = locked() || !from.value || !slot.value || !to.value;
    count.disabled = locked() || !slot.value;
  }
  function start() {
    reset();
    draw();
    from.value = state.inventory?.exists ? 'player' : '';
    draw();
    if (state.selected) {
      slot.value = key(state.selected);
      count.value = quantity().value;
    }
    if (state.mapFocus) to.value = state.mapFocus;
    draw();
  }
  function target(id) {
    to.value = id;
    if (!to.value) toast('请选择不同的可写入设备。', true);
    draw();
  }
  function reset() { from.value = slot.value = to.value = count.value = ''; }
  from.onchange = () => { slot.value = count.value = ''; draw(); };
  slot.onchange = () => { count.value = ''; draw(); };
  to.onchange = draw;
  send.onclick = () => {
    draw();
    if (!send.disabled) move(from.value,sources().find(s => key(s) === slot.value),to.value,null,count);
  };
  return {draw,start,target,reset};
})();

// The grid is stable across polls: update only changed content; keep focus and drag targets.
const roles = { helmet:'头盔', chestplate:'胸甲', leggings:'护腿', boots:'靴子' };
const missingArt = new Set();
function availableArt(url) {
  return url?.startsWith('/api/v1/artwork/texture?path=') && url.length > 30 && !missingArt.has(url);
}
function forgetArt(url) {
  if (missingArt.size >= 8192) missingArt.delete(missingArt.values().next().value);
  missingArt.add(url);
}
document.addEventListener('error', event => {
  const img = event.target;
  if (!img.matches?.('img[data-initial]')) return;
  forgetArt(img.getAttribute('src'));
  const placeholder = document.createElement('span');
  placeholder.className = 'missing-icon';
  placeholder.textContent = img.dataset.initial;
  (img.closest('.tinted') || img).replaceWith(placeholder);
}, true);

function icon(slot, cls='bp-icon') {
  const initial = slot.label?.[0] || slot.item?.[0] || '?';
  if (!availableArt(slot.icon)) return `<span class="missing-icon">${esc(initial)}</span>`;
  const image = `<img class="${cls}" data-initial="${attr(initial)}" src="${attr(slot.icon)}" draggable="false" alt="">`;
  if (!/^#[0-9a-f]{6}$/i.test(slot.tint)) return image;
  const path = slot.icon, prefix = '/api/v1/artwork/texture?path=';
  if (!path.startsWith(prefix) || !/^[a-zA-Z0-9_%.+-]+$/.test(path.slice(prefix.length))) return image;
  return `<span class="tinted" style="--tint:${slot.tint};--mask:url(${attr(path)})">${image}</span>`;
}
function update(el, markup) {
  if (el._markup !== markup) { el.innerHTML = markup; el._markup = markup; }
}
function grid(selector, slots, armor = false) {
  const parent = $(selector);
  while (parent.children.length > slots.length) parent.lastChild.remove();
  slots.forEach((s,i) => {
    const el = parent.children[i] || parent.appendChild(document.createElement('button'));
    const label = s.count ? s.label : (armor ? roles[s.role] : '空');
    el.className = 'bp-slot' + (armor ? ' armor-slot' : '') + (s.count ? '' : ' empty') + (state.inventory.heldSlot === s.index ? ' held' : '');
    if (!armor) { el.dataset.slot = s.index; el.disabled = locked(); el.draggable = s.count > 0 && !locked(); }
    else el.disabled = locked() || !s.count;
    if (s.count) { el.dataset.inspect = 'player'; el.dataset.index = s.index; }
    else { delete el.dataset.inspect; delete el.dataset.index; }
    const location = armor ? roles[s.role] + ' · 装备详情' : '槽位 #' + s.index;
    el.setAttribute('aria-label', location + (s.count ? ` · ${label} ×${s.count} · ${s.item}:${s.meta}` : ' · 空'));
    const wear = s.durability && s.durability.remaining < s.durability.max
      ? `<span class="durability"><i style="width:${pct(s.durability.remaining,s.durability.max)}%"></i></span>` : '';
    const idx = !armor && s.index < 9 ? `<span class="idx">${s.index+1}</span>` : '';
    update(el, idx + wear + (s.count ? icon(s) + `<span class="bp-count">×${s.count}</span>` : '') +
      (s.count || armor ? `<span class="bp-name">${esc(label)}</span>` : ''));
  });
}
function renderSelection() {
  const s = state.selected;
  for (const el of document.querySelectorAll('[data-slot]')) {
    const active = s?.index === Number(el.dataset.slot); el.classList.toggle('selected', active); el.setAttribute('aria-pressed', String(active));
  }
  $('#bpSelected').innerHTML = s ? `<b>已选：${esc(s.label)} ×${s.count}</b>　${esc(s.item)}:${s.meta} · #${s.index}`
    : '右键查看 · R 来源 · U 用途';
  $('#targetItem').hidden = !s || !nodes().some(n => !n.readOnly && (n.kind === 'container' || n.input?.count));
  $('#targetItem').disabled = locked();
  $('#inspectItem').hidden = !s; $('#inspectItem').disabled = locked();
  $('#bpClear').disabled = !s || state.busy; quantity().disabled = locked();
  for (const b of document.querySelectorAll('[data-qty]')) b.disabled = locked() || !s;
  for (const [id, node, verb] of [['#bpToChest',byId(state.chest),'存入'],['#bpToMachine',byId(state.machine),'送入']]) {
    $(id).disabled = locked() || !s || !node || !!node.readOnly; $(id).textContent = verb + ' ' + (node?.label || (id === '#bpToChest' ? '箱子' : '机器'));
  }
}
function highlight() {
  const q = $('#filter').value.trim().toLowerCase();
  for (const el of document.querySelectorAll('.bp-slot')) {
    const match = !!q && el.getAttribute('aria-label').toLowerCase().includes(q);
    el.classList.toggle('matched', match); el.classList.toggle('dimmed', !!q && !match);
  }
}
function renderBag() {
  const inv = state.inventory;
  $('#bpBody').hidden = !inv?.exists; $('#bpNotice').hidden = !inv || inv.exists;
  if (!inv) { $('#bpMeta').textContent = '正在同步…'; return; }
  if (!inv.exists) {
    $('#bpMeta').textContent = inv.name + ' · 尚未建档';
    update($('#bpNotice'), `这个身份还没有存档。可直接建档，无需打开 Minecraft。<button class="primary" data-act="bpInit" ${locked() ? 'disabled' : ''}>创建空白背包</button>`); return;
  }
  const {usedSlots,capacity,totalItems} = inv.stats;
  $('#bpMeta').textContent = `${usedSlots}/${capacity} 格 · ${totalItems} 件物品`;
  const main = inv.slots.filter(s => s.section === 'main');
  grid('#bpMain', main.slice(0,27)); grid('#extra',main.slice(27));
  $('#extraTitle').hidden = $('#extra').hidden = main.length <= 27;
  grid('#bpHotbar',inv.slots.filter(s => s.section === 'hotbar'));
  $('#gearHint').textContent = state.snapshot?.claimed ? '在冒险中穿脱' : '详情';
  grid('#bpArmor',inv.slots.filter(s => s.section === 'armor').reverse(),true);
  renderSelection(); highlight();
}

function picker(kind,key) {
  const options = nodes().filter(n => n.kind === kind);
  const select = $('#' + key + 'Pick');
  if (!options.some(n => n.id === state[key])) {
    if (state[key]) clearSelection();
    state[key] = options[0]?.id || '';
  }
  update(select,options.map(n => `<option value="${attr(n.id)}">${esc(n.label)} · D${n.dim} / ${n.x},${n.y},${n.z}</option>`).join(""));
  select.hidden = !options.length; select.value = state[key]; select.disabled = locked();
  return byId(state[key]);
}
function rows(node,other) {
  return node.slots.map(slot => {
    const button = (id,label) => `<button data-act="take" data-from="${attr(node.id)}" data-index="${slot.index}" data-to="${attr(id)}" ${locked()?'disabled':''}>${esc(label)}</button>`;
    const take = slot.role === 'output' || node.kind === 'container';
    const role = ({ input:'输入',output:'产物',storage:'储物' })[slot.role] || '内部';
    const action = !take ? '' : (other && !other.readOnly ? button(other.id, (other.kind === 'machine' ? '送入 ' : '存入 ') + other.label) : '') +
      (state.inventory?.exists ? button('player','取到背包') : '');
    return `<div class="slot"><button class="inspect-row" data-inspect="${attr(node.id)}" data-index="${slot.index}"
        aria-label="查看${attr(slot.label)}详情与配方">${icon(slot,"slot-icon")}
        <span class="slot-main">${esc(slot.label)}<small>${role} · #${slot.index}</small></span></button>
        <b>×${slot.count}</b>${action}</div>`;
  }).join("");
}
function meter(label,value,max,unit,cls="") {
  return `<div class="meter ${cls}"><div class="row">${label}<b>${num(value)} / ${num(max)} ${unit}</b></div>
    <div class="track"><i style="width:${pct(value,max)}%"></i></div></div>`;
}
// A quote belongs to one site, plan and player inventory, not to a poll revision.
const platformPanel = (() => {
  const panel = $('#platformPanel'), site = $('#platformSite'), floor = $('#platformFloor');
  const roof = $('#platformRoof'), lighting = $('#platformLighting'), hint = $('#platformHint');
  const refresh = $('#platformQuote'), build = $('#platformBuild'), status = $('#platformStatus');
  const names = { grass:'草方块', dirt:'泥土', cobblestone:'圆石', planks:'木板', glass:'普通玻璃', clearGlass:'匠魂透明玻璃', fence:'围栏', torch:'火把', glowstone:'萤石' };
  const siteId = s => `${s.cx},${s.cz}:${s.upgrade}`;
  const materials = counts => Object.entries(counts).map(([id,n]) => `${names[id] || id} ×${n}`);
  const defaults = () => ({floor:'grass', roof:true, lighting:'torch'});
  let draft = defaults(), quote = null;

  async function loadQuote(ticket) {
    try {
      const {result} = await request('actions', {type:'platform.quote', ...ticket.plan});
      if (quote !== ticket) return;
      if (!result?.cost || !Object.keys(result.cost).length || !result.missing || !Number.isInteger(result.capacity)) {
        throw new Error('服务端未返回完整预算');
      }
      ticket.result = result;
      ticket.expires = Date.now() + 30000;
      setTimeout(() => { if (ticket === quote) renderPanel(); }, 30000);
    } catch (err) {
      if (quote !== ticket) return;
      if (err.status === 401) return showGate('会话已失效，请重新登录。');
      ticket.error = '预算获取失败：' + err.message;
    }
    renderPanel();
  }

  function renderPanel() {
    const platforms = state.snapshot?.platforms || [], sites = state.snapshot?.platformSites || [];
    const upgrades = sites.filter(s => s.upgrade).length;
    $('#platformSummary').textContent = [sites.length > upgrades && '可新建 ' + (sites.length - upgrades),
      upgrades && '可补顶 ' + upgrades].filter(Boolean).join(' · ');
    if (!panel.open || !state.player) { quote = null; build.disabled = true; return; }
    $('#platformBody').hidden = !sites.length; $('#platformEmpty').hidden = !!sites.length;
    if (!sites.length) { quote = null; build.disabled = true; site.value = ''; return; }

    const selected = site.value;
    update(site, sites.map(s => `<option value="${attr(siteId(s))}">${s.upgrade ? '补顶' : '新建'} · (${esc(s.cx)}, ${esc(s.cz)})</option>`).join(''));
    const target = sites.find(s => siteId(s) === selected) || sites[0];
    const {cx,cz,upgrade} = target;
    site.value = siteId(target);
    const existing = platforms.find(p => p.dim === 0 && p.cx === cx && p.cz === cz);
    const config = upgrade ? {floor:existing?.floor, roof:true, lighting:'torch'} : draft;
    floor.value = config.floor; roof.value = config.roof ? 'glass' : 'open'; lighting.value = config.lighting;
    site.disabled = locked();
    floor.disabled = roof.disabled = locked() || upgrade;
    lighting.disabled = roof.disabled || !config.roof;
    $('#glassChoice').hidden = !state.snapshot?.progression || !config.roof;
    $('#glassType').disabled = locked() || $('#glassChoice').hidden;
    hint.classList.toggle('open-air', !config.roof);
    hint.textContent = upgrade ? '补顶保留地板和火把，地面火把占 9 格。'
      : !config.roof ? 'GT 机器需补顶，地面火把占 9 格。'
      : config.lighting === 'torch' ? '地面火把占 9 格。'
      : '顶棚用 16 块萤石替代玻璃，不占机位。围栏仍需 8 根火把。';
    build.textContent = upgrade ? '补玻璃顶' : '建造区块';
    if (locked() || (upgrade && existing?.roof !== false) || !floor.value) {
      quote = null;
      update($('#platformCost'), '');
      refresh.disabled = build.disabled = true;
      status.textContent = state.busy ? '正在提交…' : '区块数据不可用，请刷新快照。';
      return;
    }
    const plan = {cx,cz,upgrade,stamp:target.stamp, ...config};
    if (!$('#glassChoice').hidden) plan.glassType = $('#glassType').value;
    const key = JSON.stringify([state.player.uuid, plan, state.inventory?.exists, state.inventory?.slots?.map(s => [s.stamp,s.count])]);
    if (quote?.key !== key) {
      quote = {key,plan};
      loadQuote(quote);
    }
    const result = quote.result;
    refresh.disabled = !result && !quote.error;
    if (!result) {
      update($('#platformCost'), '');
      build.disabled = true;
      status.textContent = quote.error || '正在核算材料…';
      return;
    }
    const missing = materials(result.missing), expired = Date.now() >= quote.expires;
    const capacity = config.roof ? result.capacity : 0;
    update($('#platformCost'), (capacity ? `<b>工业机位 ${capacity}</b>` : '') +
      materials(result.cost).map(t => `<span>${esc(t)}</span>`).join(''));
    const messages = [];
    if (result.enabled !== true) messages.push('服主未开启区块建造');
    if (missing.length) messages.push('材料不足：' + missing.join('、'));
    if (expired) messages.push('预算已过期，请刷新预算');
    const message = messages.join('。');
    if (status.textContent !== message) status.textContent = message;
    build.disabled = !!messages.length;
  }

  panel.ontoggle = site.onchange = renderPanel;
  $('#glassType').onchange = renderPanel;
  floor.onchange = roof.onchange = lighting.onchange = () => {
    draft = {floor:floor.value, roof:roof.value === 'glass', lighting:roof.value === 'glass' ? lighting.value : 'torch'};
    renderPanel();
  };
  refresh.onclick = () => { quote = null; renderPanel(); };
  build.onclick = () => {
    const ticket = quote;
    renderPanel();
    if (!ticket || build.disabled || ticket !== quote) return;
    const {cx,cz,upgrade,roof} = ticket.plan;
    const action = upgrade ? '补玻璃顶' : roof ? '新建有顶区块' : '新建露天区块（可放基础设备）';
    if (!window.confirm(`确认在主世界 (${cx}, ${cz}) ${action}？\n将从背包扣除：${materials(ticket.result.cost).join('、')}。`)) return;
    renderPanel();
    if (build.disabled || ticket !== quote) return toast('预算已变化，请重新核对。', true);
    perform({type:'platform.build', ...ticket.plan});
  };
  function reset() { quote = null; draft = defaults(); panel.open = false; site.value = ''; }
  return {render:renderPanel, reset};
})();

function shortcutBlocked(e) {
  return !state.player || !state.snapshot || state.suspended || state.dragging || e.defaultPrevented ||
    e.repeat || e.isComposing || e.keyCode === 229 || e.ctrlKey || e.altKey || e.metaKey ||
    e.target.isContentEditable || e.target.closest?.('input,select,textarea,[contenteditable]');
}

function pageShortcut(e) {
  if (shortcutBlocked(e)) return true;
  if (e.key === '/' || e.code === 'Slash') {
    if (!document.querySelector('dialog[open]') && window.TerminalChat?.command()) e.preventDefault();
    return true;
  }
  return e.target.closest?.('#chat') || toggleQuestMap(e) || !!document.querySelector('dialog[open]');
}

function toggleQuestMap(e) {
  if (e.code !== 'Backquote' && e.key !== '~' && e.key !== '`') return false;
  const button = $('[data-work="Quests"]');
  if ($('#questAtlas').open) window.QuestAtlas.close();
  else if (!button.hidden && !button.disabled && state.snapshot.progression) button.click();
  else return false;
  e.preventDefault();
  return true;
}

// Workshop actions share the signed-in identity; never replay a write after a timeout.
const workshop = (() => {
  let current = '', previous = 'Inspect', placement = null;
  const inFactory = () => current === 'Factory' || current === 'Transfer';
  const jobs = ['Mining','Hunt','Garden','Animals','Craft','Building','Foundry'];
  const buttons = [...$('#workTabs').querySelectorAll('button')];
  const panels = {};
  async function action(body) {
    const player = state.player;
    if (!player || (!body.type.startsWith('mine.') && locked())) throw new Error('请等待同步完成');
    try {
      const data = await request('actions',body);
      if (player !== state.player) throw new Error('登录身份已改变');
      return data.result;
    } catch (error) {
      if (error.status === 401 && state.player === player) showGate('登录已过期');
      throw error;
    }
  }
  function onPlacement(next) {
    placement = next;
    if (placement && byId(state.mapFocus)?.dim !== 0) state.mapFocus = '';
    drawTools();
  }
  function panel(key) {
    return panels[key] ||= window[key].mount({root:$('#work'+key),state,request,action,sync,toast,locked,
      openMap:ensureMap, showFactory:()=>show('Factory'), onPlacement});
  }
  function reset() {
    window.QuestAtlas?.close();
    for (const p of Object.values(panels)) p.reset();
    current = ''; previous = 'Inspect'; placement = null; state.mapFocus = '';
    transfers.reset();
  }
  function show(key) {
    if (!state.snapshot) return;
    if (key !== 'Transfer' && !buttons.some(b => b.dataset.work === key && !b.hidden)) return;
    window.SlotRecipes?.close();
    if (current !== key) {
      if (!inFactory() && current) previous = current;
      if (current === 'Mining') panels.Mining?.reset();
      if (key === 'Transfer') {
        panels.Building?.suspend(true);
        transfers.start();
      } else if (current === 'Transfer') panels.Building?.suspend(false);
      current = key;
    }
    $('#platformPanel').open = key === 'Platform';
    render();
    $('#dockBody').scrollTop = 0;
    if (inFactory()) {
      if (state.view3d) state.view3d.resize();
      else void ensureMap();
    }
  }
  function inspect(id, openInspector = true) {
    const n = byId(id);
    if (!n || locked()) return;
    if (placement && n.dim !== 0) return toast('请先退出主世界选址。', true);
    state[n.kind === 'container' ? 'chest' : 'machine'] = state.mapFocus = id;
    state.view3d?.setDimension(n.dim);
    if (current === 'Transfer') {
      transfers.target(id);
      show(current);
    } else if (openInspector) show('Inspect');
    else render();
  }
  function drawTools() {
    const mode = placement ? (placement.mode === 'remove' ? 'remove' : 'build')
      : current === 'Transfer' ? 'transfer' : current === 'Platform' ? 'plot' : 'select';
    for (const b of $('#factoryModes').children) b.setAttribute('aria-pressed', String(b.id === mode + '3d'));
    const selected = byId(state.mapFocus);
    $('#rotate3d').hidden = !placement;
    $('#review3d').hidden = !placement?.pinned;
    if (placement && state.view3d) $('#dimension3d').value = String(state.view3d.getDimension());
    $('#roof3d').disabled = !!placement;
    $('#dimension3d').disabled = !!placement;
    $('#locate3d').hidden = !!placement || !selected;
    $('#view3d-meta').textContent = placement
      ? (mode === 'remove' ? '拆除' : '建造') + ' · ' + placement.plan + ' · ' + placement.point +
        (placement.pinned ? '' : ' · 点选地面')
      : current === 'Transfer' ? '物品转移'
      : selected ? selected.label + ' · ' + selected.id : '拖动平移 · 双击聚焦';
  }
  function build(mode) {
    if (!state.snapshot?.claimed || locked()) return;
    show('Factory');
    panel('Building').begin(mode);
  }
  $('#workTabs').onclick = e => {
    const key = e.target.closest('button')?.dataset.work;
    if (key === 'Quests' && state.snapshot?.progression && !state.suspended) window.QuestAtlas.open({request, state, sync});
    else if (key) show(key);
  };
  $('#review3d').onclick = () => {
    show('Building');
    $('.bld-summary').scrollIntoView({block:'nearest'});
  };
  $('#openCraft').onclick = () => show('Craft');
  $('#select3d').onclick = () => { panels.Building?.stopPlacement(); show('Factory'); };
  $('#targetItem').onclick = $('#transfer3d').onclick = () => show('Transfer');
  $('#build3d').onclick = () => build('place');
  $('#remove3d').onclick = () => build('remove');
  $('#plot3d').onclick = () => show('Platform');
  $('#rotate3d').onclick = () => panels.Building?.rotate();
  $('#openFoundry').onclick = () => {
    show('Foundry');
    panels.Foundry?.focusNode(byId(state.machine));
  };
  document.addEventListener('keydown', e => {
    if (pageShortcut(e)) return;
    const key = e.key.toLowerCase();
    if (key === 'f') {
      e.preventDefault();
      show(inFactory() ? (buttons.some(b=>b.dataset.work===previous && !b.hidden) ? previous : 'Inspect') : 'Factory');
      return;
    }
    if (key === 'escape') {
      if (window.SlotRecipes?.close()) return;
      if (current === 'Transfer') show('Factory');
      else if (placement && (inFactory() || current === 'Building')) panels.Building.stopPlacement();
      else if (!state.busy) { clearSelection(); renderSelection(); }
      return;
    }
    const shortcut = {1:'#select3d',3:'#transfer3d',5:'#plot3d',b:'[data-work="Logistics"]',
      g:'#build3d',delete:'#remove3d',t:'#rotate3d','+':'#zoomIn3d','-':'#zoomOut3d',0:'#recenter3d'}[key];
    if (!inFactory() && (['+','-','0'].includes(key) || (key==='t' && current!=='Building'))) return;
    if (shortcut && !$(shortcut).hidden) { e.preventDefault(); $(shortcut).click(); }
  });
  function renderClaims(site) {
    const snap = state.snapshot || {};
    $('#plotControls').hidden = !site || !snap.progression;
    if (!site || !snap.progression) return;
    const rows = snap.claims || [], offers = snap.plotOffers || [];
    const first = snap.starterAvailable !== false;
    const select = $('#plotLocation'), old = select.value;
    update(select, offers.map(p => '<option value="' + p.cx + ',' + p.cz + '">(' + p.cx + ', ' + p.cz + ')</option>').join(''));
    if (offers.some(p=>p.cx + ',' + p.cz === old)) select.value = old;
    $('#plotChoice').hidden = !offers.length;
    $('#plotClaim').hidden = !offers.length && !!snap.plotOffers;
    $('#plotClaim').disabled = locked();
    $('#plotClaim').textContent = first ? '申领免费平台并保持加载' : '申领扩建用地并保持加载';
    $('#plotInfo').textContent = '申领不提供防拆保护。暂停可释放加载票。' +
      (offers.length ? (first ? '' : '地板与顶棚另计材料。') :
        rows.length ? '' : '暂无可用位置，请检查服务器工坊配置。');
    const box = $('#plotRows');
    const total = snap.claims?.length ?? snap.platforms?.length ?? 0;
    $('#plotBadge').hidden = !total;
    $('#plotBadge').textContent = total ? '已申领 ' + total + ' 个区块' : '';
    $('#startTitle').textContent = first && !total ? '建立第一座工坊' : '我的工坊';
    $('#startTip').hidden = !!snap.claimed;
    $('#startTip').textContent = total ? '请确认或恢复区块。' : '首次申领免费露天平台，缺少背包时一并建档。';
    const html = rows.map((p,i) => {
      const desc = p.legacy ? '旧平台待确认' : p.active ? (p.built ? '已加载' : '待建造') : p.issue || '已暂停';
      const op = p.legacy ? 'confirm' : p.requested ? 'pause' : 'resume';
      const btn = (type,label)=>'<button type="button" data-plot="' + type + '" data-index="' + i + '">' + label + '</button>';
      return '<div class="plotRow"><span>(' + esc(p.cx) + ', ' + esc(p.cz) + ') · ' + esc(desc) + '</span>' +
        btn(op, {confirm:'确认旧地并加载',pause:'暂停加载',resume:'恢复加载'}[op]) +
        (p.legacy ? '' : btn('release','释放')) + '</div>';
    }).join('');
    update(box,html);
    box.querySelectorAll('button').forEach(b=>b.disabled=locked());
    box.onclick = e => {
      const b=e.target.closest('button[data-plot]');
      if (!b || locked()) return;
      const p=rows[Number(b.dataset.index)], op=b.dataset.plot;
      if (op==='release' && !confirm('永久放弃该地的网页管理权限？原有建筑和物品会留在世界，免费平台不会重发。')) return;
      perform({type:'plot.'+op,cx:p.cx,cz:p.cz,stamp:p.stamp});
    };
  }
  $('#plotClaim').onclick = async () => {
    if (locked()) return;
    const player = state.player;
    const [cx,cz] = $('#plotLocation').value.split(',').map(Number);
    const type = state.snapshot?.starterAvailable === false ? 'plot.reserve' : 'plot.claim';
    if (!state.inventory?.exists) await perform({},true);
    if (state.inventory?.exists && player === state.player && !locked()) await perform({type,cx,cz});
  };
  function draw(machine) {
    const active = !!state.snapshot?.progression;
    const claimed = active && !!state.snapshot.claimed;
    if (state.snapshot && (!current || (!claimed && jobs.includes(current)))) current = active && !claimed ? 'Platform' : 'Factory';
    const factory = inFactory();
    $('#map').hidden = !factory;
    $('#dock').hidden = factory;
    const job = claimed && jobs.includes(current);
    const site = current === 'Platform';
    $('#scopeHint').textContent = active ? '仅显示你的已加载工坊。操作会修改真实存档。' : '未开启个人工坊。';
    $('#startPanel').hidden = !active || !(job || site);
    $('#platformPanel').hidden = !site || (active && !claimed);
    $('#build3d').hidden = $('#remove3d').hidden = !claimed;
    renderClaims(site);
    $('#startTools').hidden = !job;
    $('.workspace').hidden = job || site;
    $('#transferPanel').hidden = current !== 'Transfer';
    if (current === 'Transfer') transfers.draw();
    $('#backpack').hidden = current !== 'Logistics';
    $('#inspector').hidden = current === 'Logistics';
    const chestFirst = byId(state.mapFocus)?.kind === 'container' || !machine;
    $('#chestPanel').style.order = chestFirst ? '-1' : '0';
    $('#machinePanel').style.order = chestFirst ? '0' : '-1';
    $('#openCraft').hidden = !claimed || machine?.visualType !== 'bench';
    $('#openFoundry').hidden = !claimed || machine?.visualType !== 'smeltery';
    for (const btn of buttons) {
      const key = btn.dataset.work;
      btn.hidden = key === 'Quests' ? !active : jobs.includes(key) && !claimed;
      if (key !== 'Quests') btn.setAttribute('aria-pressed',String(key === (factory ? 'Factory' : current)));
      if (jobs.includes(key)) $('#work'+key).hidden = key !== current;
    }
    drawTools();
    const furnace = claimed && machine?.visualType === 'furnace';
    $('#machines').hidden = !!furnace;
    if (current !== 'Garden' || !job) panels.Garden?.suspend();
    if (current !== 'Animals' || !job) panels.Animals?.suspend();
    if (!active) { $('#workFurnace').hidden = true; return false; }
    if (!claimed) return false;
    if (job) panel(current).render();
    if (current !== 'Building') panels.Building?.render();
    panel('Furnace').render();
    return furnace;
  }
  return {draw,reset,inspect};
})();

function render() {
  if (!state.player || state.suspended) return;
  platformPanel.render();
  window.SlotRecipes?.refresh();
  $('#connection').className = locked() ? '' : 'live';
  $('#connection').textContent = state.error ? '未同步' : state.busy ? '提交中' : !state.snapshot ? '连接中' : $('#auto').checked ? '已连接' : '手动同步';
  $('#warning').hidden = !state.error; $('#warning').textContent = state.error;
  $('#refresh').disabled = $('#logout').disabled = state.busy;
  $('#revision').textContent = state.snapshot ? '#' + state.snapshot.revision : '';
  const machine = picker('machine','machine'), chest = picker('container','chest');
  $('#factoryStats').textContent = state.snapshot ? [[state.snapshot.platforms?.length,'平台'],
    [nodes().filter(n=>n.kind==='machine').length,'设备'],[nodes().filter(n=>n.kind==='container').length,'箱子']]
    .filter(([count])=>count).map(([count,name])=>count+' '+name).join('　') : '';
  if (!byId(state.mapFocus)) state.mapFocus = '';
  renderBag();
  const hasFurnace = workshop.draw(machine);
  update($('#containers'), !chest ? '<p class="empty">已加载的机器附近没有箱子</p>' :
    `<article class="container"><div class="row"><b>${esc(chest.label)}</b><span class="coords">${chest.slots.length} / ${chest.capacity} 格</span></div>
      <div class="list">${rows(chest,machine) || '<p class="empty">空箱</p>'}</div></article>`);
  if (hasFurnace) update($('#machines'),'');
  else if (state.snapshot?.progression && machine?.visualType === 'smeltery') update($('#machines'),'');
  else if (!machine) update($('#machines'),'<p class="empty">没有已加载的设备</p>');
  else if (machine.readOnly) {
    const m = machine, e = m.energy;
    update($('#machines'), `<article class="machine selected"><div class="row"><b>${esc(m.label)}</b><span class="coords">只读</span></div>
      <p class="coords">D${m.dim} · ${m.x}, ${m.y}, ${m.z}</p>
      ${e?.capacity > 0 ? meter('储能',e.stored,e.capacity,'EU','energy') : ''}</article>`);
  }
  else {
    const m = machine, e = m.energy;
    const status = !m.working ? '已暂停' : m.active ? '运行中' : m.progressMax ? '等待中' : '空闲';
    if ($('#machines').dataset.id !== m.id) {
      $('#machines').dataset.id = m.id; $('#machines')._markup = null;
    }
    update($('#machines'), `<article class="machine selected"><div class="row"><b>${esc(m.label)}</b>
      <button data-act="setWorking" ${locked()?"disabled":""}>${m.working?"暂停工作":"恢复工作"}</button></div>
      <span class="active">${status}</span>　<span class="coords">${e.inputVoltage} V · ${e.inputAmperage} A</span>
      <div class="meters"></div><div class="list">${rows(m,chest)}</div></article>`);
    update($('.meters'),'<span class="coords">当前配方 · ' + esc(num(m.eut)) + ' EU/t</span>' + meter('储能',e.stored,e.capacity,'EU','energy') + meter('处理进度',m.progress,m.progressMax,'ticks'));
  }
  syncView3D();
}

let renderer, openingMap;
async function ensureMap() {
  if (state.view3d) return state.view3d;
  if (!openingMap) openingMap = mountMap().finally(() => { openingMap = null; });
  await openingMap;
  return state.view3d;
}
function applyLayers() {
  const on = id => $(id).getAttribute('aria-pressed') === 'true';
  $('#minimap3d').hidden = !on('#mini3d');
  state.view3d?.setLayers(on('#names3d'), on('#roof3d'), on('#ids3d'));
}
if (window.matchMedia('(max-width:640px)').matches) $('#mini3d').setAttribute('aria-pressed', 'false');
for (const id of ['#names3d','#ids3d','#roof3d','#mini3d']) {
  $(id).onclick = () => {
    $(id).setAttribute('aria-pressed', String($(id).getAttribute('aria-pressed') !== 'true'));
    applyLayers();
  };
}
async function mountMap() {
  try {
    if (!renderer) renderer = new Promise((resolve,reject) => {
      const tag = document.createElement('script'); tag.src = '/terminal3d.js'; tag.onload = resolve; tag.onerror = reject; document.head.append(tag);
    });
    await renderer;
    const view = await window.GTNH3D.mount($('#factory3d-canvas'),$('#view3d-labels'), {
      minimap:$('#minimap3d'), onSelect:workshop.inspect,
      onZoom(percent) { $('#zoom3d').textContent = percent + '%'; }
    });
    if (!state.player) view.destroy();
    else { state.view3d = view; applyLayers(); syncView3D(); }
  } catch (error) {
    if (!window.GTNH3D) renderer = null;
    const empty = $('#view3d-empty');
    empty.hidden = false;
    empty.textContent = '无法打开 3D，背包和坐标选址仍然可用。' + (error instanceof Error ? ' ' + error.message : '');
  }
}
function closeMap() {
  state.view3d?.destroy(); state.view3d = null;
  $('#view3d-labels').replaceChildren(); $('#view3d-empty').hidden = false;
  $('#view3d-empty').textContent = '正在加载 3D 渲染器…';
  $('#dimension3d').hidden = true;
}
function syncView3D() {
  const view = state.view3d, snapshot = state.snapshot;
  if (!view || !snapshot) return;
  view.setSnapshot(snapshot);
  const dims = view.dimensions(), select = $('#dimension3d');
  update(select,dims.map(id => {
    const name = snapshot.dimensions?.find(d => d.id === id)?.name;
    if (id === 0) return '<option value="0">主世界 · D0</option>';
    return `<option value="${id}">${esc(name || '维度')} · D${id}</option>`;
  }).join(''));
  select.hidden = !dims.length;
  select.value = String(view.getDimension());
  view.setSelected(state.mapFocus || null);
  $('#view3d-empty').hidden = !!dims.length;
  if (!dims.length) $('#view3d-empty').textContent = '暂无已加载的工厂。请查看区块面板。';
}
$('#dimension3d').onchange = e => {
  state.mapFocus = '';
  state.view3d?.setDimension(Number(e.target.value));
  render();
};

  function zoomView3D(method) {
    if (!state.view3d) { toast('3D 视图尚未就绪', true); return; }
    state.view3d[method]();
  }

  function hideAuthBoxes() {
    $('#offlineBox').hidden = true;
    $('#msBox').hidden = true;
    $('#onlineNotConfigured').hidden = true;
    $('#msFlow').hidden = true;
  }

  async function loadAuthMode() {
    hideAuthBoxes();
    var loading = $('#authLoading');
    loading.hidden = false;
    loading.textContent = '正在读取服务端登录方式…';
    try {
      var res = await fetch('/api/v1/auth/mode', { cache: 'no-store' });
      var mode = await res.json();
      if (!res.ok || !mode.ok) throw new Error((mode && mode.error) || ('HTTP ' + res.status));
      observeGame(mode);
      state.authMode = mode;
      loading.hidden = true;
      if (mode.onlineMode) {
        if (mode.microsoftConfigured) $('#msBox').hidden = false;
        else $('#onlineNotConfigured').hidden = false;
      } else {
        $('#offlineBox').hidden = false;
      }
    } catch (err) {
      loading.hidden = false;
      loading.textContent = '无法读取服务端登录方式：' + (err && err.message ? err.message : String(err));
    }
  }
const PLAYER_KEY = 'gtnhwebterminal.player';
const PLAYER_NAME = /^[A-Za-z0-9_]{3,16}$/;
function rememberedPlayer() {
  try {
    const value = window.localStorage.getItem(PLAYER_KEY);
    return typeof value === 'string' && PLAYER_NAME.test(value) ? value : '';
  } catch (_) { return ''; }
}
function rememberPlayer(name) {
  if (typeof name !== 'string' || !PLAYER_NAME.test(name)) return;
  try { window.localStorage.setItem(PLAYER_KEY, name); } catch (_) { /* Storage unavailable; do not fail login. */ }
}
function showGate(message) {
  window.TerminalChat?.stop();
  workshop.reset();
  platformPanel.reset();
  window.SlotRecipes?.close();
  state.read?.abort(); state.read = null; state.loginAttempt++; closeMap(); clearSelection();
  Object.assign(state,{player:null,inventory:null,snapshot:null,machine:'',chest:'',busy:false,error:'',dragging:false});
  $('#filter').value = ''; $('#app').hidden = $('#userbar').hidden = $('#bpBody').hidden = true;
  $('#gate').hidden = false; $('#authError').textContent = message; $('#latest').textContent = '';
  $('#toasts').replaceChildren(); $('#activity').replaceChildren();
  if (!$('#playerName').value) $('#playerName').value = rememberedPlayer();
  loadAuthMode();
}
function showApp(player) {
  if (player.offline === true) rememberPlayer(player.name);
  $('#playerName').value = '';
  state.player = player; $('#whoName').textContent = player.name; $('#whoBadges').textContent = player.offline ? '本地身份' : 'Microsoft';
  $('#gate').hidden = true; $('#userbar').hidden = $('#app').hidden = false;
  if (state.suspended) return;
  window.TerminalChat?.start({state, request, showGate});
  render(); void ensureMap(); sync();
}
  async function offlineLogin() {
    if (state.authBusy || state.suspended) return;
    var input = $('#playerName');
    var name = String(input.value || '').trim();
    if (!name) { $('#authError').textContent = '请输入 Minecraft 玩家名。'; input.focus(); return; }
    state.authBusy = true;
    const submit = $('#offlineForm button[type=submit]');
    submit.disabled = true;
    $('#authError').textContent = '正在以玩家 ' + name + ' 登录…';
    try {
      var res = await fetch('/api/v1/auth/offline', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ name: name })
      });
      var data = await res.json().catch(function () { return null; });
      if (!res.ok || !data || !data.ok) throw new Error((data && data.error) || ('HTTP ' + res.status));
      showApp(data.player);
      activity('已以玩家 ' + data.player.name + ' 身份进入（offline-mode）。');
    } catch (err) {
      $('#authError').textContent = '登录失败：' + (err && err.message ? err.message : String(err));
    } finally {
      state.authBusy = false;
      submit.disabled = false;
    }
  }

  function delay(ms) { return new Promise(function (resolve) { setTimeout(resolve, ms); }); }

  async function startMicrosoftLogin() {
    if (state.authBusy || state.suspended) return;
    state.authBusy = true;
    $('#msStart').disabled = true;
    var attempt = ++state.loginAttempt;
    $('#authError').textContent = '';
    $('#msFlow').hidden = true;
    try {
      var res = await fetch('/api/v1/auth/microsoft/start', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: '{}'
      });
      var data = await res.json().catch(function () { return null; });
      if (!res.ok || !data || !data.ok) throw new Error((data && data.error) || ('HTTP ' + res.status));
      $('#msCode').textContent = data.userCode;
      var link = $('#msLink');
      link.href = data.verificationUri;
      link.textContent = String(data.verificationUri).replace(/^https?:\/\//, '');
      $('#msStatus').textContent = '正在等待你在 Microsoft 页面完成授权…';
      $('#msFlow').hidden = false;
      pollMicrosoftFlow(attempt, data.flowId, data.interval || 5);
    } catch (err) {
      $('#authError').textContent = '无法开始 Microsoft 登录：' + (err && err.message ? err.message : String(err));
    } finally {
      state.authBusy = false;
      $('#msStart').disabled = false;
    }
  }

  async function pollMicrosoftFlow(attempt, flowId, interval) {
    interval = Math.max(5, Number(interval) || 5);
    while (attempt === state.loginAttempt && !state.player) {
      await delay(interval * 1000);
      if (attempt !== state.loginAttempt || state.player) return;
      if (state.suspended) continue;
      var res, data;
      try {
        res = await fetch('/api/v1/auth/microsoft/poll/' + encodeURIComponent(flowId), { cache: 'no-store' });
        data = await res.json();
      } catch (err) {
        $('#msStatus').textContent = '网络暂不可用，继续重试…';
        continue;
      }
      if (attempt !== state.loginAttempt || state.player) return;
      if (!res.ok || !data.ok) {
        $('#authError').textContent = 'Microsoft 登录失败：' + ((data && data.error) || ('HTTP ' + res.status));
        $('#msFlow').hidden = true;
        return;
      }
      if (data.interval) interval = Math.max(5, Number(data.interval) || interval);
      if (data.status === 'success' && data.player) {
        showApp(data.player);
        activity('已以玩家 ' + data.player.name + ' 身份进入（Microsoft）。');
        toast('已登录为 ' + data.player.name, false);
        return;
      }
      if (data.status === 'expired') {
        $('#authError').textContent = data.message || 'Microsoft 设备码已过期，请重新开始。';
        $('#msFlow').hidden = true;
        return;
      }
      $('#msStatus').textContent = '等待你在 Microsoft 页面完成授权…';
    }
  }
async function logout() {
  if (state.busy) return;
  try { await request('auth/logout', {}); $('#playerName').value = ''; showGate(''); }
  catch { toast('退出未确认，请重试。',true); }
}
  async function bootstrap() {
    try {
      var res = await fetch('/api/v1/me', { cache: 'no-store' });
      if (res.ok) {
        var data = await res.json();
        if (data?.ok) observeGame(data);
        if (data && data.ok && data.authenticated && data.player) { showApp(data.player); return; }
      }
    } catch (ignored) {}
    showGate('');
  }

$('#offlineForm').onsubmit = event => { event.preventDefault(); offlineLogin(); };
$('#logout').onclick = logout; $('#msStart').onclick = startMicrosoftLogin;
$('#zoom3d').onclick = () => zoomView3D('resetZoom');
$('#locate3d').onclick = () => zoomView3D('focusSelected');
$('#zoomIn3d').onclick = () => zoomView3D('zoomIn');
$('#zoomOut3d').onclick = () => zoomView3D('zoomOut'); $('#recenter3d').onclick = () => zoomView3D('recenter');
$('#filter').oninput = highlight; $('#refresh').onclick = () => sync();
$('#auto').onchange = () => {
  render();
  if (!$('#auto').checked) stopAutomaticRead();
  else if (!state.busy && !document.hidden) sync(0, true);
};
for (const key of ['machine','chest']) $('#' + key + 'Pick').onchange = e => { workshop.inspect(e.target.value); e.target.value = state[key]; };
$('#bpClear').onclick = () => { clearSelection(); renderSelection(); };
$('#bpToMachine').onclick = () => move('player',state.selected,state.machine);
$('#bpToChest').onclick = () => move('player',state.selected,state.chest);
$('#app').addEventListener('click', event => {
  const b = event.target.closest('button'); if (!b || b.disabled || locked()) return;
  const d = b.dataset;
  if (d.slot != null) choose(slotAt(Number(d.slot)));
  if (d.qty && state.selected) quantity().value = d.qty === 'all' ? '' : d.qty === 'half' ? Math.ceil(state.selected.count / 2) : 1;
  if (d.act === 'bpInit') perform({},true);
  if (d.act === 'take') move(d.from,byId(d.from)?.slots.find(s => s.index === Number(d.index)),d.to);
  if (d.act === 'setWorking' && !byId(state.machine)?.readOnly) perform({ type:'machine.setWorking', node:state.machine, expectedMachine:byId(state.machine).metaTileId, expectedWorking:byId(state.machine).working, working:!byId(state.machine).working });
});
const bag = $('#backpack');
bag.ondragstart = e => {
  const el = e.target.closest('[data-slot]'); if (locked() || !el?.draggable) return e.preventDefault();
  state.dragging = true; state.selected = slotAt(Number(el.dataset.slot)); renderSelection();
  e.dataTransfer.setData('text/plain',el.dataset.slot); e.dataTransfer.effectAllowed = 'move';
};
bag.ondragover = e => { if (state.dragging && e.target.closest('[data-slot]')) e.preventDefault(); };
bag.ondrop = e => {
  const el = e.target.closest('[data-slot]'); if (!el || !state.dragging) return;
  e.preventDefault(); state.dragging = false; choose(slotAt(Number(el.dataset.slot)));
};
bag.ondragend = () => { state.dragging = false; };
function poll() { if (!state.suspended && !document.hidden && state.player && !state.busy && !state.read && $('#auto').checked) sync(0, true); }
document.addEventListener('visibilitychange', () => document.hidden ? stopAutomaticRead() : poll());
window.addEventListener('pagehide', () => { state.read?.abort(); state.read = null; });
setInterval(poll,1500); bootstrap();
