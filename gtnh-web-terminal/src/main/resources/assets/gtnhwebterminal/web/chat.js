'use strict';
window.TerminalChat = (() => {
  const byId = id => document.getElementById('chat' + id);
  const toggle = byId('Toggle'), panel = byId('Panel'), log = byId('Log'), unread = byId('Unread');
  const input = byId('Input'), list = byId('Options'), send = byId('Send'), hint = byId('Hint');
  let current, timer, debounce, version = 0, composing = false, options = [], active = -1, prefix, suffix;
  let waiting = false, pendingTab = 0;
  const alive = s => s && s === current && s.state.player === s.player && !s.state.suspended;
  function notice(text = '', error = false) {
    hint.textContent = text || 'Enter 发送 · 输入 / 查看命令';
    hint.classList.toggle('bad', error);
  }
  function mark(n) {
    unread.hidden = !n;
    unread.textContent = n > 99 ? '99+' : String(n);
  }
  function dismiss() {
    clearTimeout(debounce);
    version++;
    waiting = false;
    pendingTab = 0;
    options = [];
    active = -1;
    list.hidden = true;
    list.replaceChildren();
    input.setAttribute('aria-expanded','false');
    input.removeAttribute('aria-activedescendant');
  }
  function open(visible) {
    panel.hidden = !visible;
    toggle.setAttribute('aria-expanded',String(visible));
    if (visible) {
      log.scrollTop = log.scrollHeight;
      mark(0);
      input.focus();
    } else dismiss();
  }
  toggle.onclick = () => open(panel.hidden);
  function command() {
    if (!alive(current) || composing || document.activeElement === input) return false;
    open(true);
    input.value = '/';
    input.setSelectionRange(1, 1);
    edit();
    return true;
  }
  byId('Close').onclick = () => { open(false); toggle.focus(); };

  function stop() {
    current = null;
    clearTimeout(timer);
    open(false);
    composing = false;
    send.disabled = false;
    input.value = '';
    log.replaceChildren();
    mark(0);
    byId('Latest').textContent = byId('Link').textContent = byId('Mode').textContent = '';
    byId('Count').textContent = '0 / 100';
    notice();
  }

  function start({state, request, showGate}) {
    stop();
    current = {state, player:state.player, request, showGate, seq:0, reading:false, first:true};
    poll(current);
  }

  async function call(s, body) {
    try {
      const data = await s.request('chat', body);
      if (data.actor?.uuid !== s.player.uuid) throw Object.assign(new Error('玩家身份已变化'), {status:401});
      return data.result;
    } catch (e) {
      if (alive(s) && (e.status === 401 || (e.status === 409 && /Player changed|请求身份已变化|记录已重置/.test(e.message))))
        s.showGate('聊天会话已变化，请重新登录。');
      throw e;
    }
  }

  function append(result, s) {
    const follow = panel.hidden || log.scrollHeight - log.clientHeight - log.scrollTop < 24;
    let added = 0;
    if (result.gap) {
      const warning = document.createElement('div');
      warning.textContent = '部分旧消息已超出服务器记录上限';
      log.append(warning);
    }
    for (const m of result.messages) {
      if (m.seq <= s.seq) continue;
      s.seq = m.seq;
      const row = document.createElement('div'), time = document.createElement('time');
      time.textContent = new Date(m.time).toLocaleTimeString([], {hour:'2-digit', minute:'2-digit'});
      row.dataset.type = m.type;
      const label = {command:'命令 · ',error:'错误 · ',system:'系统 · '}[m.type] || '';
      row.append(time, label + m.text);
      log.append(row);
      byId('Latest').textContent = label + m.text;
      added++;
    }
    s.seq = Math.max(s.seq, result.seq);
    while (log.childElementCount > 256 + (result.gap ? 1 : 0)) log.firstChild.remove();
    if (follow) log.scrollTop = log.scrollHeight;
    if (!s.first && panel.hidden && added) mark(parseInt(unread.textContent,10) + added);
    s.first = false;
  }

  async function poll(s) {
    if (!alive(s) || s.reading || document.hidden) return;
    s.reading = true;
    clearTimeout(timer);
    let wait = 1100;
    try {
      const result = await call(s, {type:'poll', after:s.seq});
      if (!alive(s)) return;
      append(result, s);
      byId('Link').textContent = '';
    } catch (e) {
      if (!alive(s)) return;
      byId('Link').textContent = e.status === 403 ? e.message : '正在重连…';
      wait = 3500;
    } finally {
      s.reading = false;
      if (alive(s)) timer = setTimeout(() => poll(s), wait);
    }
  }
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) poll(current);
  });

  function select(index) {
    active = (index + options.length) % options.length;
    Array.from(list.children).forEach((el,i) => el.setAttribute('aria-selected',String(i === active)));
    const item = list.children[active];
    input.setAttribute('aria-activedescendant',item.id);
    item.scrollIntoView({block:'nearest'});
  }
  function apply(index) {
    const word = options[index];
    if (!word || !alive(current)) return;
    const next = prefix + word + suffix;
    if (next.length > 100) return notice('补全后超过 100 字符', true);
    input.value = next;
    input.focus();
    const end = prefix.length + word.length;
    input.setSelectionRange(end, end);
    byId('Count').textContent = next.length + ' / 100';
    dismiss();
    notice('继续输入参数或按 Enter 发送');
  }

  async function complete(s, stamp, value, caret) {
    const fresh = () => alive(s) && stamp === version && input.value === value && input.selectionStart === caret;
    if (!fresh()) return;
    const text = value.slice(0, caret);
    try {
      const result = await call(s, {type:'complete', text});
      if (!fresh()) return;
      waiting = false;
      byId('Mode').textContent = result.online ? '按游戏内权限执行' : '未进游戏 · 部分命令不可用';
      if (!result.options.length) return notice('暂无候选，可继续输入');
      prefix = text.slice(0, text.lastIndexOf(' ') + 1);
      suffix = value.slice(caret).replace(/^[^ ]*/, '');
      options = result.options;
      if (pendingTab) return apply(pendingTab > 0 ? 0 : options.length - 1);
      for (const [index, word] of options.entries()) {
        const el = document.createElement('button');
        el.id = 'chatChoice' + index;
        el.type = 'button';
        el.tabIndex = -1;
        el.setAttribute('role','option');
        el.setAttribute('aria-selected','false');
        const token = document.createElement('span');
        token.textContent = word;
        el.append(token);
        const description = result.descriptions?.[index];
        if (description) {
          const note = document.createElement('small');
          note.textContent = description;
          el.append(note);
        }
        el.onmousedown = e => e.preventDefault();
        el.onclick = () => apply(index);
        list.append(el);
      }
      list.hidden = false;
      list.scrollTop = 0;
      input.setAttribute('aria-expanded','true');
      notice('↑↓ 选择 · Tab 补全 · Esc 关闭');
    } catch {
      if (fresh()) notice('补全暂不可用，可手动输入');
    } finally {
      if (stamp === version) waiting = false;
    }
  }

  function edit() {
    dismiss();
    const value = input.value, caret = input.selectionStart, stamp = version, s = current;
    byId('Count').textContent = value.length + ' / 100';
    if (value.length > 100) return notice('消息超过 100 字符', true);
    notice();
    if (!composing && alive(s) && value.startsWith('/') && caret > 0 && caret === input.selectionEnd) {
      waiting = true;
      debounce = setTimeout(() => complete(s, stamp, value, caret), 180);
    }
  }
  input.oninput = edit;
  input.oncompositionstart = () => { composing = true; dismiss(); };
  input.oncompositionend = () => { composing = false; edit(); };
  input.onclick = edit;
  input.onkeyup = e => {
    if (['ArrowLeft','ArrowRight','Home','End'].includes(e.key) && !e.isComposing) edit();
  };
  input.onkeydown = e => {
    if (composing || e.isComposing || e.keyCode === 229) return;
    if (e.ctrlKey || e.metaKey || e.altKey) {
      if (e.key === 'Enter') e.preventDefault();
      return;
    }
    if (e.key === 'Enter') {
      e.preventDefault();
      if (!e.repeat) submit();
    } else if (e.key === 'Escape') {
      e.preventDefault();
      dismiss();
      notice();
    } else if (e.key === 'Tab' && waiting) {
      // A fast Tab may arrive during the debounce or before the server replies.
      pendingTab = e.shiftKey ? -1 : 1;
      e.preventDefault();
    } else if (options.length && ['ArrowDown','ArrowUp','Tab'].includes(e.key)) {
      e.preventDefault();
      if (e.key === 'Tab') apply(active < 0 ? (e.shiftKey ? options.length - 1 : 0) : active);
      else select(active < 0 ? (e.key === 'ArrowDown' ? 0 : options.length - 1)
        : active + (e.key === 'ArrowDown' ? 1 : -1));
    }
  };
  byId('Form').onsubmit = e => { e.preventDefault(); submit(); };

  async function submit() {
    const s = current, text = input.value;
    if (composing || !alive(s) || send.disabled) return;
    dismiss();
    if (!text.trim() || text.trim() === '/') return notice('请输入消息或命令', true);
    if (text.length > 100) return notice('消息超过 100 字符', true);
    send.disabled = true;
    notice('发送中…');
    try {
      await call(s, {type:'send', text});
      if (!alive(s)) return;
      if (input.value === text) { input.value = ''; edit(); }
      poll(s);
    } catch (e) {
      if (alive(s)) notice(e.status < 500 || e.status === 503 ? e.message : '结果未确认，请先核对，勿重复发送', true);
    } finally {
      if (alive(s)) send.disabled = false;
    }
  }

  return {start, stop, command};
})();
