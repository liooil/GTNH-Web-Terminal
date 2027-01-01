import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import { expect, it, vi, afterEach } from 'vitest';

const web = 'gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/';
const source = name => readFileSync(web + name + '.js','utf8');
afterEach(() => vi.useRealTimers());

function page() {
  vi.useFakeTimers();
  const elements = {}, events = {}, state = {player:{uuid:'one'}};
  function element() {
    return {
      children:[], dataset:{}, classList:{toggle(){}}, textContent:'', scrollTop:0, scrollHeight:300, clientHeight:100,
      focus(){}, scrollIntoView(){}, setAttribute(key,value){this[key]=value;}, removeAttribute(key){delete this[key];},
      setSelectionRange(start,end){this.selectionStart=start; this.selectionEnd=end;},
      replaceChildren(){this.children=[];}, append(...els){this.children.push(...els);},
      get childElementCount(){return this.children.length;},
      get firstChild(){return {remove:()=>this.children.shift()};}
    };
  }
  const document = {createElement:element,getElementById:id=>elements[id] ||= element(),
    addEventListener:(name,fn)=>events[name]=fn};
  const window = {}, showGate = vi.fn();
  runInNewContext(source('chat'), {window,document,setTimeout,clearTimeout});
  const chat = window.TerminalChat;
  const data = result => ({actor:state.player,result});
  const request = vi.fn(async (_,body) => data(body.type==='complete' ?
    {online:true,options:['Alex','Ava']} : {seq:body.after || 0,messages:[]}));
  const open = () => { chat.start({state, request, showGate}); elements.chatToggle.onclick(); };
  const input = elements.chatInput;
  const edit = (value,caret=value.length) => {
    input.value = value;
    input.setSelectionRange(caret,caret);
    input.oninput();
  };
  const key = (key,props={}) => input.onkeydown({key,preventDefault:vi.fn(),...props});
  return {chat, request, edit, key, input, open, data, elements, showGate, state, events};
}

it('pairs each root token with its own plain description and inserts only the token',async()=>{
  const p=page();
  const options=['/ae2','/trophy','/warp','/time','/list','/help','/msg','/w','/tell'];
  const descriptions=['AE2 子命令清单','已注册奖杯目录','传送点清单','查询主世界时间','查看游戏和网页在线玩家',
    '查看网页命令与用法','私聊在线玩家','私聊在线玩家','私聊在线玩家'];
  p.request.mockImplementation(async (_,body)=>p.data(body.type==='complete'
    ?{online:false,options,descriptions}:{seq:0,messages:[]}));
  p.open();
  const list=p.elements.chatOptions;
  const show=async()=>{p.edit('/');await vi.advanceTimersByTimeAsync(220);};
  await show();
  expect(list.children.map(row=>row.children.map(c=>c.textContent))).toEqual(options.map((word,i)=>[word,descriptions[i]]));
  p.key('ArrowDown');p.key('ArrowDown');
  expect(list.children[1]['aria-selected']).toBe('true');
  p.key('Tab');expect(p.input.value).toBe('/trophy');
  await show();p.key('Tab',{shiftKey:true});expect(p.input.value).toBe('/tell');
  await show();list.children[2].onclick();expect(p.input.value).toBe('/warp');
  await show();p.key('Escape');expect(list.hidden).toBe(true);
  p.edit('/ '+'x'.repeat(98),1);await vi.advanceTimersByTimeAsync(220);p.key('Tab');
  expect(p.elements.chatHint.textContent).toContain('超过 100');
  expect(p.input.value).toBe('/ '+'x'.repeat(98));
});

it('uses web-only server candidates for nested read-only commands and renders the public roster',async()=>{
  const p=page();
  const sent=[];
  p.request.mockImplementation(async (_,body)=>{
    if(body.type==='complete')return p.data({online:false,options:body.text==='/li'?['/list']:['list']});
    if(body.type==='send'){sent.push(body.text);return p.data({online:false});}
    return p.data({seq:sent.length,messages:sent.length&&!body.after?
      [{seq:1,time:1000,type:'command',text:'在线玩家 2 · Alex, Ava（仅网页）'}]:[]});
  });
  p.open();
  p.edit('/scoreboard objectives l');await vi.advanceTimersByTimeAsync(220);p.key('Tab');
  expect(p.input.value).toBe('/scoreboard objectives list');
  p.edit('/li');await vi.advanceTimersByTimeAsync(220);p.key('Tab');p.key('Enter');
  await vi.advanceTimersByTimeAsync(1500);
  expect(sent).toEqual(['/list']);
  expect(p.elements.chatLog.children).toHaveLength(1);
  expect(p.elements.chatLog.children[0].children[1]).toContain('在线玩家 2 · Alex, Ava（仅网页）');
});

it('fills just the current token with Tab, arrows or click, and isolates composition from Enter',async()=>{
  const p=page();
  p.open();
  p.edit('/msg A hello',6);
  await vi.advanceTimersByTimeAsync(200);
  expect(p.request).toHaveBeenLastCalledWith('chat',{type:'complete',text:'/msg A'});
  p.key('ArrowDown'); p.key('ArrowDown'); p.key('Tab');
  expect(p.input.value).toBe('/msg Ava hello');
  expect(p.input.selectionStart).toBe(8);
  p.edit('/msg A'); p.key('Tab'); await vi.advanceTimersByTimeAsync(200);
  expect(p.input.value).toBe('/msg Alex');
  p.edit('/msg A'); await vi.advanceTimersByTimeAsync(200);
  p.elements.chatOptions.children[0].onclick();
  expect(p.input.value).toBe('/msg Alex');
  p.edit('/msg A'); await vi.advanceTimersByTimeAsync(200);
  p.key('Escape');
  expect(p.elements.chatOptions.hidden).toBe(true);
  p.input.oncompositionstart();
  p.edit('/msg Alex 话'); p.key('Enter');
  await vi.advanceTimersByTimeAsync(200);
  p.input.oncompositionend();
  p.key('Enter',{isComposing:true}); p.key('Enter',{keyCode:229});
  const sent=()=>p.request.mock.calls.filter(([,body])=>body.type==='send');
  expect(sent()).toHaveLength(0);
  p.key('Enter'); p.key('Enter');
  await vi.advanceTimersByTimeAsync(0);
  expect(sent()).toEqual([['chat',{type:'send',text:'/msg Alex 话'}]]);
  expect(p.input.value).toBe('');
});

it('discards slow completions, handles empty and failed lists and never resends ambiguous writes',async()=>{
  const p=page();
  p.open();
  let resolve;
  p.request.mockImplementationOnce(()=>new Promise(r=>resolve=r));
  p.edit('/m');await vi.advanceTimersByTimeAsync(200);
  p.edit('/msg ');
  resolve(p.data({options:['/me']}));
  await vi.advanceTimersByTimeAsync(1);
  expect(p.elements.chatOptions.hidden).toBe(true);
  p.request.mockResolvedValueOnce(p.data({options:[]}));
  await vi.advanceTimersByTimeAsync(200);
  expect(p.elements.chatHint.textContent).toContain('暂无候选');
  p.request.mockRejectedValueOnce(new Error('oops'));
  p.edit('/msg X');await vi.advanceTimersByTimeAsync(200);
  expect(p.elements.chatHint.textContent).toContain('手动输入');
  for(const invalid of [' ','/','a'.repeat(101)]){p.edit(invalid);p.key('Enter');}
  p.request.mockRejectedValueOnce(new Error('lost'));
  p.edit('once');p.key('Enter');
  await vi.advanceTimersByTimeAsync(5000);
  expect(p.elements.chatHint.textContent).toContain('未确认');
  expect(p.request.mock.calls.filter(([,body])=>body.type==='send')).toHaveLength(1);
});

it('reconnects by cursor without duplicate rows, preserves scroll and clears session history',async()=>{
  const p=page(), log=p.elements.chatLog;
  const message = seq => ({time:1000,seq,type:'chat',text:'<script>bad()</script>'});
  p.request.mockResolvedValueOnce(p.data({seq:2,messages:[message(2)]}));
  p.open();await vi.advanceTimersByTimeAsync(0);
  expect(log.scrollTop).toBe(300);
  expect(log.firstChild).toBeTruthy();
  expect(log.children[0].children[1]).toBe('<script>bad()</script>');
  log.scrollTop=12;
  p.request.mockRejectedValueOnce(new Error('offline'));
  await vi.advanceTimersByTimeAsync(1100);
  p.request.mockResolvedValueOnce(p.data({seq:3,messages:[message(2),message(3)]}));
  await vi.advanceTimersByTimeAsync(3500);
  expect(p.request).toHaveBeenLastCalledWith('chat',{type:'poll',after:2});
  expect(log.childElementCount).toBe(2);
  expect(log.scrollTop).toBe(12);
  p.request.mockResolvedValueOnce({actor:{uuid:'other'},result:{seq:4,messages:[message(4)]}});
  await vi.advanceTimersByTimeAsync(1100);
  expect(p.showGate).toHaveBeenCalledOnce();
  p.chat.stop();
  expect(log.childElementCount).toBe(0);
  expect(p.elements.chatLatest.textContent).toBe('');
  await vi.advanceTimersByTimeAsync(3000);
  expect(p.request).toHaveBeenCalledTimes(4);
});

it('keeps the quest map as the only guidance surface and drops the old controls and hooks',()=>{
  const html = readFileSync(web+'index.html','utf8');
  const client = [html, ...['terminal','craft','garden','items'].map(source), readFileSync(web+'terminal.css','utf8')].join('\n');
  expect(client).not.toMatch(/fieldGuide|guide(?:Body|Results|Lanes|Filter|Issue|Fold|\.js|\.save)|itemDialog|closeItem|物品手册|查物品|开局推荐|craft-starters|data-source|dataset\.source/i);
  expect(html).not.toMatch(/>下一步<|>手册<|>收起</);
  expect(html).toContain('aria-controls="questAtlas"');
  expect(html).toContain('任务地图 <kbd>~</kbd>');
  expect(source('items')).toContain("request('recipes'");
});

it('routes the physical key and layout variants to the existing map only when available',()=>{
  const js=source('terminal');
  const state={player:{},snapshot:{progression:true}};
  const dialog={open:false}, btn={click:vi.fn(()=>dialog.open=true)}, close=vi.fn(()=>dialog.open=false);
  const $=s=>s==='#questAtlas'?dialog:btn;
  const onKey=runInNewContext(js.slice(js.indexOf('function shortcutBlocked'),js.indexOf('// Workshop actions'))+
    '\npageShortcut',{state,$,document:{querySelector:()=>dialog.open},window:{QuestAtlas:{close}}});
  const key=extra=>onKey({target:{},key:'~',preventDefault:vi.fn(),...extra});
  for(const flag of ['repeat','isComposing','altKey','ctrlKey','metaKey','defaultPrevented'])key({[flag]:true});
  for(const selector of ['input','textarea','select','[contenteditable]','#chat'])
    key({target:{closest:selectors=>selectors.split(',').includes(selector)}});
  key({target:{isContentEditable:true}}); key({keyCode:229});
  state.suspended=true; key({}); state.suspended=false;
  btn.hidden=true; key({}); btn.hidden=false;
  expect(btn.click).not.toHaveBeenCalled();
  key({key:'²',code:'Backquote'}); key({key:'~',shiftKey:true}); key({key:String.fromCharCode(96)});
  expect(btn.click).toHaveBeenCalledTimes(2);
  expect(close).toHaveBeenCalledOnce();
});

it('opens command chat once outside editors and dialogs, then invokes completion at the caret',async()=>{
  const p=page(), js=source('terminal');
  p.open();p.elements.chatClose.onclick();
  p.state.snapshot={};
  let modal=false;
  const handle=runInNewContext(js.slice(js.indexOf('function shortcutBlocked'),js.indexOf('// Workshop actions'))+
    '\npageShortcut',{state:p.state,window:{TerminalChat:p.chat},document:{querySelector:()=>modal}});
  const preventDefault=vi.fn();
  const press=extra=>handle({target:{},key:'/',preventDefault,...extra});
  for(const flag of ['repeat','isComposing','ctrlKey','altKey','metaKey','defaultPrevented'])press({[flag]:true});
  for(const name of ['select','textarea','input','[contenteditable]'])press({target:{closest:s=>s.includes(name)}});
  press({target:{isContentEditable:true}});press({keyCode:229});
  modal=true;press();modal=false;
  expect(p.elements.chatPanel.hidden).toBe(true);
  expect(preventDefault).not.toHaveBeenCalled();
  press({key:'?',code:'Slash'});press();
  expect(p.elements.chatToggle['aria-expanded']).toBe('true');
  expect(p.input.value).toBe('/');
  expect(p.input.selectionStart).toBe(1);
  await vi.advanceTimersByTimeAsync(190);
  expect(p.request).toHaveBeenCalledWith('chat',expect.objectContaining({type:'complete',text:'/'}));
});
