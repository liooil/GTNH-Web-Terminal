import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import { expect, it, vi } from 'vitest';

const web = 'gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/';
const html = readFileSync(web + 'index.html','utf8');
const script = readFileSync(web + 'terminal.js','utf8');

it('binds the workspace controls to one persistent factory canvas', () => {
  const ids = [...html.matchAll(/\bid="([^"]+)"/g)].map(m => m[1]);
  expect(new Set(ids).size).toBe(ids.length);
  for (const [,id] of script.matchAll(/\$\('#([\w-]+)'\)/g)) expect(ids).toContain(id);
  expect(html.indexOf('id="factory3d"')).toBeLessThan(html.indexOf('id="dock"'));
  expect(html).toContain('aria-controls="dock"');
  expect(html).toContain('aria-controls="map"');
  expect(html.indexOf('<nav id="workTabs"')).toBeLessThan(html.indexOf('id="studio"'));
  expect(html).toContain('data-work="Factory" aria-controls="map"');
  expect(html).not.toMatch(/id="open(Map|Tools)"/);
  expect(html.indexOf('id="plotControls"')).toBeLessThan(html.indexOf('id="plotBadge"'));
  expect(script).not.toContain('countGlass');
  expect(script).not.toContain('panels[current]?.reset()');
});

// The same DOM handlers as the embedded page, with no network or game server.
function transfer() {
  const output = {index:3,role:'output',stamp:'v1',count:6,label:'粉'};
  const nodes = [
    {id:'mill',kind:'machine',input:{count:1},slots:[{...output,index:1,role:'input'},output]},
    {id:'chest',kind:'container',slots:[]},
    {id:'kiln',kind:'machine',visualType:'furnace',input:{count:1},slots:[{...output,index:1,role:'fuel'}]},
    {id:'bench',kind:'machine',readOnly:true,slots:[]}
  ];
  const state = {snapshot:{nodes},inventory:{exists:true,slots:[]}};
  const controls = {};
  const $ = selector => controls[selector] ||= {value:'',validity:{valid:true}};
  const perform = vi.fn();
  const helpers = script.slice(script.indexOf('const nodes ='),script.indexOf('function clearSelection'));
  const logic = script.slice(script.indexOf('function move('),script.indexOf('// The grid is stable'));
  const api = runInNewContext(helpers + logic + '\ntransfers', {
    state, $, perform, locked:()=>false, update:(el,html)=>{ el.html=html; },
    attr:String, esc:String, toast:vi.fn()
  });
  api.start();
  return {api, $, perform, output};
}

it('allows stamped output only, excludes read-only targets and sends exactly one requested move', () => {
  const {api,$,perform} = transfer();
  $('#transferFrom').value = 'mill'; api.draw();
  expect($('#transferSlot').html).not.toContain('1:v1');
  expect($('#transferTo').html).not.toMatch(/bench|mill/);
  $('#transferSlot').value = '3:v1'; api.target('chest');
  $('#transferCount').value = '2';
  $('#sendStack').onclick();
  expect(perform).toHaveBeenCalledTimes(1);
  expect(perform).toHaveBeenCalledWith({type:'inventory.move',from:'mill',fromSlot:3,expectedFrom:'v1',to:'chest',count:2});
  $('#transferFrom').value = 'kiln'; $('#transferFrom').onchange();
  expect($('#transferSlot').html).toContain('1:v1');
});

it('drops a stale slot instead of transferring the replacement stack', () => {
  const {api,$,perform,output} = transfer();
  $('#transferFrom').value = 'mill'; api.draw();
  $('#transferSlot').value = '3:v1'; api.target('chest');
  expect($('#sendStack').disabled).toBe(false);
  output.stamp = 'v2';
  $('#sendStack').onclick();
  expect($('#sendStack').disabled).toBe(true);
  expect(perform).not.toHaveBeenCalled();
});
