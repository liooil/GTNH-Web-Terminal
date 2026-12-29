(() => {
  'use strict';
  const names = { bench:'工作台', furnace:'熔炉', chest:'箱子', cauldron:'炼药锅',
    double_chest:'双箱', furnace_bank:'三联炉', workshop:'小作坊', smeltery:'匠魂冶炼炉' };
  // Controller anchor, then offsets along the right, up and back axes.
  const furnacePlan = [
    ['smeltery',0,1,0,'控制器'], ['tank',-1,1,1,'燃料槽'], ['drain',1,1,1,'排液口'],
    ['brick',0,0,1,'炉底'], ['brick',0,1,2,'背墙'], ['faucet',2,1,1,'龙头'], ['basin',2,0,1,'浇铸盆']
  ];
  const rows = { double_chest:['chest','chest'], furnace_bank:['furnace','furnace','furnace'],
    workshop:['bench','furnace','chest','chest'] };
  const faces = ['north','east','south','west'];
  const directions = ['北','东','南','西'];
  const steps = [[1,0],[0,1],[-1,0],[0,-1]];
  const coords = Array.from({ length:14 }, (_,i) => `<option>${i+1}</option>`).join('');
  const key = p => `${p.cx},${p.cz}`;
  const position = ({x,y=200,z}) => `(${x}, ${y}, ${z})`;

  function mount(ctx) {
    const { root, state } = ctx;
    root.innerHTML = `<div class="bld-tools">
      <label>操作<select class="bld-mode"><option value="place">放置</option><option value="remove">拆除</option></select></label>
      <label>选择蓝图<select class="bld-plan">${Object.entries(names).map(([id,n]) =>
        `<option value="${id}">${n} · ${id === 'smeltery' ? furnacePlan.length : rows[id]?.length || 1} 格</option>`).join('')}</select></label>
      <button type="button" class="bld-turn"></button>
      <button type="button" class="bld-map">3D 选址</button>
      <button type="button" class="bld-stop" hidden>退出选址</button>
    </div>
    <p class="bld-guide"></p>
    <div class="bld-layout" hidden></div>
    <div class="bld-coords">
      <label>主世界区块<select class="bld-site"></select></label>
      <label>区内 X<select class="bld-x">${coords}</select></label>
      <label>区内 Z<select class="bld-z">${coords}</select></label>
      <button type="button" class="bld-check">核对坐标</button>
    </div>
    <div class="bld-summary"><div><b class="bld-point"></b>
      <div class="bld-fuel" hidden>
        <strong class="bld-condition" role="status"></strong>
        <small class="bld-detail"></small>
        <label class="bld-risk" hidden><input type="checkbox" class="bld-accept">我已了解当前没有燃料，仍要建炉。网页不能拆炉。</label>
      </div>
      <p class="bld-cost"></p>
      <p class="bld-note" role="status"></p></div>
      <button class="bld-submit primary" type="button" disabled>确认放置</button>
    </div>`;
    const el = id => root.querySelector('.bld-' + id);
    const mode = el('mode'), plan = el('plan'), site = el('site'), x = el('x'), z = el('z');
    const turn = el('turn'), map = el('map'), stop = el('stop'), check = el('check'), submit = el('submit');
    const removing = () => mode.value === 'remove';
    const smelting = () => plan.value === 'smeltery';
    const target = p => ({x:p.x, y:smelting() ? 201 : 200, z:p.z});
    const shape = () => rows[plan.value] || [plan.value];
    const platforms = () => (state.snapshot?.platforms || []).filter(p => p.dim === 0);
    const blocked = () => sending || ctx.locked() || !site.value || !state.inventory?.exists;
    let rotation = 0, view = null, opening = false, sending = false, generation = 0;
    let pin = null, hover = null, quote = null, sitesKey = '', previewKey = '';
    let suspended = false;
    const accept = el('accept');
    const needsConsent = check => check?.source === 'none' && check.backpackFuel === false;
    accept.onchange = () => {
      if (needsConsent(quote?.result?.fuelCheck)) quote.accepted = accept.checked;
      paint();
    };

    function showFuel(result) {
      const box = el('fuel'), check = result?.fuelCheck, kiln = result?.furnaceCheck;
      const failed = smelting() && !removing() && !!quote?.error;
      const risk = needsConsent(check);
      accept.checked = risk && quote.accepted === true;
      el('risk').hidden = !risk || !result.canBuild;
      box.hidden = !check && !failed && !kiln;
      if (box.hidden) return;
      if (kiln) {
        const output = item => item ? item.label + ' ×' + item.count : '未找到炉方';
        el('condition').textContent = !kiln.available ? '普通炉配方暂时无法检查'
          : kiln.oakBurnTicks == null ? '背包未找到普通橡木原木'
          : kiln.oakBurnTicks > 0 ? '橡木原木 · 每个燃烧 ' + kiln.oakBurnTicks + ' tick' : '当前橡木原木不能作燃料';
        el('detail').textContent = kiln.available
          ? '圆石 → ' + output(kiln.cobblestone) + ' · 陶桶坯 → ' + output(kiln.clayBucketUnfired) : '';
        box.classList.toggle('bld-bad', !kiln.available);
        return;
      }
      const available = check?.source === 'candidate';
      box.classList.toggle('bld-bad', !available && !check?.backpackFuel);
      el('condition').textContent = failed || check.source === 'unavailable' ? '无法检查燃料，请重新核对'
        : (available ? '本区块有候选岩浆源' : '本区块当前无合格岩浆源')
          + (check.backpackFuel ? ' · 背包有可用燃料' : ' · 背包无可用燃料');
      el('detail').textContent = '只检查当前条件，不预留岩浆，不保证可取桶数或燃料充足。网页不能拆炉。';
    }

    function footprint(point) {
      const [dx,dz] = steps[rotation];
      if (smelting()) return furnacePlan.map(([kind,right,up,back]) => ({
        kind, x:point.x + right*dx - back*dz, y:200 + up, z:point.z + right*dz + back*dx
      }));
      return shape().map((kind,i) => ({kind, x:point.x + dx*i, y:200, z:point.z + dz*i}));
    }
    function drawLayout() {
      const box = el('layout');
      box.hidden = !smelting();
      if (box.hidden || box.dataset.face === faces[rotation]) return;
      box.dataset.face = faces[rotation];
      const blocks = footprint({x:0,z:0});
      const left = Math.min(...blocks.map(b => b.x)), top = Math.min(...blocks.map(b => b.z));
      const width = Math.max(...blocks.map(b => b.x)) - left + 1;
      box.innerHTML = [200,201].map(y => `<div><b>Y ${y} · ↑ 北</b><div style="grid-template-columns:repeat(${width},1fr)">` +
        Array.from({length:12}, (_,i) => {
          const x = left + i%width, z = top + Math.floor(i/width);
          const k = blocks.findIndex(b => b.x === x && b.z === z && b.y === y);
          const label = k >= 0 ? furnacePlan[k][4] : !x && !z ? '选址点' : x === blocks[3].x && z === blocks[3].z ? '留空' : '';
          return `<span class="${!x && !z ? 'bld-anchor' : ''}">${label}</span>`;
        }).join('') + '</div></div>').join('');
    }
    function plotAt({x,z}) {
      return platforms().find(p => p.cx === Math.floor(x/16) && p.cz === Math.floor(z/16));
    }
    function obstructed(blocks) {
      if (smelting() && removing()) return '匠魂冶炼炉暂不支持拆除。';
      const plot = plotAt(blocks[0]);
      if (!plot) return '请选择自己的区块。';
      for (const b of blocks) {
        const i = b.x - plot.cx*16, j = b.z - plot.cz*16;
        if (i < 1 || i > 14 || j < 1 || j > 14) return '蓝图越过围栏，请移动或旋转。';
        if (plot.torches?.some(t => t.x === i && t.z === j)) return '火把占用了蓝图位置。';
      }
      return '';
    }
    // Only a pinned cell requests a server quote. Pointer movement is entirely local.
    function paint() {
      const point = pin || hover;
      const blocks = point && footprint(point);
      const problem = point && obstructed(blocks);
      const result = quote?.result;
      const tint = problem || quote?.error || result?.canBuild === false ? 'invalid'
        : !result ? 'plan' : mode.value;
      const signature = JSON.stringify([blocks, rotation, tint]);
      if (view && !suspended && previewKey !== signature) {
        previewKey = signature;
        // The 3D API projects onto XZ and has no models for the individual parts.
        const markers = point && smelting() ? blocks.slice(0,6).map(b => ({...b,kind:'cauldron'})) : blocks;
        view.setPreview(point ? {blocks:markers, facing:faces[rotation], mode:tint} : null);
      }
      el('point').textContent = point ? `${pin ? '已选' : '预览'}${smelting() ? '控制器' : ''} ${position(target(point))} · ${directions[rotation]}向` : '尚未选址';
      showFuel(result);
      el('cost').textContent = result ? (removing() ? '回收：' : '消耗：') + result.materials.map(m =>
        `${m.name} ×${m.need}` + (removing() ? '' : `（有 ${m.have}${m.missing ? '，缺 '+m.missing : ''}）`)).join('、') : '';
      const note = sending ? '正在提交，请稍候…' : !state.inventory?.exists ? '请先创建背包。'
        : !site.value ? '请先领取或加载自己的区块。' : problem || quote?.error || result?.reason
        || (result ? (result.canBuild ? '已通过检查，确认后才会修改世界。' : '当前位置不可用。')
          : quote ? '正在核对位置与背包…' : pin ? '背包或现场已变化，请重新核对坐标。'
          : view ? '点选地面确定位置，右键旋转。' : '打开 3D 选址，或填写区内坐标后核对。');
      if (el('note').textContent !== note) el('note').textContent = note;
      el('note').classList.toggle('bld-bad', tint === 'invalid');
      ctx.onPlacement?.(view && !suspended ? {
        mode:mode.value, plan:names[plan.value],
        point:el('point').textContent, pinned:!!pin
      } : null);
      submit.disabled = blocked() || !!problem || result?.canBuild !== true || result.fuelCheck?.source === 'unavailable'
        || (needsConsent(result.fuelCheck) && !quote.accepted);
    }

    // Ignore unrelated poll revisions, but never approve a different inventory or target.
    function stamp() {
      const blocks = footprint(pin);
      return JSON.stringify([state.player?.uuid, state.inventory?.slots?.map(s => [s.stamp,s.count]),
        (state.snapshot?.nodes || []).filter(n => n.dim === 0 && (n.y === 200 || (smelting() && n.y === 201)) &&
          blocks.some(b => Math.abs(n.x-b.x) + Math.abs(n.z-b.z) <= 1))
          .map(n => [n.id,n.visualType,removing() && n.active,removing() && n.slots])]);
    }
    async function estimate() {
      quote = null;
      if (!pin || blocked() || obstructed(footprint(pin))) return paint();
      const body = { blueprint:plan.value, x:pin.x, y:200, z:pin.z, facing:faces[rotation] };
      const ticket = quote = {body, stamp:stamp(), remove:removing()};
      paint();
      try {
        const {result} = await ctx.request('actions', { type:'build.quote', ...body, ...(ticket.remove ? {remove:true} : {}) });
        if (ticket !== quote) return;
        const expected = {...body,...target(body)};
        if (!result || Object.keys(expected).some(k => result[k] !== expected[k]) || result.remove !== ticket.remove ||
            (smelting() && (!Array.isArray(result.blocks) || result.blocks.length !== furnacePlan.length ||
              !footprint(body).every(b => result.blocks.some(r => r.kind === b.kind && r.x === b.x && r.y === b.y && r.z === b.z)))) ||
            !Array.isArray(result.materials) || (result.canBuild && !result.materials.length)) throw new Error('蓝图预算不匹配，请重新核对。');
        const fuel = result.fuelCheck;
        if (fuel !== undefined && (!smelting() || !fuel || !['candidate','none','unavailable'].includes(fuel.source)
            || (fuel.source !== 'unavailable' && typeof fuel.backpackFuel !== 'boolean'))) {
          throw new Error('燃料预检信息无效，请重新核对。');
        }
        ticket.result = result;
      } catch (err) {
        if (ticket !== quote) return;
        ticket.error = '核对失败：' + err.message;
      }
      render();
    }

    function pick(cell) {
      if (blocked()) return;
      const plot = plotAt(cell);
      if (!plot) return ctx.toast('请选择自己的区块。', true);
      site.value = key(plot);
      x.value = String(cell.x - plot.cx*16); z.value = String(cell.z - plot.cz*16);
      check.disabled = !x.value || !z.value;
      pin = cell; hover = null; estimate();
    }
    function rotate() {
      if (blocked()) return;
      rotation = (rotation + 1) % 4;
      quote = null; render(); if (pin) estimate();
    }
    const handlers = {
      get remove() { return removing(); },
      rotate, pick,
      hover(cell) {
        if (pin || blocked() || (hover?.x === cell?.x && hover?.z === cell?.z)) return;
        hover = cell; paint();
      },
    };
    function detach() {
      view?.setPlacement(null); view = null; previewKey = ''; suspended = false;
      pin = hover = quote = null;
    }
    map.onclick = async () => {
      if (blocked() || opening) return;
      pin = hover = quote = null;
      if (view) return render();
      const token = generation; opening = true; render();
      try {
        const ready = await ctx.openMap();
        if (token !== generation) return;
        if (!ready?.setPlacement) throw new Error();
        view = ready; view.setPlacement(handlers);
      } catch {
        if (token === generation) ctx.toast('3D 不可用，仍可通过区内坐标建拆。', true);
      } finally {
        if (token === generation) { opening = false; render(); }
      }
    };
    turn.onclick = rotate;
    stop.onclick = () => { detach(); render(); };
    mode.onchange = plan.onchange = () => { quote = null; render(); if (pin) estimate(); };
    site.onchange = x.onchange = z.onchange = () => { pin = hover = quote = null; render(); };
    check.onclick = () => {
      if (!site.value || !x.value || !z.value) return;
      const [cx,cz] = site.value.split(',').map(Number);
      pick({x:cx*16 + Number(x.value), z:cz*16 + Number(z.value)});
    };

    submit.onclick = async () => {
      const ticket = quote, token = generation;
      render();
      if (!ticket || ticket !== quote || submit.disabled) return;
      const verb = ticket.remove ? '拆除' : '放置';
      const description = `${verb}${names[ticket.body.blueprint]} · ${position(target(ticket.body))}`
        + (smelting() ? ` · 朝${directions[rotation]}（暂不可拆）` : '');
      const fuel = ticket.result.fuelCheck;
      const warning = fuel ? el('condition').textContent + '。网页不能拆炉。\n' : '';
      if (!window.confirm(`确认${description}？\n${warning}${el('cost').textContent}`)) return;
      if (blocked() || ticket !== quote || ticket.stamp !== stamp()) return;
      const consent = fuel ? {expectedLavaSource:fuel.source} : {};
      if (needsConsent(fuel)) {
        if (!ticket.accepted) return;
        consent.confirmNoFuel = true;
      }
      sending = true; quote = null; render();
      let revision = 0;
      try {
        const result = await ctx.action({type:ticket.remove ? 'build.remove' : 'build.place', ...ticket.body, ...consent});
        if (token !== generation) return;
        revision = result?.minRevision || 0;
        ctx.toast('已' + description);
      } catch (err) {
        if (token !== generation) return;
        ctx.toast(!err.status || err.status === 504 ? '结果未确认，请核对背包与区块后再操作。' : err.message, true);
      } finally {
        if (token === generation) {
          pin = hover = null;
          try { await ctx.sync(revision); }
          finally { if (token === generation) { sending = false; render(); } }
        }
      }
    };

    function render() {
      if (view && view !== state.view3d) detach();
      const keys = platforms().map(key);
      if (keys.join(';') !== sitesKey) {
        sitesKey = keys.join(';');
        const prev = site.value;
        site.replaceChildren(...keys.map(id => new Option(`(${id})`,id)));
        if (keys.includes(prev)) site.value = prev;
        else { pin = hover = quote = null; if (!keys.length) detach(); }
      }
      if (quote && quote.stamp !== stamp()) quote = null;
      const disabled = blocked() || opening;
      for (const control of [mode,plan,site,x,z,map,turn]) control.disabled = disabled;
      mode.querySelector('[value=remove]').disabled = smelting();
      plan.querySelector('[value=smeltery]').disabled = removing();
      check.disabled = disabled || !x.value || !z.value;
      stop.hidden = !view; stop.disabled = sending;
      map.textContent = opening ? '打开中…' : view ? '重新选址' : '3D 选址';
      turn.textContent = `旋转 ↻ · 朝${directions[rotation]}`;
      submit.textContent = removing() ? '确认拆除' : '确认放置';
      submit.classList.toggle('bld-remove', removing());
      const row = shape().map(id => names[id]).join(' → ');
      drawLayout();
      el('guide').textContent = smelting()
        ? '选控制器正下方的地面。3D 仅标出占地，分层图随朝向旋转。建成后到冶炼面板操作，暂不支持拆除。'
        : (shape().length > 1 ? `${row} · 从首格向${directions[(rotation+1)%4]}展开。` : row + '。')
        + (removing() ? '清空后再拆；双箱请用双箱蓝图。' : '只用背包里的成品方块，避开火把和围栏。')
        + (view ? '拖动平移，右键旋转，点选后核对。' : '');
      paint();
    }
    function reset() {
      generation++; detach(); opening = sending = false; rotation = 0;
      mode.value = 'place'; plan.value = 'bench'; x.value = z.value = '1';
      site.replaceChildren(); sitesKey = ''; paint();
    }
    render();
    // Returning from another dock tab must not reset the pinned cell or its quote.
    function begin(next) {
      if (blocked() || opening) return;
      if (next === 'remove' && smelting()) {
        ctx.toast('匠魂冶炼炉暂不可拆，请先选择其他蓝图。', true);
        return;
      }
      if (next && mode.value !== next) {
        mode.value = next;
        pin = hover = quote = null;
        render();
      }
      if (!view) return map.onclick();
    }
    function stopPlacement() {
      if (sending) return;
      if (opening) { generation++; opening = false; }
      detach(); render();
    }
    function suspend(value) {
      if (!view || value === suspended) return;
      suspended = value;
      previewKey = '';
      view.setPlacement(value ? null : handlers);
      render();
    }
    return {render, reset, begin, rotate, stopPlacement, suspend};
  }
  window.Building = { mount };
})();
