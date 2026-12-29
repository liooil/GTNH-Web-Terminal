(() => {
  'use strict';
  const coords = Array.from({length:14}, (_,i) => `<option>${i+1}</option>`).join('');
  const actions = {lava:'取岩浆', fuel:'加入燃料', load:'投入玻璃粉', pour:'浇铸', take:'取出透明玻璃'};
  const key = n => `${n.x},${n.z}`;

  function mount({root,state,locked,action,sync,toast}) {
    root.innerHTML = `<div class="bld-coords">
      <label>冶炼炉控制器<select class="fdy-node"></select></label>
      <button type="button" class="fdy-refresh">刷新炉况</button>
    </div>
    <div class="bld-coords fdy-manual" hidden>
      <label>主世界区块<select class="fdy-site"></select></label>
      <label>区内 X<select class="fdy-x">${coords}</select></label>
      <label>区内 Z<select class="fdy-z">${coords}</select></label>
    </div>
    <p class="bld-guide fdy-note" role="status"></p>
    <section class="fdy-status" hidden>
      <div class="fdy-grid">
        <div><b>燃料槽</b><strong class="fdy-tank"></strong><small class="fdy-heat"></small></div>
        <div><b>熔融玻璃</b><strong class="fdy-liquid"></strong><small class="fdy-in"></small></div>
        <div><b>浇铸盆</b><strong class="fdy-basin"></strong><small class="fdy-out"></small></div>
      </div>
      <p class="bld-guide fdy-bag"></p>
      <div class="fdy-ops">${Object.entries(actions).map(([k,title]) =>
        `<button type="button" class="fdy-${k}" disabled>${title}</button>`).join('')}</div>
      <p class="bld-guide fdy-recipe"></p>
    </section>
    <details class="fdy-help"><summary>如何从零浇出透明玻璃？</summary>
      <ol><li>研钵磨黏土球，合成黏土粉。用烧好的陶桶取水，配沙、砂砾和黏土粉做砂浆。用木模制砖坯，在普通熔炉烧成焦黑砖。</li>
      <li>合成控制器、燃料槽、排液口、焦黑砖块 ×2、龙头和浇铸盆，在建造面板放置匠魂冶炼炉。</li>
      <li>用空陶桶取本区块地下的岩浆源；没有安全可取的源则无法取桶。加入燃料会消耗陶桶。</li>
      <li>每次投一份玻璃粉，熔化后浇铸，冷却后取出。背包内集齐 256 块匠魂透明玻璃即可在区块面板补顶，无需转成原版玻璃。</li></ol>
    </details>`;
    const el = k => root.querySelector('.fdy-' + k);
    const node = el('node'), site = el('site'), x = el('x'), z = el('z');
    const unavailable = () => locked() || !state.inventory?.exists;
    let sites = '', nodes = '', selected = null, status = null, error = '';
    let generation = 0, writing = false, reading = false, nextRead = 0;

    function choose() {
      if (node.value) {
        const [x,z] = node.value.split(',').map(Number);
        return {x,y:201,z};
      }
      if (!site.value) return null;
      const [cx,cz] = site.value.split(',').map(Number);
      return {x:cx*16 + Number(x.value), y:201, z:cz*16 + Number(z.value)};
    }
    function select(p) {
      generation++; selected = p; status = null; reading = false; error = ''; nextRead = 0;
    }
    function targets() {
      const plots = (state.snapshot?.platforms || []).filter(p => p.dim === 0).map(p => `${p.cx},${p.cz}`);
      const found = (state.snapshot?.nodes || []).filter(n => n.dim === 0 && n.y === 201 && n.visualType === 'smeltery');
      const keys = found.map(key);
      if (plots.join(';') !== sites) {
        sites = plots.join(';');
        const old = site.value;
        site.replaceChildren(...plots.map(k => new Option(`(${k})`, k)));
        if (plots.includes(old)) site.value = old;
      }
      if (keys.join(';') !== nodes || !node.options.length) {
        nodes = keys.join(';');
        const old = node.value;
        node.replaceChildren(...found.map(n => new Option(`(${n.x}, 201, ${n.z})`, key(n))), new Option('手动定位 · Y 201', ''));
        const preferred = found.find(n => n.id === state.machine);
        if (keys.includes(old) || (selected && !old)) node.value = old;
        else if (preferred) node.value = key(preferred);
      }
      el('manual').hidden = !!node.value;
      if (selected && key(selected) !== node.value && (node.value || !site.value || key(selected) !== key(choose()))) select(null);
      if (!selected && node.value) select(choose());
    }
    function buckets(suffix) {
      return (state.inventory?.slots || []).filter(s => s.index >= 0 && s.index < 36 &&
        s.item === 'IguanaTweaksTConstruct:clayBucket' + suffix).reduce((sum,s) => sum + s.count, 0);
    }
    function paint() {
      const blocked = unavailable() || writing;
      for (const control of [node,site,x,z]) control.disabled = blocked;
      el('refresh').disabled = blocked || reading || !choose();
      const s = status, empty = buckets('Fired'), lava = buckets('Lava');
      const enabled = {lava:empty > 0, fuel:s?.canFuel, load:s?.canLoad, pour:s?.canPour, take:s?.canTake};
      for (const k of Object.keys(actions)) el(k).disabled = blocked || !s?.formed || !enabled[k];
      el('status').hidden = !s;
      const note = writing ? '正在提交，请稍候…' : error || (!selected
        ? '请先放置匠魂冶炼炉，或填写控制器的区内坐标后刷新。' : !s ? '正在读取炉况…'
        : !s.formed ? '炉体尚未成型，请检查结构和炉腔。' : s.ready ? '冷却完成，请取出透明玻璃。'
        : s.pouring ? '正在浇铸，请等待冷却。' : s.canPour ? '熔融玻璃已足够，可以浇铸。'
        : !s.fuelMb && !s.fuelTicks ? s.canFuel ? '背包里已有燃料，请加入燃料槽。'
          : empty ? '可用空陶桶取一桶岩浆。' : '缺燃料。先烧制陶桶，再取岩浆。'
        : s.inputs ? '玻璃粉正在炉中，等待熔化。' : s.canLoad ? '可以投入一份玻璃粉。' : '请检查背包中的玻璃粉及炉内余量。');
      if (el('note').textContent !== note) el('note').textContent = note;
      el('note').classList.toggle('bld-bad', !!error);
      if (!s) return;
      el('tank').textContent = `${s.fuelMb} mB · ${s.temperature} °C`;
      el('heat').textContent = `余热 ${s.fuelTicks} tick`;
      el('liquid').textContent = `${s.moltenMb} / ${s.capacityMb} mB`;
      el('in').textContent = `投料槽 ${s.inputs} / ${s.slots}`;
      el('basin').textContent = s.ready ? '已冷却' : s.pouring ? '浇铸中' : s.basinMb ? '冷却中' : '空';
      el('out').textContent = `${s.basinMb} / ${s.perBlockMb} mB`;
      el('bag').textContent = `背包 · 空陶桶 ${empty} · 陶桶岩浆 ${lava} · 玻璃粉 ${s.dust} · 透明玻璃 ${s.clear} / 256`;
      el('recipe').textContent = `玻璃粉 ×1 → ${s.perDustMb} mB（熔点 ${s.meltingPoint} °C） · 每块消耗 ${s.perBlockMb} mB`;
    }

    // Use the workshop's own render cadence. No timers survive a tab or player change.
    async function refresh() {
      if (!selected || unavailable() || writing || reading) return;
      const ticket = generation, p = selected;
      reading = true; paint();
      try {
        const result = await action({type:'foundry.status',...p});
        if (ticket !== generation) return;
        if (!result || key(result) !== key(p) || result.y !== p.y || typeof result.formed !== 'boolean')
          throw new Error('控制器状态不匹配，请重新定位。');
        status = result; error = '';
      } catch (err) {
        if (ticket !== generation) return;
        status = null; error = '读取失败：' + err.message;
      } finally {
        if (ticket === generation) {
          reading = false; nextRead = Date.now() + (error ? 10000 : 1000); paint();
        }
      }
    }
    async function run(k) {
      paint();
      if (!selected || el(k).disabled) return;
      if (k === 'lava' && !window.confirm('用一个空陶桶取走控制器所在区块的一格地下岩浆源？加入燃料后陶桶会消耗。')) return;
      const ticket = ++generation;
      writing = true; reading = false; paint();
      let revision = 0;
      try {
        const result = await action({type:'foundry.' + k,...selected});
        if (ticket !== generation) return;
        revision = result?.minRevision || 0;
        toast(k === 'lava' ? '已取一桶岩浆，请点击「加入燃料」。' : actions[k] + '成功');
      } catch (err) {
        if (ticket !== generation) return;
        toast(!err.status || err.status === 504 ? '结果未确认，请核对背包和炉况后再操作。' : err.message, true);
      } finally {
        if (ticket === generation) {
          status = null;
          try { await sync(revision); }
          finally {
            if (ticket === generation) { writing = false; nextRead = 0; render(); }
          }
        }
      }
    }
    function render() {
      if (!writing) targets();
      if (selected && Date.now() >= nextRead && !reading && !writing && !unavailable()) refresh();
      else paint();
    }
    function reset() {
      select(null); writing = false; sites = nodes = '';
      node.replaceChildren(); site.replaceChildren(); x.value = z.value = '1';
      el('status').hidden = true; el('note').textContent = '';
    }
    node.onchange = site.onchange = x.onchange = z.onchange = () => { select(null); render(); };
    el('refresh').onclick = () => { if (!selected) select(choose()); refresh(); };
    for (const k of Object.keys(actions)) el(k).onclick = () => run(k);
    render();
    function focusNode(target) {
      if (writing || !target || target.visualType !== 'smeltery') return;
      if (node.value !== key(target)) {
        node.value = key(target);
        node.onchange();
      }
    }
    return {render, reset, focusNode};
  }
  window.Foundry = {mount};
})();
