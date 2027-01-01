(function () {
  'use strict';
  // World block, display name, face texture, Block.SoundType, optional tool, inventory result.
  const resources = [
    ['log', '原木', 'log_oak', 'wood', 'axe'],
    ['gravel', '砂砾', 'gravel', 'gravel', 'shovel'],
    ['reeds', '甘蔗', 'reeds', 'grass'],
    ['sand', '沙子', 'sand', 'sand', 'shovel'],
    ['dirt', '泥土', 'dirt', 'gravel', 'shovel'],
    ['clay', '黏土', 'clay', 'gravel', 'shovel', 'minecraft:clay_ball', '黏土球'],
    ['water', '水', 'water_still', null, 'bucket', 'iguanatweakstconstruct:claybucketwater', '陶制水桶'],
    ['cobblestone', '圆石', 'cobblestone', 'stone', 'pickaxe']
  ];
  const texture = name => '/api/v1/artwork/texture?path=minecraft/textures/blocks/' + name + '.png';
  // Build original swatches and their exact alpha masks synchronously, before requesting optional skins.
  function swatch(tile) {
    const canvas = node('canvas');
    canvas.width = 16; canvas.height = tile === 'water_still' ? 512 : 16;
    const c = canvas.getContext('2d');
    const rect = (color, x, y, w, h) => { c.fillStyle = color; c.fillRect(x, y, w, h); };
    if (tile.startsWith('destroy_stage_')) {
      const n = Number(tile.slice(-1)) + 1;
      for (let arm = 0; arm < 5; arm++) for (let step = 0; step <= n; step++) {
        const angle = 1.257 * arm + (step % 3 - 1) * .15;
        rect('#1a1717', 8 + Math.round(Math.cos(angle) * step), 8 + Math.round(Math.sin(angle) * step), 1, 1);
      }
    } else if (tile === 'reeds') {
      for (const x of [2, 7, 12]) {
        const top = x === 7 ? 0 : 3;
        rect('#6c9e38', x, top, 3, 16 - top);
        rect('#bddd5f', x + 1, top, 1, 16 - top);
        for (let y = top + 2; y < 16; y += 5) rect('#416c27', x - 1, y, 4, 1);
      }
    } else if (tile === 'water_still') {
      rect('#287eae', 0, 0, 16, 512);
      for (let i = 0; i < 32; i++) for (let j = 0; j < 4; j++)
        rect(j % 2 ? '#66cdd9' : '#3e99cc', (j * 7 + (i >> 1)) % 16, i * 16 + 2 + 4 * j, 5, 1);
    } else {
      const base = {log_oak:'#ac7540',log_birch:'#e4d9c4',gravel:'#958b86',sand:'#e2bc75',
        dirt:'#916043',clay:'#94a4b6',cobblestone:'#646d70',stone:'#748089'};
      rect(base[tile], 0, 0, 16, 16);
      for (let i = 0; i < 24; i++) {
        const x = (7 * i + 3) % 16, y = (11 * i + (i >> 1)) % 16;
        const w = tile === 'sand' ? 1 : tile === 'log_oak' ? 2 : 3;
        const h = tile === 'log_oak' ? 6 : tile === 'gravel' ? 2 : 1;
        rect(i % 2 ? '#fff3' : tile === 'log_birch' ? '#51463b' : '#0003', x, y, w, h);
      }
      if (tile === 'cobblestone') for (let y = 0; y < 16; y += 5) {
        rect('#adb8b8', 0, y, 16, 1); rect('#adb8b8', (y * 2) % 13, y, 1, 5);
      }
    }
    return {src:canvas.toDataURL(), pixels:c.getImageData(0, 0, 16, 16).data};
  }

  function skin(tile, show) {
    show(swatch(tile));
    const candidate = node('img');
    candidate.onload = () => {
      if (candidate.naturalWidth !== 16 || candidate.naturalHeight !== (tile === 'water_still' ? 512 : 16)) return;
      const canvas = node('canvas');
      canvas.width = canvas.height = 16;
      const c = canvas.getContext('2d');
      c.drawImage(candidate, 0, 0);
      const pixels = c.getImageData(0, 0, 16, 16).data;
      if (pixels.some((a, i) => i % 4 === 3 && a)) show({src:candidate.src, pixels});
    };
    candidate.src = texture(tile);
  }
  function node(tag, className = '', text = '') {
    const el = document.createElement(tag);
    el.className = className;
    el.textContent = text;
    return el;
  }

  // Decode only original samples. Resume synchronously in a trusted input gesture.
  let audio;
  const samples = new Map();
  function unlock() {
    try {
      audio ||= new window.AudioContext();
      if (audio.state !== 'running') audio.resume().catch(() => {});
    } catch (_) { /* silent if Web Audio is unavailable */ }
  }
  function sound(material, broken, valid) {
    if (!audio || (!material && !broken)) return;
    const path = material ? (broken ? 'dig/' : 'step/') + material + (1 + Math.floor(Math.random() * 4))
      : 'liquid/splash';
    if (!samples.has(path)) {
      samples.set(path, fetch('/api/v1/artwork/sound?path=' + path + '.ogg').then(r => {
        if (!r.ok) throw new Error('Missing sound');
        return r.arrayBuffer();
      }).then(bytes => audio.decodeAudioData(bytes)));
    }
    samples.get(path).then(buffer => {
      if (!valid()) return;
      const source = audio.createBufferSource(), volume = audio.createGain();
      source.buffer = buffer;
      source.playbackRate.value = broken ? 0.8 : 0.5;
      volume.gain.value = broken ? 1 : 0.25;
      source.connect(volume).connect(audio.destination);
      source.start();
    }).catch(() => { /* No substitutes for missing or unsupported Ogg. */ });
  }

  function fragments(target, broken, point) {
    if (!target.face.animate || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    const size = target.face.clientWidth;
    for (let i = 0; i < (broken ? 24 : 2); i++) {
      const p = node('i', 'mining-chip');
      const x = (broken || !point ? Math.random() : point.x) * size;
      const y = (broken || !point ? Math.random() : point.y) * size;
      const dx = (Math.random() - 0.5) * (broken ? 95 : 40);
      const dy = 8 + Math.random() * 20;
      p.style.backgroundImage = 'url("' + target.image.src + '")';
      p.style.backgroundPosition = Math.floor(Math.random() * 13) * -2 + 'px ' + Math.floor(Math.random() * 13) * -2 + 'px';
      p.style.left = x + 'px';
      p.style.top = y + 'px';
      target.face.append(p);
      const animation = p.animate(Array.from({length: 9}, (_, n) => {
        const t = n / 8;
        return {transform: `translate(${dx * t}px,${(dy + 48) * t * t - dy * 2 * t}px)`, opacity: Math.min(1, (1 - t) * 3)};
      }), {duration: 300 + Math.random() * 200});
      animation.onfinish = () => p.remove();
    }
  }

  function mount(ctx) {
    const { root, state } = ctx;
    const grid = node('div', 'mining-grid');
    const status = node('div', 'mining-status');
    status.setAttribute('role', 'status');
    const bar = node('div', 'mine-bar'), browser = node('div', 'mine-row');
    const explore = node('button', 'mine-new', '探索 48×48');
    const history = node('select'), more = node('button', '', '更早'), reload = node('button', '', '刷新');
    const remove = node('button', 'mine-remove', '移除');
    history.setAttribute('aria-label', '已探索区域');
    browser.append(history, more, reload, remove);
    const info = node('div', 'mine-info'), zone = node('div', 'mine-zone');
    const faces = node('div', 'mine-row');
    const down = node('button'), along = node('button'), revisit = node('select');
    const ores = new Map();
    revisit.setAttribute('aria-label','回访已露面');
    faces.append(down, along);
    const wood = node('select');
    wood.setAttribute('aria-label', '原木种类');
    const woodNames = ['橡木','云杉','白桦','丛林木','金合欢','深色橡木'];
    const heading = node('div', 'mine-row');
    heading.append(explore, info);
    bar.append(heading, browser);
    root.replaceChildren(bar, status, zone, grid);
    let region = null, latest = null, before = null, pending = false, epoch = 0, loaded = false;
    let mode = 'down', level = 0;
    const limited = key => ['log','clay','reeds','dig'].includes(key);
    const option = (text, value) => Object.assign(node('option','',text), {value:String(value)});

    function chooseMode(next) {
      if (active || pending) return;
      mode = next;
      render();
    }
    down.onclick = () => chooseMode('down');
    along.onclick = () => chooseMode('along');
    revisit.onchange = () => { level = Number(revisit.value); chooseMode('along'); };
    wood.onchange = () => render();

    function showRegion(data, fresh = false) {
      region = data;
      if (fresh) {
        mode = 'down';
        level = 0;
        for (const t of ores.values()) t.card.remove();
        ores.clear();
      }
      // Preserve the held DOM node, pointer capture and each ore's tool choice across heartbeats.
      // The server omits exhausted faces. Leave them disabled until the next region read.
      for (const t of ores.values()) t.left = 0;
      for (const ore of data?.outcrops || []) {
        if (!ore.key.startsWith('out:') || !(ore.count > 0)) continue;
        let target = ores.get(ore.key);
        if (!target) {
          target = makeTarget(['dig',ore.label,'stone','stone','pickaxe'], ore.key);
          ores.set(ore.key, target);
          grid.insertBefore(target.card, targets[0].card);
        }
        target.left = ore.count;
      }
      const woods = Object.keys(data?.surface || {}).filter(k => k.startsWith('log:')).map(k => +k.slice(4));
      const selected = !fresh && woods.includes(+wood.value) ? +wood.value : woods.find(i => data.surface['log:' + i]);
      wood.replaceChildren(...woods.map(i => option(woodNames[i] + ' ×' + data.surface['log:' + i], i)));
      wood.hidden = !woods.length;
      wood.value = String(selected ?? woods[0] ?? '');
      const layers = Object.keys(data?.along || {}).map(Number).sort((a,b) => b-a);
      if (mode !== 'along' || !layers.includes(level)) level = layers[0] || 0;
      const rows = Array.from({length:data?.depth || 0}, (_, index) => {
        const i = data.depth - index, through = data.path?.[i-1];
        const title = '第 ' + i + ' 层' + (through ? ' · 孔内 ' + through : '');
        const row = option(title + ' · ' + (data.along[i] ? '沿层 ' + data.along[i] : '已结束'), i);
        row.disabled = !data.along[i];
        return row;
      });
      if (!layers.length) rows.unshift(option('查看已挖路径', 0));
      revisit.hidden = !data?.depth;
      revisit.replaceChildren(...rows);
      revisit.value = String(level);
      if (mode === 'along' && !level) mode = 'down';
    }

    // All list/read/mutation responses belong to one signed-in panel lifetime.
    async function browse(kind, number) {
      if (pending || active || ctx.locked()) return;
      const ticket = ++epoch;
      const valid = () => ticket === epoch && player === state.player;
      pending = true;
      loaded = true;
      render();
      try {
        if (pendingStop) await pendingStop;
        if (!valid()) return;
        let data;
        if (kind === 'read') data = await ctx.action({type:'mine.read',region:number});
        else {
          if (kind === 'explore') data = await ctx.action({type:'mine.explore',latest});
          if (kind === 'remove') await ctx.action({type:'mine.remove',region:region.number,revision:region.revision});
          if (!valid()) return;
          const page = await ctx.action({type:'mine.list', ...(kind === 'more' ? {before} : {})});
          if (!valid()) return;
          latest = page.latest;
          before = page.before;
          if (kind !== 'more') history.replaceChildren();
          for (const row of page.records) {
            const opt = option('#' + row.number + ' · ' + (row.locked ? '待核对' : row.biome + (row.exhausted ? ' · 已采尽' : '')),row.number);
            opt.disabled = !!row.locked;
            history.append(opt);
          }
          if (kind === 'more') return;
          const id = page.records.find(r => !r.locked && r.number === number)?.number ?? page.records.find(r => !r.locked)?.number;
          if (!data && id) data = await ctx.action({type:'mine.read',region:id});
        }
        if (!valid()) return;
        showRegion(data || null, true);
        history.value = data ? String(data.number) : '';
        status.textContent = kind === 'remove' ? '记录已移除，背包不变' : '';
      } catch (error) {
        if (valid()) {
          latest = null;
          showRegion(null, true);
          status.textContent = error.message + ' · 请刷新核对';
        }
      } finally {
        if (valid()) { pending = false; render(); }
      }
    }
    history.onchange = () => browse('read', Number(history.value));
    explore.onclick = () => browse('explore');
    more.onclick = () => browse('more');
    reload.onclick = () => browse('reload', region?.number);
    remove.onclick = () => {
      if (region && !active && window.confirm('永久移除 #' + region.number + ' 的探索记录和未采材料？已入包物品不变。'))
        browse('remove');
    };

    let active = null, pendingStop = null, player = state.player, wasLocked = false;
    const inCombat = () => !!state.inventory?.hunt?.miningLocked;
    const stages = Array.from({length: 10}, (_, i) => {
      const stage = {};
      skin('destroy_stage_' + i, art => { stage.src = art.src; });
      return stage;
    });

    function makeTarget([key, title, tile, material, kind, item = 'minecraft:' + key, drop = title], oreKey) {
      const card = node('div', 'mining-card');
      card.dataset.resource = key;
      const face = node('button', 'mining-target');
      face.type = 'button';
      face.setAttribute('aria-label', '按住采集' + title + (drop === title ? '' : '，获得' + drop));
      face.setAttribute('aria-keyshortcuts', 'Space Enter');
      const surface = node('span', 'mining-surface'), image = node('img'), cracks = node('img', 'mining-cracks');
      image.alt = cracks.alt = '';
      image.draggable = cracks.draggable = false;
      cracks.hidden = true;
      surface.append(image, cracks);
      face.append(surface);
      const count = node('small'), tools = node('select', 'mining-tool');
      tools.setAttribute('aria-label', title + '的背包工具');
      const caption = node('strong','',title), stock = node('small','mine-stock');
      card.append(face, caption, count);
      if (key === 'log') card.append(wood);
      if (limited(key) && key !== 'dig') card.append(stock);
      card.append(tools);
      if (oreKey) {
        card.dataset.face = oreKey;
        face.dataset.ore = title.startsWith('贫瘠') ? 'small' : 'ore';
        surface.style.color = {Coal:'#272327',Lignite:'#603926',Tin:'#d6edef',Copper:'#ed955b',
          Nickel:'#dbd59e',Iron:'#d8a088'}[oreKey.replace(/^out:~?/,'')] || '#e8b970';
        count.className = 'mine-stock';
        tools.onchange = render;
      } else if (key === 'dig') zone.append(faces, revisit, card);
      else grid.append(card);
      const target = {card, oreKey, caption, stock, face, image, cracks, count, tools, key, title, material, kind, item, drop};
      target.paint = name => {
        if (target.tile === name) return;
        target.tile = name;
        skin(name, art => {
          if (target.tile !== name) return;
          image.src = art.src;
          target.pixels = art.pixels;
          if (key === 'reeds') surface.style.maskImage = `url("${art.src}")`;
        });
      };
      target.paint(tile);
      face.oncontextmenu = event => event.preventDefault();
      face.onpointermove = event => {
        face.dataset.aim = String(!!hit(target, event));
      };
      face.onpointerleave = () => { face.dataset.aim = 'false'; };
      face.onpointerdown = event => {
        if (event.button !== 0 || event.isPrimary === false || !hit(target, event)) return;
        begin(target, event);
      };
      face.onkeydown = event => {
        if (![' ', 'Enter'].includes(event.key)) return;
        event.preventDefault();
        if (!event.repeat) begin(target, event);
      };
      return target;
    }
    const targets = resources.map(row => makeTarget(row));
    targets.push(makeTarget(['dig','中央孔','stone','stone','pickaxe','', '物品']));

    function hit(target, event) {
      const {clientX, clientY} = event;
      const box = target.face.getBoundingClientRect();
      const x = (clientX - box.left) / box.width, y = (clientY - box.top) / box.height;
      if (!(x >= 0 && x < 1 && y >= 0 && y < 1)) return null;
      // Pointer capture retargets events even over another block or a covering dialog.
      if (document.elementFromPoint(clientX, clientY) !== target.face) return null;
      return target.pixels?.[4 * (Math.floor(y * 16) * 16 + Math.floor(x * 16)) + 3] ? {x, y} : null;
    }

    function matchingSlots(kind) {
      if (!kind) return [];
      return (state.inventory?.slots || []).filter(s => {
        if (s.index < 0 || s.index >= 36) return false;
        const id = s.item?.toLowerCase() || '';
        if (kind === 'bucket') return s.count > 0 && !s.meta && id === 'iguanatweakstconstruct:claybucketfired';
        if (s.count !== 1 || s.durability?.remaining <= 0) return false;
        return id === 'tconstruct:' + (kind === 'axe' ? 'hatchet' : kind)
          || (id.startsWith('minecraft:') && id.endsWith('_' + kind));
      });
    }

    function render() {
      if (player !== state.player) return reset();
      if (active && blocked()) return stop();
      if (inCombat()) status.textContent = state.inventory.hunt.state === 'defeat'
        ? '战败后请到「冒险」撤离，再重新按住采集。'
        : '冒险战斗中，手动采集已暂停。请到「冒险」逃跑或击败敌人。';
      else if (wasLocked) status.textContent = '遭遇已结束，请重新按住方块采集。';
      wasLocked = inCombat();
      const frozen = !!active || pending || inCombat() || ctx.locked();
      for (const el of [explore,history,more,reload,remove,down,along,revisit,wood]) el.disabled = frozen;
      explore.disabled ||= latest == null;
      more.hidden = !before;
      remove.disabled ||= !region;
      history.hidden = !history.children.length;
      zone.hidden = !region;
      info.textContent = pending ? '核对中…' : !region ? '请先探索' : region.exhausted ? '矿脉已采尽' : '';
      const side = region?.along[level];
      down.textContent = region?.down ? '中央孔 ↓ ' + region.down : '孔底到头';
      along.textContent = side ? '沿层 → ' + side : '暂无侧面';
      down.disabled ||= !region?.down;
      along.disabled ||= !side;
      revisit.disabled ||= !region?.depth;
      down.setAttribute('aria-pressed', String(mode === 'down'));
      along.setAttribute('aria-pressed', String(mode === 'along'));
      const material = mode === 'down' ? region?.down : side;
      for (const t of [...targets, ...ores.values()]) {
        const {face, count, tools, kind} = t;
        const slots = matchingSlots(kind);
        const signature = JSON.stringify(slots.map(s => [s.index, s.stamp, s.label, s.durability]));
        if (signature !== t.signature) {
          t.signature = signature;
          const previous = tools.value;
          const empty = node('option', '', kind === 'bucket' ? '需烧制空陶桶' : kind === 'pickaxe' ? '需选择镐' : '徒手');
          empty.value = '';
          tools.replaceChildren(empty);
          for (const s of slots) {
            const d = s.durability;
            const wear = d ? ` · ${d.remaining}/${d.max}` : '';
            const option = node('option', '', `${s.index + 1} · ${s.label || s.item}${wear}`);
            option.value = String(s.index);
            tools.append(option);
          }
          tools.value = slots.some(s => String(s.index) === previous) ? previous : '';
        }
        tools.hidden = !slots.length && !['bucket','pickaxe'].includes(kind);
        tools.disabled = !!active || !slots.length || ctx.locked() || inCombat();
        face.disabled = inCombat() || ctx.locked() || (!!active && active.target !== t);
        if (limited(t.key)) face.disabled ||= !region || pending;
        face.setAttribute('aria-pressed', String(active?.target === t));
        if (t.oreKey) {
          count.textContent = t.left ? '可采 ' + t.left : '已采完';
          tools.disabled ||= !t.left || pending;
          if (active?.target !== t) face.disabled ||= !t.left || !tools.value;
          face.setAttribute('aria-label', '按住采集' + t.title + '，' + count.textContent);
          continue;
        }
        if (t.key === 'dig') {
          face.disabled ||= !material;
          t.caption.textContent = material || '此面已结束';
          t.count.textContent = mode === 'along' ? '第 ' + level + ' 层' : '已下挖 ' + (region?.depth || 0) + ' 格';
          face.dataset.ore = !material || material === '石头' ? '' : material.startsWith('贫瘠') ? 'small' : 'ore';
          face.setAttribute('aria-label', '按住挖掘 ' + t.caption.textContent);
          continue;
        }
        if (limited(t.key)) {
          const amount = region?.surface[t.key === 'log' ? 'log:' + wood.value : t.key];
          const label = t.key === 'log' && wood.value ? woodNames[+wood.value] : t.title;
          t.stock.textContent = !region ? '请先探索' : amount == null ? '本区未见' : amount ? '可采 ' + amount : '已采完';
          face.disabled ||= !amount;
          face.setAttribute('aria-label','按住采集' + label + '，' + t.stock.textContent);
          if (t.key === 'log' && t.tileWood !== wood.value) {
            t.tileWood = wood.value;
            t.paint(+wood.value === 2 ? 'log_birch' : 'log_oak');
          }
        }
        const total = (state.inventory?.slots || []).reduce((n, s) =>
          n + (s.index >= 0 && s.index < 36 && (s.meta || 0) === (t.key === 'log' ? Number(wood.value) : 0) && s.item?.toLowerCase() === t.item ? s.count : 0), 0);
        count.textContent = total ? (t.drop === t.title ? '背包' : t.drop) + ' × ' + total
          : t.drop === t.title ? '' : t.drop;
        count.hidden = !count.textContent;
      }
    }

    function blocked() {
      return player !== state.player || inCombat() || ctx.locked() || !state.inventory?.exists || document.hidden
        || root.isConnected === false || root.closest('[hidden]') || !document.hasFocus();
    }

    async function cancel(id) {
      try { await ctx.action({type: 'mine.stop', id}); }
      catch (_) { /* Server lease expires; never retry a heartbeat. */ }
    }

    function stop(reason = '已停止') {
      const run = active;
      if (!run) return;
      active = null;
      clearTimeout(run.timer);
      clearInterval(run.frames);
      run.events.abort();
      const {face, cracks, drop} = run.target;
      cracks.hidden = true;
      face.dataset.aim = 'false';
      if (run.pointer != null && face.hasPointerCapture(run.pointer)) face.releasePointerCapture(run.pointer);
      pendingStop = state.suspended ? null : run.id ? cancel(run.id) : run.start;
      status.textContent = reason + (run.last ? " · " + run.last : " · " + drop + "入包 " + run.collected + " 件");
      render();
    }

    function feedback(run, result) {
      const t = run.target;
      const broken = result.completed > run.completed;
      run.completed = result.completed;
      run.collected = result.collected;
      if (result.last) run.last = '刚入包 ' + result.last;
      // Smooth only the texture frames. The last frame never pays out or breaks locally.
      const tick = result.progress, max = result.progressMax;
      clearInterval(run.frames);
      let offset = 0;
      const frame = () => {
        if (active !== run) return;
        if (blocked() || (run.pointer != null && !(run.point = hit(t, run)))) return stop();
        if (t.material) {
          const stage = Math.min(9, Math.floor((tick + Math.min(offset, 4)) * 10 / max));
          if (t.cracks.src !== stages[stage].src) t.cracks.src = stages[stage].src;
          t.cracks.hidden = false;
        }
        offset++;
      };
      run.frames = setInterval(frame, 50);
      frame();
      if (active !== run) return;
      if (broken || run.lastSound < 0 || tick - run.lastSound >= 4) {
        run.lastSound = tick;
        fragments(t, broken, run.point);
        sound(t.material, broken, () => active === run || (broken && run.player === state.player && !document.hidden));
      }
      status.textContent = run.last || `${t.title} · ${t.drop}入包 ${run.collected} 件`;
    }

    async function send(run, body) {
      try {
        if (pendingStop) await pendingStop;
        if (active !== run) return;
        if (blocked()) return stop();
        const result = await ctx.action(body);
        if (result?.region && run.epoch === epoch && run.player === state.player &&
            result.region.number === region?.number && result.region.revision >= region.revision) {
          showRegion(result.region);
          if (region.exhausted && history.selectedOptions?.length) {
            history.selectedOptions[0].textContent = '#' + region.number + ' · ' + region.biome + ' · 已采尽';
          }
          render();
        }
        if (active !== run) {
          if (state.suspended) return;
          if (!run.id && result?.id) await cancel(result.id);
          else if (result?.completed > run.completed && run.player === state.player) await ctx.sync();
          return;
        }
        if (!result?.id || (run.id && run.id !== result.id) || result.resource !== run.target.key)
          throw new Error('采集任务无效');
        run.id = result.id;
        const changed = result.completed > run.completed;
        feedback(run, result);
        if (result.done || !result.active) stop(result.reason || '已停止');
        if (changed) await ctx.sync();
        if (active !== run) return;
        if (blocked()) return stop();
        run.timer = setTimeout(() => send(run, {type: 'mine.heartbeat', id: run.id, seq: ++run.seq}), 180);
      } catch (e) {
        if (active !== run) return;
        stop(e.message || '采集连接中断');
        try { await ctx.sync(); } catch (_) { /* Remain stopped. */ }
      }
    }

    function begin(target, event) {
      if (active || pending || target.face.disabled || blocked() || !target.pixels) return;
      event.preventDefault();
      unlock();
      const {face, tools, kind, key} = target;
      const slot = matchingSlots(kind).find(s => String(s.index) === tools.value);
      if (!slot && (kind === 'bucket' || kind === 'pickaxe')) {
        status.textContent = kind === 'bucket' ? '请选择烧制过的空陶桶' : '请选择一把未损坏的镐';
        if (!tools.disabled) tools.focus();
        return;
      }
      const pointer = event.pointerId;
      if (pointer != null) {
        try { face.setPointerCapture(pointer); } catch (_) { return; }
      }
      const run = active = {target, pointer, player, epoch, seq: 0, completed: 0, collected: 0, lastSound: -1,
        clientX: event.clientX, clientY: event.clientY, events: new AbortController()};
      const options = {signal: run.events.signal, capture: true};
      if (pointer != null) {
        const release = e => { if (pointer === e.pointerId) stop(); };
        window.addEventListener('pointerup', release, options);
        window.addEventListener('pointercancel', release, options);
        face.addEventListener('lostpointercapture', release, options);
        window.addEventListener('pointermove', e => {
          if (pointer !== e.pointerId) return;
          run.clientX = e.clientX; run.clientY = e.clientY;
          if (!(e.buttons & 1) || !hit(target, e)) stop();
        }, options);
        window.addEventListener('scroll', () => { if (!hit(target, run)) stop(); }, options);
      } else {
        window.addEventListener('keyup', e => { if (e.key === event.key) stop(); }, options);
        face.addEventListener('blur', () => stop(), options);
      }
      window.addEventListener('blur', () => stop(), {signal: run.events.signal});
      window.addEventListener('pagehide', () => stop(), options);
      document.addEventListener('visibilitychange', () => { if (document.hidden) stop(); }, options);
      const body = {type: 'mine.start', resource: key, seq:0};
      if (limited(key)) Object.assign(body, {region:region.number,revision:region.revision});
      if (key === 'log') body.wood = Number(wood.value);
      if (key === 'dig') Object.assign(body, {face:target.oreKey || mode, level:target.oreKey ? 0 : level});
      if (slot) Object.assign(body, {toolSlot:slot.index, toolStamp:slot.stamp});
      status.textContent = '正在开始…';
      render();
      run.start = send(run, body);
    }

    function reset() {
      epoch++;
      loaded = pending = false;
      latest = before = null;
      history.replaceChildren();
      showRegion(null, true);
      player = state.player;
      stop();
      for (const t of targets) t.tools.value = '';
      status.textContent = '';
      render();
    }
    render();
    return { render() {
      render();
      if (!loaded && !active && state.player && !blocked()) browse('reload');
    }, reset };
  }
  window.Mining = { mount };
})();
