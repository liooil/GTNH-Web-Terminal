'use strict';

// The server ticks the real furnace. Snapshot polls only update values, never replace the controls.
window.Furnace = {
  mount({root, state, locked, action, sync, toast}) {
    const make = (parent, tag, className, text) => {
      const el = document.createElement(tag);
      if (className) el.className = className;
      if (text) el.textContent = text;
      parent.append(el);
      return el;
    };
    root.hidden = true;
    make(root, 'style').textContent = `
      .kiln-panel{display:grid;gap:10px;min-width:0}
      .kiln-line,.kiln-picker{display:flex;align-items:center;gap:7px;min-width:0}
      .kiln-line strong,.kiln-item{min-width:0;flex:1;overflow-wrap:anywhere}
      .kiln-item{display:flex;align-items:center;gap:6px;font-size:13px}
      .kiln-item img{width:26px;height:26px;object-fit:contain;image-rendering:pixelated}
      .kiln-line small,.kiln-note{color:var(--muted);font-size:12px}
      .kiln-line button{padding:6px 8px;white-space:nowrap}
      .kiln-picker select{flex:1;max-width:none}.kiln-picker input{width:6em;font-size:12px}
      .kiln-status{color:var(--gold)}.kiln-controls{display:grid;gap:8px}
      .kiln-line progress{min-width:0;flex:1;height:9px;accent-color:var(--accent)}
      .kiln-line .kiln-heat{accent-color:var(--gold)}
    `;
    const panel = make(root, 'article', 'kiln-panel');
    const header = make(panel, 'div', 'kiln-line');
    const title = make(header, 'strong'), status = make(header, 'span', 'kiln-status');
    function meter(label, cls) {
      const line = make(panel, 'div', 'kiln-line');
      make(line, 'small', '', label);
      const bar = make(line, 'progress', cls), text = make(line, 'small');
      bar.setAttribute('aria-label', label);
      return (value, max) => {
        bar.hidden = !max || max < value;
        bar.max = Math.max(1, max || 0); bar.value = value;
        text.textContent = bar.hidden ? `${value} ticks` : `${value} / ${max} ticks`;
      };
    }
    const heat = meter('余火', 'kiln-heat'), cook = meter('烧炼');
    const note = make(panel, 'p', 'kiln-note');
    const controls = make(panel, 'div', 'kiln-controls');
    const picker = make(controls, 'div', 'kiln-picker');
    const bag = make(picker, 'select'), count = make(picker, 'input');
    bag.setAttribute('aria-label', '从背包选择原料或燃料');
    Object.assign(count, {type:'number', min:'1', max:'64', step:'1', placeholder:'整组'});
    count.setAttribute('aria-label', '放入数量，留空整组');
    const rows = ['原料', '燃料', '产物'].map((label, i) => {
      const line = make(controls, 'div', 'kiln-line');
      make(line, 'small', '', label);
      const item = make(line, 'span', 'kiln-item');
      const image = make(item, 'img'), text = make(item, 'span');
      image.alt = ''; item.dataset.index = String(i);
      const button = (caption, deposit) => {
        const b = make(line, 'button', '', caption);
        b.type = 'button'; b.setAttribute('aria-label', caption + label);
        b.onclick = () => move(i, deposit);
        return b;
      };
      return {item, image, text, put:i < 2 ? button('放入', true) : null, take:button('取回', false)};
    });

    let optionsKey = '', pending = false, generation = 0;
    const current = () => state.snapshot?.nodes?.find(n => n.id === state.machine && n.visualType === 'furnace');
    const slot = (node, i) => node.slots.find(s => s.index === i);
    const choices = () => (state.inventory?.slots || []).filter(s => s.index >= 0 && s.index < 36 && s.count && s.stamp);
    const key = s => `${s.index}:${s.stamp}`;
    function render() {
      const node = current();
      root.hidden = !node;
      if (!node) return;
      title.textContent = node.label;
      status.textContent = node.active ? (node.progress ? '烧炼中' : '燃烧中') : '未点燃';
      heat(node.burnTime, node.burnTimeMax); cook(node.progress, node.progressMax);
      controls.hidden = !!node.readOnly;
      note.textContent = node.readOnly ? '此熔炉仅供查看。' : '从背包选择物品，分别放入原料和燃料。取回时移至背包。';
      if (node.readOnly) return;
      const items = choices(), fingerprint = items.map(key).join(",");
      if (fingerprint !== optionsKey || !bag.options.length) {
        const selected = bag.value;
        optionsKey = fingerprint;
        bag.replaceChildren(new Option(items.length ? '选择背包物品' : '背包暂无物品', ''));
        for (const s of items) bag.add(new Option(`#${s.index} · ${s.label} ×${s.count}`, key(s)));
        if (items.some(s => key(s) === selected)) bag.value = selected;
      }
      const blocked = locked() || pending || !state.inventory?.exists;
      bag.disabled = count.disabled = blocked || !items.length;
      rows.forEach(({item, image, text, put, take}, i) => {
        const s = slot(node, i);
        text.textContent = s ? `${s.label} ×${s.count}` : '空';
        image.hidden = !availableArt(s?.icon);
        if (!image.hidden && image.getAttribute('src') !== s.icon) {
          image.onerror = () => { forgetArt(s.icon); image.hidden = true; };
          image.src = s.icon;
        }
        if (s) item.dataset.inspect = node.id; else delete item.dataset.inspect;
        if (put) put.disabled = blocked || !bag.value;
        take.disabled = blocked || !s?.stamp;
      });
    }
    bag.onchange = render;

    async function move(i, deposit) {
      const node = current();
      if (!node || node.readOnly || locked() || pending || !state.inventory?.exists) return;
      const target = slot(node, i);
      const source = deposit ? choices().find(s => key(s) === bag.value) : target;
      if (!source?.stamp) return toast('槽位已变化，请重新选择。', true);
      const payload = {type:'inventory.move', from:deposit ? 'player' : node.id, to:deposit ? node.id : 'player',
        fromSlot:source.index, expectedFrom:source.stamp};
      if (deposit) {
        payload.toSlot = i; payload.expectedTo = target?.stamp ?? 'empty';
        if (!count.validity.valid || Number(count.value) > source.count) {
          return toast(`请输入 1 至 ${source.count} 的整数，或留空放入整组。`, true);
        }
        if (count.value) payload.count = Number(count.value);
      }
      const ticket = generation;
      pending = true; render();
      let revision = 0;
      try {
        const result = await action(payload);
        if (ticket !== generation || !result) return;
        revision = result.minRevision || 0;
        toast(`${deposit ? '已放入' : '已取回'} ${result.label} ×${result.moved}${result.partial ? '（部分移动）' : ''}`);
      } catch (err) {
        if (ticket !== generation) return;
        const message = !err.status || err.status === 504 ? '操作结果未确认，请核对熔炉和背包。'
          : /Slot has changed|Source slot is empty/.test(err.message) ? '槽位已变化，请重新选择。'
          : /compatible space/.test(err.message) ? (deposit ? '该槽无法接收，请检查配方、燃料和余量。' : '背包空间不足。')
          : '操作失败：' + err.message;
        toast(message, true);
      } finally {
        if (ticket === generation) {
          try { await sync(revision); }
          finally { if (ticket === generation) { pending = false; render(); } }
        }
      }
    }
    function reset() {
      generation++; pending = false; optionsKey = '';
      root.hidden = true; bag.replaceChildren(); count.value = '';
    }
    return {render, reset};
  }
};
