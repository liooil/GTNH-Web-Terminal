'use strict';
// Like CraftAtlas, keep the item index independent of the current target.
// Only the server decides the recipes, available materials and actual yield.
window.Craft = (() => {
  const label = item => item.label || item.item;
  const id = item => item.item + ':' + item.meta;
  const title = item => label(item) + ' ×' + item.count;
  function node(tag, cls, text) {
    const el = document.createElement(tag);
    el.className = 'craft-' + cls;
    if (text != null) el.textContent = text;
    return el;
  }

  function itemNode(item, cls, click) {
    const el = node(click ? 'button' : 'div', cls);
    el.title = label(item) + ' · ' + id(item);
    if (click) {
      el.type = 'button';
      el.onclick = click;
    }
    if (availableArt(item.icon)) {
      const image = node('img', 'icon');
      image.onerror = () => { forgetArt(item.icon); image.remove(); };
      image.src = item.icon; image.alt = ''; image.draggable = false;
      el.append(image);
    }
    el.append(node('span', 'label', label(item)), node('b', 'amount', '×' + item.count));
    return el;
  }

  function mount(ctx) {
    const { root, state } = ctx;
    const panel = root.closest('details');
    root.classList.add('craft-center');
    root.innerHTML = `
      <p class="craft-notice" role="status"></p>
      <div class="craft-layout" hidden>
        <div class="craft-index">
          <form class="craft-search">
            <input type="search" maxlength="64" placeholder="物品名 / ID" aria-label="搜索合成目标" autocomplete="off">
            <button type="submit">搜索</button>
          </form>
          <div class="craft-pages">
            <span class="craft-results" role="status"></span>
            <button type="button" class="craft-prev" aria-label="上一页">‹</button>
            <button type="button" class="craft-next" aria-label="下一页">›</button>
          </div>
          <div class="craft-list"></div>
        </div>
        <div class="craft-detail">
          <div class="craft-head"><strong class="craft-target">合成计划</strong><span class="craft-bench"></span></div>
          <p class="craft-note">选择物品查看材料和工位。</p>
          <div class="craft-order" hidden>
            <div class="craft-controls">
              <label>合成次数 <input type="number" required min="1" max="64" value="1" inputmode="numeric"></label>
              <button type="button" class="craft-refresh">重算计划</button>
              <button type="button" class="craft-execute primary" disabled>执行合成</button>
            </div>
            <p class="craft-status" role="status"></p>
            <div class="craft-plan"></div>
          </div>
        </div>
      </div>`;
    const get = cls => root.querySelector('.craft-' + cls);
    const query = get('search').querySelector('input'), count = get('controls').querySelector('input');
    const list = get('list'), plan = get('plan'), status = get('status');
    const prev = get('prev'), next = get('next'), refresh = get('refresh'), execute = get('execute');
    let player, started, selected, ready, submitting, stamps, lastSubmitted;
    let searchId = 0, planId = 0, searchTimer, planTimer;
    const inventory = () => state.inventory.slots.slice(0, 36).map(slot => slot.stamp).join('|');
    const valid = () => count.validity.valid && Number.isInteger(count.valueAsNumber);
    const enabled = () => player && player === state.player && !state.suspended && state.inventory?.exists;
    const message = err => err.status === 401 ? '登录已过期，请重新登录。' :
      err.name === 'TimeoutError' ? '请求超时，请重试。' : err.message;

    function controls() {
      count.disabled = submitting;
      refresh.disabled = submitting || ctx.locked() || !valid();
      execute.disabled = !ready || refresh.disabled;
    }

    function showBench(bench) {
      get('bench').textContent = bench ? '工作台 · 3×3' : '随身合成 · 2×2';
    }

    function search(pages = [0], wait = 0) {
      if (!enabled()) return;
      started = true;
      clearTimeout(searchTimer);
      const ticket = ++searchId, text = query.value.trim(), offset = pages[pages.length - 1];
      prev.disabled = next.disabled = true;
      get('results').textContent = text ? '正在搜索…' : '正在加载可合成物品…';
      list.replaceChildren();
      searchTimer = setTimeout(async () => {
        try {
          if (!enabled()) return;
          const { result } = await ctx.request('actions', { type:'craft.search', query:text, offset });
          if (ticket !== searchId || !enabled()) return;
          if (!selected) showBench(result.bench);
          const items = result.items;
          get('results').textContent = items.length
            ? `${text ? '搜索结果' : '全部可合成物品'} · 第 ${pages.length} 页`
            : '未找到匹配物品。';
          prev.disabled = pages.length === 1;
          next.disabled = !result.more || !(result.nextOffset > offset);
          prev.onclick = () => search(pages.slice(0, -1));
          next.onclick = () => search([...pages, result.nextOffset]);
          for (const item of items) {
            const button = itemNode(item, 'choice', () => {
              if (submitting) return;
              list.querySelector('[aria-pressed=true]')?.setAttribute('aria-pressed', 'false');
              button.setAttribute('aria-pressed', 'true');
              if (selected?.key !== item.key) count.value = '1';
              selected = item;
              get('target').textContent = label(item);
              get('target').title = id(item);
              get('note').hidden = true; get('order').hidden = false;
              preview();
            });
            button.setAttribute('aria-pressed', String(selected?.key === item.key));
            list.append(button);
          }
          list.scrollTop = 0;
        } catch (err) {
          if (ticket === searchId && enabled()) get('results').textContent = '搜索失败：' + message(err);
        }
      }, wait);
    }

    function lookup(item) {
      query.value = item.item.slice(0, 64);
      search();
      query.focus();
    }

    // Steps are postorder. Walk backwards so a parent precedes its ingredients;
    // retain execution numbers and support several root batches in a single plan.
    function tree(steps) {
      const forest = node('div', 'tree'), parents = [forest];
      for (let i = steps.length - 1; i >= 0; i--) {
        const s = steps[i], branch = node('details', 'branch');
        const depth = Math.min(s.depth || 0, parents.length - 1);
        parents.length = depth + 1;
        parents[depth].prepend(branch);
        const children = node('div', 'children');
        parents.push(children);
        branch.open = depth === 0;
        const summary = node('summary', 'step');
        if (s.recipeClass) summary.title = s.recipeClass;
        summary.append(node('b', 'number', i + 1), document.createTextNode(title(s.output)),
          node('small', 'meta', `${s.station || (s.bench ? '工作台' : '随身')} · ${s.times} 次`));
        const inputs = node('div', s.width ? 'matrix' : 'loose');
        if (s.width) inputs.style.gridTemplateColumns = `repeat(${s.width}, minmax(0, 1fr))`;
        for (const item of s.inputs) {
          if (item) inputs.append(itemNode(item, 'ingredient', () => lookup(item)));
          else if (s.width) inputs.append(node('div', 'gap'));
        }
        branch.append(summary, inputs);
        const alts=s.inputs.filter(x=>x?.alternatives>1).map(x=>label(x)+' 可选 '+x.alternatives+' 种');
        if(alts.length)branch.append(node('small','note',[...new Set(alts)].join(' · ')));
        if(s.returns?.length)branch.append(node('p','note','每次返还 '+s.returns.map(x=>title(x)+(x.wear!=null?' · 损耗值 '+x.wear:'')).join('、')));
        branch.append(children);
      }
      return forest;
    }

    function showPlan(result, payload) {
      if (result.runs !== payload.count || !Number.isInteger(result.perRun) || result.perRun < 1 ||
          result.perRun > 64 || result.output?.count !== result.runs * result.perRun) {
        return invalidate('合成次数或产量与计划不符，请刷新页面。');
      }
      showBench(result.bench);
      const missingBench = result.needsBench && !result.bench;
      if (missingBench && !result.reason) plan.append(node('p', 'warning', '需要 3×3 工作台。'));
      if (result.missing.length) {
        const missing = node('div', 'missing', '缺料');
        for (const item of result.missing) missing.append(itemNode(item, 'ingredient', () => lookup(item)));
        plan.append(missing);
      }
      if (result.reason) plan.append(node('p', 'warning', result.reason));
      if (result.steps.length) {
        plan.append(node('p', 'legend', '格内为单次用料，按编号执行。'), tree(result.steps));
      }
      const possible = result.ready === true && !missingBench && !result.missing.length;
      const stamp = result.planStamp;
      ready = possible && typeof stamp === 'string' && stamp && stamp !== lastSubmitted
        ? { ...payload, planStamp:stamp } : null;
      status.textContent = ready ? `预计新增 ${title(result.output)} · ${result.runs} 次，每次 ×${result.perRun}`
        : possible ? '计划凭据无效，请重算计划。' : '暂不能合成';
      status.classList.toggle('craft-ok', !!ready);
    }

    function invalidate(note) {
      ++planId; clearTimeout(planTimer);
      ready = null; stamps = null;
      status.classList.remove('craft-ok');
      status.textContent = note;
      controls();
    }

    function preview(wait = 0) {
      if (!selected || !enabled() || submitting) return;
      plan.replaceChildren();
      invalidate('正在计算…');
      if (!valid()) { status.textContent = '合成次数须为 1 至 64 的整数。'; return; }
      const ticket = planId, payload = { type:'craft.plan', key:selected.key, count:count.valueAsNumber };
      planTimer = setTimeout(async () => {
        if (ticket !== planId || !enabled()) return;
        if (ctx.locked()) return invalidate('请在同步完成后重算计划。');
        stamps = inventory();
        try {
          const { result } = await ctx.request('actions', payload);
          if (ticket !== planId || !enabled()) return;
          if (stamps !== inventory()) return invalidate('背包已变化，请重算计划。');
          showPlan(result, payload);
          controls();
        } catch (err) {
          if (ticket === planId && enabled()) invalidate('计划失败：' + message(err));
        }
      }, wait);
    }

    async function submit() {
      if (!enabled() || submitting || ctx.locked() || !ready) return;
      if (stamps !== inventory() || ready.count !== count.valueAsNumber) return preview();
      const payload = { ...ready, type:'craft.execute' };
      submitting = true;
      lastSubmitted = payload.planStamp;
      invalidate('正在合成…');
      const ticket = planId;
      let revision = 0, confirmed = false;
      try {
        const result = await ctx.action(payload);
        if (ticket !== planId || !enabled()) return;
        revision = result.minRevision || 0;
        if (result.executed !== true) throw new Error('执行结果未确认');
        status.textContent = '已合成 ' + title(result.output);
        confirmed = true;
        status.classList.add('craft-ok');
        ctx.toast(status.textContent);
      } catch (err) {
        if (ticket !== planId || !enabled()) return;
        status.textContent = !err.status || err.status >= 500
          ? '合成结果未确认，请先核对背包，不要重复提交。' : '合成失败：' + message(err);
        ctx.toast(status.textContent, true);
      }

      // Keep the spent plan invalid throughout sync(), including its render() call.
      // Reconcile even an uncertain write, but never repeat it or plan from stale slots.
      plan.replaceChildren();
      let synced = false;
      try { synced = await ctx.sync(revision); }
      catch { /* Keep the execution receipt and report the failed read below. */ }
      if (ticket !== planId || !enabled()) return;
      submitting = false;
      if (!synced || ctx.locked()) {
        status.classList.remove('craft-ok');
        status.textContent += ' 背包同步失败，请刷新。';
        ctx.toast(status.textContent, true);
      } else if (confirmed) {
        preview();
        return;
      }
      controls();
    }

    function reset() {
      clearTimeout(searchTimer); ++searchId;
      player = selected = lastSubmitted = null; submitting = started = false;
      query.value = ''; count.value = '1';
      get('order').hidden = get('layout').hidden = true;
      get('note').hidden = false;
      get('target').textContent = '合成计划'; get('target').title = '';
      get('bench').textContent = get('results').textContent = get('notice').textContent = '';
      list.replaceChildren(); plan.replaceChildren();
      invalidate('');
    }

    function render() {
      if (player !== state.player || (started && !state.inventory?.exists)) {
        reset(); player = state.player;
      }
      const available = enabled();
      get('layout').hidden = !available; get('notice').hidden = !!available;
      if (!available) {
        get('notice').textContent = state.inventory ? '请先创建空白背包。' : '等待背包同步…';
        return;
      }
      if (!started && (!panel || panel.open) && !ctx.locked()) search();
      if (stamps != null && stamps !== inventory()) invalidate('背包已变化，请重算计划。');
      controls();
    }

    get('search').onsubmit = e => { e.preventDefault(); search(); };
    query.oninput = e => { if (!e.isComposing) search([0], 320); };
    query.oncompositionend = () => search([0], 320);
    count.oninput = () => preview(300);
    count.onkeydown = e => { if (e.key === 'Enter' && !e.isComposing) preview(); };
    refresh.onclick = () => preview();
    execute.onclick = submit;
    panel?.addEventListener('toggle', render);
    return { render, reset };
  }
  return { mount };
})();
