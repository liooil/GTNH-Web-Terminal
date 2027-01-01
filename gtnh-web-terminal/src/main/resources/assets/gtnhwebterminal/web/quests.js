'use strict';
window.QuestAtlas = (() => {
  const states = {locked:'未解锁',active:'进行中',ready:'可领取',complete:'已完成',claimed:'已领取',
    cooldown:'重复冷却',forfeited:'已放弃',error:'不可用'};
  const types = {retrieval:'物品',optional_retrieval:'可选物品',crafting:'制作',hunt:'击杀',
    fluid:'流体',checkbox:'确认',location:'到访',meeting:'会面',choice:'任选一项',item:'物品',xp:'经验',questcompletion:'联动'};
  const kind = row => row.type.split(':').pop();
  const node = (tag, text, cls) => {
    const el = document.createElement(tag);
    if (text != null) el.textContent = text;
    if (cls) el.className = cls;
    return el;
  };
  function button(label, run, title) {
    const b = node('button',label);
    b.type = 'button';
    b.onclick = run;
    if (title) b.title = title;
    return b;
  }
  function original(d) {
    const title = d.nameOriginal && d.nameOriginal !== d.name;
    const body = d.descriptionOriginal && d.descriptionOriginal !== d.description;
    if (!title && !body) return null;
    const panel = node('details',null,'qa-original');
    panel.append(node('summary','英文对照'));
    if (title) panel.append(node('strong',d.nameOriginal));
    if (body) panel.append(node('p',d.descriptionOriginal));
    return panel;
  }
  function fallback(d) {
    if (d.nameFallback || d.descriptionFallback) {
      const fields = [d.nameFallback && '标题',d.descriptionFallback && '说明'].filter(Boolean);
      return node('small',fields.join('、')+'使用英文原文','qa-fallback');
    }
  }
  let live;
  function close() { live?.close(); }
  function open({request,state,sync}) {
    close();
    const player = state.player, dlg = document.getElementById('questAtlas');
    const $ = sel => dlg.querySelector(sel);
    dlg.innerHTML = `<header><strong>任务地图</strong><select aria-label="章节"></select>
      <button data-close autofocus aria-label="关闭任务地图" title="关闭任务地图（~ 或 Esc）">关闭</button></header>
      <div class="qa-body"><section><div class="qa-tools"><input type="search" placeholder="搜索本章" aria-label="按中文或英文查找任务">
      <button data-find>定位</button><button data-minus aria-label="缩小">−</button><button data-plus aria-label="放大">+</button>
      <button data-fit>全览</button></div>
      <details class="qa-chapter" hidden></details>
      <div class="qa-map"><div class="qa-plane"></div></div>
      <footer><span>进行中</span><span>可领取</span><span>已完成</span><output></output></footer></section>
      <aside></aside></div><div role="status"></div>`;
    const select = $('select'), map = $('.qa-map'), plane = $('.qa-plane'), aside = $('aside'), msg = $('[role=status]');
    let timer, selected, version, line, last, epoch = 0, busy = false, blocked = '', controller;
    let scale = 1, dx = 0, dy = 0, nodes = new Map(), elements = new Map(), chapters = new Map();
    const session = live = {close: dispose, changed: () => schedule(80)};
    function alive() { return !state.suspended && live === session && player === state.player && dlg.open; }
    function dispose() {
      if (live !== session) return;
      live = null;
      clearTimeout(timer);
      controller?.abort();
      resize.disconnect();
      dlg.onclose = null;
      if (dlg.open) dlg.close();
      dlg.replaceChildren();
    }
    function schedule(ms = 1800) {
      clearTimeout(timer);
      if (alive()) timer = setTimeout(refresh, ms);
      else dispose();
    }
    async function call(body, signal) {
      let response;
      try { response = await request('actions',body,signal); }
      catch (e) {
        if (e.status===401 || (e.status===409 && /Player changed|身份已变化/.test(e.message))) dispose();
        throw e;
      }
      if (!alive() || response.actor?.uuid !== player.uuid) {
        dispose();
        throw new Error('任务身份已变化');
      }
      return response.result;
    }
    function paint() { plane.style.transform = 'translate('+dx+'px,'+dy+'px) scale('+scale+')'; }
    function zoom(value, x = map.clientWidth / 2, y = map.clientHeight / 2) {
      const next = Math.max(.035, Math.min(8,value));
      dx = x - (x-dx)*next/scale;
      dy = y - (y-dy)*next/scale;
      scale = next;
      paint();
    }
    function fit() {
      if (!nodes.size) return;
      const all = [...nodes.values()];
      const left = Math.min(...all.map(n=>n.x)), right = Math.max(...all.map(n=>n.x+n.w));
      const top = Math.min(...all.map(n=>n.y)), bottom = Math.max(...all.map(n=>n.y+n.h));
      scale = Math.max(.01,Math.min(2,(map.clientWidth-40)/(right-left),(map.clientHeight-40)/(bottom-top)));
      dx = (map.clientWidth-(left+right)*scale)/2;
      dy = (map.clientHeight-(top+bottom)*scale)/2;
      paint();
    }
    function focus(n) {
      scale = Math.max(1.35,scale);
      dx = map.clientWidth/2-(n.x+n.w/2)*scale;
      dy = map.clientHeight/2-(n.y+n.h/2)*scale;
      paint();
    }
    const resize = new ResizeObserver(()=> { if (alive() && nodes.size) fit(); });
    function locate() {
      const q = $('input').value.trim().toLowerCase();
      const hits = [...nodes.values()].filter(n=>n.name.toLowerCase().includes(q)
        || n.nameOriginal?.toLowerCase().includes(q));
      if (!hits.length) { msg.textContent = '本章没有匹配的任务'; return; }
      const next = hits[(hits.findIndex(n=>n.id===selected)+1)%hits.length];
      choose(next.id,true);
    }
    $('[data-find]').onclick = locate;
    $('input').onkeydown = e => { if (e.key === 'Enter' && !e.isComposing && e.keyCode !== 229) locate(); };
    $('[data-fit]').onclick = fit;
    $('[data-plus]').onclick = () => zoom(scale*1.4);
    $('[data-minus]').onclick = () => zoom(scale/1.4);
    $('[data-close]').onclick = dispose;
    dlg.onclose = () => { if (!dlg.open) dispose(); };
    select.onchange = () => switchLine(select.value);
    map.onwheel = e => {
      e.preventDefault();
      const rect = map.getBoundingClientRect();
      zoom(scale*Math.exp(-e.deltaY*.002),e.clientX-rect.left,e.clientY-rect.top);
    };
    const fingers = new Map();
    let drag = false;
    const distance = () => {
      const [a,b] = fingers.values();
      return b ? Math.hypot(a.x-b.x,a.y-b.y) : 0;
    };
    map.onpointerdown = e => {
      if (!fingers.size) drag = false;
      fingers.set(e.pointerId,{x:e.clientX,y:e.clientY});
      if (fingers.size > 1) drag = true;
    };
    map.onpointermove = e => {
      const old = fingers.get(e.pointerId);
      if (!old) return;
      const x = e.clientX, y = e.clientY, dist = distance();
      if (!drag && Math.hypot(x-old.x,y-old.y)<5) return;
      drag = true;
      map.setPointerCapture(e.pointerId);
      fingers.set(e.pointerId,{x,y});
      if (dist) {
        const [a,b] = fingers.values(), rect = map.getBoundingClientRect();
        zoom(scale*distance()/dist,(a.x+b.x)/2-rect.left,(a.y+b.y)/2-rect.top);
      } else { dx += x-old.x; dy += y-old.y; paint(); }
    };
    map.onpointerup = map.onpointercancel = map.onlostpointercapture = e => fingers.delete(e.pointerId);
    map.onpointerleave = e => { if (!map.hasPointerCapture(e.pointerId)) fingers.delete(e.pointerId); };
    function update(rows) {
      let done = 0;
      for (const row of rows) {
        const n = nodes.get(row.id), b = elements.get(row.id);
        if (!n || !b) continue;
        if (row.name !== n.name || row.nameOriginal !== n.nameOriginal) { switchLine(line,selected); return; }
        if (['claimed','complete','ready','cooldown','forfeited'].includes(row.status)) done++;
        if (b.dataset.status === row.status) continue;
        n.status = b.dataset.status = row.status;
        b.title = row.name+' · '+states[row.status];
        b.setAttribute('aria-label',b.title);
      }
      $('output').textContent = done+' / '+rows.length;
    }
    function draw(rows) {
      plane.replaceChildren();
      nodes = new Map(rows.map(n=>[n.id,n]));
      elements.clear();
      const svg = document.createElementNS('http://www.w3.org/2000/svg','svg');
      plane.append(svg);
      for (const n of rows) {
        for (const edge of n.requires) {
          const p = nodes.get(edge.id);
          if (!p) continue;
          const path = document.createElementNS(svg.namespaceURI,'path');
          const x=p.x+p.w/2, y=p.y+p.h/2, X=n.x+n.w/2, Y=n.y+n.h/2;
          path.setAttribute('d', 'M'+x+' '+y+' L'+X+' '+Y);
          path.setAttribute('class',edge.kind);
          svg.append(path);
          const arrow = document.createElementNS(svg.namespaceURI,'path');
          arrow.setAttribute('d','M-3 -3 L1 0 L-3 3');
          arrow.setAttribute('transform','translate('+(x+X)/2+' '+(y+Y)/2+') rotate('+Math.atan2(Y-y,X-x)*180/Math.PI+')');
          svg.append(arrow);
        }
        const b = button('',e=>{ if (!drag || !e.detail) choose(n.id); });
        b.className='qa-node';
        Object.assign(b.style,{left:n.x+'px',top:n.y+'px',width:n.w+'px',height:n.h+'px'});
        const fallback = () => { b.textContent = n.name === '隐藏任务' ? '?' : n.name[0]; };
        if (n.icon && availableArt(n.icon)) {
          const img = node('img');
          img.draggable=false; img.alt=''; img.onerror=()=>{ forgetArt(n.icon); fallback(); }; img.src=n.icon; b.append(img);
        } else fallback();
        plane.append(b);
        elements.set(n.id,b);
      }
      update(rows);
      fit();
    }
    function choose(id,center=false) {
      if (!nodes.has(id) || busy) return;
      elements.get(selected)?.removeAttribute('aria-current');
      selected=id; last=null; epoch++;
      elements.get(id).setAttribute('aria-current','true');
      if (center) focus(nodes.get(id));
      aside.replaceChildren(node('p','正在读取任务…'));
      aside.scrollTop=0;
      msg.textContent='';
      refresh();
    }
    async function write(detail,type,fields) {
      if (busy || blocked || !alive()) return;
      const target = selected;
      busy = true; epoch++; controller?.abort();
      aside.inert = true; select.disabled=true; msg.textContent='正在核对…';
      let receipt;
      try {
        const result = await call({type:'quest.'+type,id:target,stamp:detail.stamp,...fields});
        if (!alive()) return;
        receipt = result.questWarning || (type==='claim'?'已领取':'目标进度已更新');
        if (result.pending || result.committed===false) blocked = receipt;
        msg.textContent = receipt;
        // Discard stale submit controls even if the server could only return a receipt.
        last=null;
        aside.replaceChildren(node('p',receipt));
        if (result.status) showDetail(result);
        await sync();
      } catch (e) {
        if (alive()) msg.textContent = receipt ? receipt+' · 页面同步延迟，请勿重复提交'
          : e.message+' · 正在重新核对，请勿重复提交';
      } finally {
        busy = false; select.disabled=false; aside.inert=false;
        if (alive()) refresh();
      }
    }
    function showDetail(d) {
      const signature = JSON.stringify(d);
      if (last === signature) return;
      last=signature;
      const choices = {};
      const tag = node('span',states[d.status],'qa-tag');
      tag.dataset.status=d.status;
      const comparison = original(d), hint = fallback(d);
      if (comparison) comparison.open = !!aside.querySelector('.qa-original[open]');
      aside.replaceChildren(tag,node('h2',d.name));
      if (hint) aside.append(hint);
      if (comparison) aside.append(comparison);
      if (d.description) aside.append(node('p',d.description));
      if (blocked) aside.append(node('p',blocked));
      if (!d.tasks) return;
      if (d.timestamp>0) aside.append(node('small',(d.status==='forfeited'?'放弃记录':d.claimed?'领取记录':'完成记录')+
        ' · '+new Date(d.timestamp).toLocaleString('zh-CN')+' '));
      if (d.auto || d.repeat>=0) aside.append(node('small',(d.auto?'自动领取 ':'')+(d.repeat>=0?'重复间隔 '+d.repeat/20+' 秒':'')));
      if (d.requires.length) aside.append(node('h3','前置 · '+d.prerequisite));
      for (const p of d.requires) aside.append(button(p.name+' · '+states[p.status],()=>
        nodes.has(p.id) ? choose(p.id,true) : switchLine(p.line,p.id)));
      aside.append(node('h3','目标 · '+d.logic));
      for (const t of d.tasks) {
        const row=node('div',null,'qa-line');
        row.append(node('strong',(t.done?'✓ ':'')+types[kind(t)]+(t.any?' · 任一':'')+(t.consume?' · 消耗':'')));
        for (const value of t.values) row.append(node('div',value));
        if (!blocked && !t.done && d.status==='active') {
          if (kind(t)==='checkbox') row.append(button('确认完成',()=>write(d,'check',{index:t.index})));
          if (t.consume) row.append(button('提交物品',()=>{
            if (confirm('将从背包扣除可匹配的剩余需求，允许部分提交。\n'+t.values.join('\n'))) write(d,'submit',{index:t.index});
          }));
        }
        aside.append(row);
      }
      aside.append(node('h3',d.rewards.length?'奖励':'无奖励'));
      for (const r of d.rewards) {
        const row=node('div',null,'qa-line');
        row.append(node('strong',types[kind(r)]+(r.disabled?' · 已停用':'')));
        r.values.forEach((value,index)=>{
          if (!blocked && kind(r)==='choice' && d.status==='ready' && !r.disabled) {
            const label=node('label'),radio=node('input');
            radio.type='radio'; radio.name='choice'+r.index;
            radio.onchange=()=>{ choices[radio.name]=index; };
            label.append(radio,document.createTextNode(value)); row.append(label);
          } else row.append(node('div',value));
        });
        aside.append(row);
      }
      if (!blocked && d.status==='ready') {
        const claim=button('领取奖励',()=>write(d,'claim',choices));
        claim.className='primary'; aside.append(claim);
      }
    }
    async function refresh() {
      if (busy || !line || !alive()) return;
      const serial=++epoch;
      controller?.abort();
      controller = new AbortController();
      const signal=controller.signal;
      const controllerForRequest=controller;
      const timeout=setTimeout(()=>controllerForRequest.abort(),9000);
      try {
        const result=await call({type:'quest.state',line},signal);
        if (serial!==epoch) return;
        if (version!==result.version) { await init(); return; }
        if (msg.textContent.startsWith("连接中断")) msg.textContent="";
        update(result.nodes);
        if (serial===epoch && selected) {
          const detail=await call({type:'quest.detail',id:selected},signal);
          if (serial===epoch) showDetail(detail);
        }
      } catch(e) {
        if (alive() && serial===epoch && !msg.textContent.includes('请勿重复提交'))
          msg.textContent='连接中断，自动重试 · '+e.message;
      }
      finally { clearTimeout(timeout); if (serial===epoch) schedule(); }
    }
    async function switchLine(next,id) {
      if (busy || !alive()) return;
      clearTimeout(timer); controller?.abort();
      const serial=++epoch;
      select.value=next; selected=null; line=null; last=null;
      const chapter = chapters.get(next) || {}, info = $('.qa-chapter');
      info.open=false;
      info.replaceChildren();
      const comparison = original(chapter), hint = fallback(chapter);
      info.hidden = !chapter.description && !comparison && !hint;
      if (!info.hidden) {
        info.append(node('summary','章节说明'));
        if (hint) info.append(hint);
        if (chapter.description) info.append(node('p',chapter.description));
        if (comparison) info.append(comparison);
      }
      msg.textContent=''; aside.replaceChildren(node('p','载入章节…'));
      plane.replaceChildren(); nodes.clear(); elements.clear();
      try {
        const result=await call({type:'quest.map',line:next});
        if (!alive() || serial!==epoch) return;
        line=next; version=result.version;
        draw(result.nodes);
        const first=nodes.get(id)||result.nodes.find(n=>n.status==='ready')||result.nodes.find(n=>n.status==='active')||result.nodes[0];
        if (first) choose(first.id,!!id); else aside.textContent='本章暂无任务';
      } catch(e) {
        if (alive() && serial===epoch) {
          msg.textContent='加载失败，自动重试 · '+e.message;
          timer=setTimeout(()=>switchLine(next,id),2500);
        }
      }
    }
    async function init() {
      const serial=++epoch;
      try {
        const result=await call({type:'quest.lines'});
        if (!alive() || serial!==epoch) return;
        chapters = new Map(result.lines.map(l=>[l.id,l]));
        select.replaceChildren(...result.lines.map(l=>new Option(l.name+' · '+l.count,l.id)));
        const key=result.lines.some(l=>l.id===line)?line:select.value;
        await switchLine(key,selected);
      } catch(e) {
        if (alive() && serial===epoch) {
          msg.textContent='连接中断，自动重试 · '+e.message;
          timer=setTimeout(init,2500);
        }
      }
    }
    dlg.showModal();
    resize.observe(map);
    init();
  }
  return {open,close,changed:()=>live?.changed()};
})();
