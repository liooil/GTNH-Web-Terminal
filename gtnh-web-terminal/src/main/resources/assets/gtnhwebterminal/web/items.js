'use strict';
// Read-only guide. Never infer a recipe by name or use a lookup as an inventory action.
window.itemGuide = (() => {
  const dialog = $('#itemDialog'), tip = $('#itemTip'), body = $('#recipeBody');
  let current, pending, hovered, next, offsets = [0];
  const clean = value => esc(String(value ?? '').replace(/§[0-9A-FK-OR]/gi, ''));
  const resolve = (from,index) => from === "player" ? slotAt(index) : byId(from)?.slots.find(s => s.index === index);
  function describe(s,compact) {
    const details = [];
    if (s.material) details.push(`材料：${clean(s.material)}`);
    if (s.durability) details.push(`耐久 ${num(s.durability.remaining)} / ${num(s.durability.max)}`);
    if (s.unbreakable) details.push('不可破坏');
    if (s.chargeEU != null) details.push(`电量 ${num(s.chargeEU)} EU`);
    if (s.repairCost) details.push(`铁砧惩罚 ${num(s.repairCost)}`);
    if (s.maxStack > 1) details.push(`每组最多 ${s.maxStack}`);
    const extras = (s.enchants || []).map(v => `<span class="ench">${clean(v)}</span>`).join(" ");
    const lore = (s.lore || []).map(v => `<p class="lore">${clean(v)}</p>`).join("");
    return `<div class="identity">${icon(s,"guide-icon")}<div><b ${compact ? "" : 'id="itemTitle"'}>${clean(s.label)} ×${s.count}</b>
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
    if (!el || dialog.open || state.dragging || locked()) return;
    const s = resolve(el.dataset.inspect,Number(el.dataset.index)); if (!s?.count) return;
    hovered = el;
    tip.innerHTML = describe(s,true) + '<div class="tip-foot">R 来源　 U 用途　 右键 详情</div>';
    tip.hidden = false; const rect = el.getBoundingClientRect();
    const top = rect.bottom + 8 + tip.offsetHeight < innerHeight ? rect.bottom + 8 : rect.top - tip.offsetHeight - 8;
    tip.style.top = Math.max(6,top) + 'px'; tip.style.left = Math.max(6,Math.min(rect.left,innerWidth-tip.offsetWidth-6)) + 'px';
  }
  function stop() { pending?.abort(); pending = null; }
  function close() { hideTip(); stop(); current = null; if (dialog.open) dialog.close(); }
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
    $('#uses').setAttribute('aria-pressed',String(uses)); $('#sources').setAttribute('aria-pressed',String(!uses));
    $('#prevPage').disabled = $('#nextPage').disabled = true; $('#pageNo').textContent = '';
    body.textContent = '正在查询服务器配方…'; body.scrollTop = 0;
    try {
      const {result} = await request('recipes',{from,fromSlot:slot.index,expectedFrom:slot.stamp,uses,offset:pages.at(-1)},controller.signal);
      if (pending !== controller) return;
      offsets = pages; next = result.nextOffset;
      body.innerHTML = result.recipes.map(recipe).join('') || '<p class="empty">在已支持的配方中没有找到匹配项。</p>';
      body.insertAdjacentHTML("beforeend",'<p class="scope">仅列出研磨、熔炉和可解析的合成配方。可替代材料只展示一种示例，配方不代表当前可制作。</p>');
      $('#pageNo').textContent = `第 ${pages.length} 页`; $('#prevPage').disabled = pages.length < 2; $('#nextPage').disabled = !result.more;
    } catch (err) {
      if (pending !== controller) return;
      if (err.status === 401) return showGate('会话已过期，请重新登录。');
      body.textContent = err.status === 409 ? '槽位已变化，请刷新背包。' : '查询失败，请点击上方标签重试。';
    } finally { clearTimeout(timer); if (pending === controller) pending = null; }
  }
  function open(from,slot,uses=false) {
    if (!slot?.count || locked() || state.dragging) return;
    hideTip(); current = {from,slot,uses};
    $('#facts').innerHTML = describe(slot,false);
    if (typeof guidance!=='undefined' && guidance) {
      const source=document.createElement('button');
      source.type='button'; source.textContent='来源与用途';
      source.onclick=()=>{close(); guidance.lookup(slot.item);};
      $('#facts').append(source);
    }
    dialog.showModal(); query(uses);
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
    if (e.ctrlKey || e.metaKey || e.altKey || e.isComposing || e.repeat || e.target.matches('input,select,textarea,[contenteditable]')) return;
    const key = e.key.toLowerCase(); if (key === 'escape') { hideTip(); return; }
    if (key !== 'r' && key !== 'u') return;
    const uses = key === 'u';
    const el = hovered || e.target.closest('[data-inspect]');
    if (dialog.open) query(uses); else if (el) fromElement(el,uses); else open('player',state.selected,uses);
  });
  $('#inspectItem').onclick = () => open('player',state.selected);
  $('#sources').onclick = () => query(false); $('#uses').onclick = () => query(true);
  $('#prevPage').onclick = () => query(current.uses,offsets.slice(0,-1));
  $('#nextPage').onclick = () => query(current.uses,[...offsets,next]);
  $('#closeItem').onclick = close; dialog.oncancel = close;
  dialog.onclick = e => {
    if (e.target !== dialog) return; const r = dialog.getBoundingClientRect();
    if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) close();
  };
  return {close,refresh};
})();
