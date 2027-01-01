'use strict';
// Inspect one real slot. The server verifies its stamp on every page.
window.SlotRecipes = (() => {
  const dock = $('#dockBody'), tip = $('#itemTip');
  const panel = document.createElement('section');
  panel.id = 'slotRecipes';
  panel.className = 'panel';
  panel.setAttribute('aria-label','槽位配方');
  panel.innerHTML = `
    <div id="facts"></div>
    <div id="directions" class="row">
      <button id="sources">来源 <kbd>R</kbd></button>
      <button id="uses">用途 <kbd>U</kbd></button>
      <button id="dismissRecipes" aria-label="关闭配方">关闭</button>
    </div>
    <div id="recipeBody" aria-live="polite"></div>
    <div class="pager row"><span id="pageNo"></span><button id="prevPage">上一页</button><button id="nextPage">下一页</button></div>`;
  const field = id => panel.querySelector('#' + id);
  const body = field('recipeBody');
  let current, pending, hovered, next, offsets = [0];
  const clean = value => esc(String(value ?? '').replace(/§[0-9A-FK-OR]/gi, ''));
  const resolve = (from,index) => from === "player" ? slotAt(index) : byId(from)?.slots.find(s => s.index === index);
  function describe(s) {
    const details = [];
    if (s.material) details.push(`材料：${clean(s.material)}`);
    if (s.durability) details.push(`耐久 ${num(s.durability.remaining)} / ${num(s.durability.max)}`);
    if (s.unbreakable) details.push('不可破坏');
    if (s.chargeEU != null) details.push(`电量 ${num(s.chargeEU)} EU`);
    if (s.repairCost) details.push(`铁砧惩罚 ${num(s.repairCost)}`);
    if (s.maxStack > 1) details.push(`每组最多 ${s.maxStack}`);
    const extras = (s.enchants || []).map(v => `<span class="ench">${clean(v)}</span>`).join(" ");
    const lore = (s.lore || []).map(v => `<p class="lore">${clean(v)}</p>`).join("");
    return `<div class="identity">${icon(s,"stack-icon")}<div><b>${clean(s.label)} ×${s.count}</b>
      <code>${esc(s.item)}:${s.meta}</code></div></div><div class="attributes">${details.join("　·　")}</div>${extras}${lore}`;
  }
  function ingredient(s) {
    if (!s) return '<span class="ingredient gap" aria-label="空格"></span>';
    const alt = s.alternatives > 1 ? `<small>${s.alternatives} 种可选</small>` : "";
    const chance = s.chance != null && s.chance < 10000 ? `<small class="bonus">${s.chance / 100}% 概率</small>` : "";
    return `<div class="ingredient" title="${attr(s.item)}:${s.meta === 32767 ? "*" : s.meta}">${icon(s,"ingredient-icon")}<span>${clean(s.label)}
      <b>${s.count === 0 ? "不消耗" : "×" + s.count}</b>${chance}${alt}</span></div>`;
  }
  function recipe(r) {
    const kind = ({macerator:'研磨机',smelting:'熔炉',crafting:r.shaped ? '有序合成' : '无序合成'})[r.kind] || r.kind;
    const cost = r.eut != null ? `${num(r.eut)} EU/t　·　${num(r.ticks)} ticks　·　${num(r.eut * r.ticks)} EU` : "";
    const grid = r.shaped && r.width > 0 ? `class="matrix" style="--cols:${Number(r.width)}"` : "";
    return `<section class="recipe" data-kind="${attr(r.kind)}"><div class="row"><strong>${esc(kind)}</strong><small>${cost}</small></div>
      <div class="formula"><div ${grid}>${r.inputs.map(ingredient).join("")}</div><span class="arrow">→</span>
      <div>${r.outputs.map(ingredient).join("")}</div></div></section>`;
  }
  function hideTip() { hovered = null; tip.hidden = true; }
  function showTip(el) {
    if (!el || state.dragging || locked()) return;
    const s = resolve(el.dataset.inspect,Number(el.dataset.index)); if (!s?.count) return;
    hovered = el;
    tip.innerHTML = describe(s) + '<div class="tip-foot">R 来源　 U 用途　 右键 详情</div>';
    tip.hidden = false; const rect = el.getBoundingClientRect();
    const top = rect.bottom + 8 + tip.offsetHeight < innerHeight ? rect.bottom + 8 : rect.top - tip.offsetHeight - 8;
    tip.style.top = Math.max(6,top) + 'px'; tip.style.left = Math.max(6,Math.min(rect.left,innerWidth-tip.offsetWidth-6)) + 'px';
  }
  function stop() { pending?.abort(); pending = null; }
  function close() {
    hideTip();
    if (!current) return false;
    stop();
    panel.remove();
    body.replaceChildren();
    field('facts').replaceChildren();
    dock.scrollTop = current.scroll;
    current = null;
    return true;
  }
  function refresh() {
    if (hovered && (!hovered.isConnected || !hovered.dataset.inspect || locked())) hideTip();
    if (current && current.slot.stamp !== resolve(current.from,current.slot.index)?.stamp) {
      close(); toast('槽位已变化，请重新查看物品。',true);
    }
  }
  async function query(uses, pages = [0]) {
    if (!current) return; stop();
    const {from,slot} = current; const controller = pending = new AbortController();
    const timer = setTimeout(() => controller.abort(),8000);
    current.uses = uses;
    field('uses').setAttribute('aria-pressed',String(uses)); field('sources').setAttribute('aria-pressed',String(!uses));
    field('prevPage').disabled = field('nextPage').disabled = true; field('pageNo').textContent = '';
    dock.scrollTop = 0;
    body.textContent = '正在查询服务器配方…'; body.scrollTop = 0;
    try {
      const {result} = await request('recipes',{from,fromSlot:slot.index,expectedFrom:slot.stamp,uses,offset:pages.at(-1)},controller.signal);
      if (pending !== controller) return;
      offsets = pages; next = result.nextOffset;
      body.innerHTML = result.recipes.map(recipe).join('') || '<p class="empty">在已支持的配方中没有找到匹配项。</p>';
      field('pageNo').textContent = `第 ${pages.length} 页`; field('prevPage').disabled = pages.length < 2; field('nextPage').disabled = !result.more;
    } catch (err) {
      if (pending !== controller) return;
      if (err.status === 401) return showGate('会话已过期，请重新登录。');
      body.textContent = err.status === 409 ? '槽位已变化，请刷新背包。' : '查询失败，请点击上方标签重试。';
    } finally { clearTimeout(timer); if (pending === controller) pending = null; }
  }
  function open(from,slot,uses=false) {
    if (!slot?.count || locked() || state.dragging || $('#dock').hidden) return;
    hideTip();
    current = {from,slot,uses,scroll:current?.scroll ?? dock.scrollTop};
    field('facts').innerHTML = describe(slot);
    if (!panel.isConnected) dock.prepend(panel);
    field(uses ? 'uses' : 'sources').focus({preventScroll:true});
    query(uses);
  }
  function fromElement(el,uses) {
    const from = el.dataset.inspect; open(from,resolve(from,Number(el.dataset.index)),uses);
  }
  const app = $('#app');
  app.addEventListener('pointerover',e => {
    const el = e.target.closest('[data-inspect]'); if (e.pointerType === 'mouse' && el && hovered !== el) showTip(el);
  });
  app.addEventListener('pointerout',e => { if (hovered && !hovered.contains(e.relatedTarget)) hideTip(); });
  app.addEventListener('focusin',e => { if (e.target.matches('[data-inspect]:focus-visible')) showTip(e.target); });
  app.addEventListener('focusout',hideTip); app.addEventListener('dragstart',hideTip);
  window.addEventListener('scroll',hideTip,true); window.addEventListener('blur',hideTip);
  app.addEventListener('contextmenu',e => {
    const el = e.target.closest('[data-inspect]'); if (el) { e.preventDefault(); fromElement(el,false); }
  });
  app.addEventListener('click',e => {
    hideTip(); const el = e.target.closest('.armor-slot[data-inspect], .inspect-row');
    if (el) fromElement(el,el.dataset.inspect !== 'player');
  });
  document.addEventListener('keydown',e => {
    if (shortcutBlocked(e) || $('#questAtlas').open) return;
    const key = e.key.toLowerCase(); if (key === 'escape') { hideTip(); return; }
    if (key !== 'r' && key !== 'u') return;
    const uses = key === 'u';
    const el = hovered || e.target.closest('[data-inspect]');
    if (el) fromElement(el,uses);
    else if (current) query(uses);
    else open('player',state.selected,uses);
  });
  $('#inspectItem').onclick = () => open('player',state.selected);
  field('sources').onclick = () => query(false); field('uses').onclick = () => query(true);
  field('prevPage').onclick = () => query(current.uses,offsets.slice(0,-1));
  field('nextPage').onclick = () => query(current.uses,[...offsets,next]);
  field('dismissRecipes').onclick = close;
  return {close,refresh};
})();
