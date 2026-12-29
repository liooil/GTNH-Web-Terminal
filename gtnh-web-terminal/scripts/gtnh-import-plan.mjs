#!/usr/bin/env node
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const inputPath = process.argv[2] ? path.resolve(process.argv[2]) : 'C:\\Users\\LiuXi\\Downloads\\放置格雷-2026-12-15.json';
const out = path.join(root, 'build', 'import-plan.json');
const doc = path.join(root, 'docs', 'gtnh-import-plan.md');
const vanilla = { bench: ['minecraft:crafting_table', '工作台'], furnace: ['minecraft:furnace', '熔炉'], cauldron: ['minecraft:cauldron', '炼药锅'], chest: ['minecraft:chest', '箱子'], largeChest: ['minecraft:chest', '大型箱子（双箱）'] };
const arr = (v) => Array.isArray(v) ? v : [];
const obj = (v) => v && typeof v === 'object' ? v : {};
const snake = (v) => String(v).replace(/([a-z0-9])([A-Z])/g, '$1_$2').replace(/[^a-zA-Z0-9]+/g, '_').toLowerCase();
function mapType(type, category) {
  const name = String(type || 'unknown');
  if (vanilla[name]) return { status: 'supported', planKind: 'vanilla-block', target: vanilla[name][0], label: vanilla[name][1], reason: '原版方块可直接映射' };
  if (/(smeltery|cokeoven|brickblast|blastfurnace|cleanroom|boiler|turbine|portal)/i.test(name)) return { status: 'unsupported', planKind: 'manual', target: null, label: '需手工搭建', reason: '多方块结构或传送门需手工处理' };
  const tier = name.match(/^(lv|mv|hv)(.+)$/i);
  if (tier) return { status: 'approximate', planKind: 'gt-machine', target: 'gregtech:' + tier[1].toLowerCase() + '_' + snake(tier[2]), label: 'GT ' + tier[1].toUpperCase() + ' 机器：' + tier[2], tier: tier[1].toUpperCase(), machine: tier[2], reason: '按 GT 机器名称映射，电路/朝向需复核' };
  if (category === 'container') return { status: 'approximate', planKind: 'storage', target: 'minecraft:' + snake(name), label: '容器：' + name, reason: '库存可迁移，材质/容量需复核' };
  return { status: 'unsupported', planKind: 'manual', target: null, label: '未知类型：' + name, reason: '没有安全自动映射' };
}
function coord(positions, e) { const p = positions['connection:' + (e.dim || 'overworld') + ':' + e.id]; return p && typeof p === 'object' ? { x: p.x ?? null, y: p.y ?? null, w: p.w ?? null, h: p.h ?? null, fitted: p.fitted ?? null } : null; }
if (!fs.existsSync(inputPath)) { console.error('找不到输入文件：' + inputPath); process.exit(1); }
const source = JSON.parse(fs.readFileSync(inputPath, 'utf8'));
const devices = arr(source.devices), containers = arr(source.containers), edges = arr(source.edges), networks = arr(source.networks), positions = obj(source.positions);
const entities = devices.map(e => ({ ...e, category: 'device' })).concat(containers.map(e => ({ ...e, category: 'container' })));
const dimensions = {}; entities.forEach(e => { const d = String(e.dim || 'unknown'); dimensions[d] = (dimensions[d] || 0) + 1; });
const items = entities.map(e => { const m = mapType(e.type, e.category); return { id: e.id, category: e.category, type: e.type || 'unknown', dimension: e.dim || null, deployed: e.deployed !== false, status: m.status, planKind: m.planKind, target: m.target, label: m.label, reason: m.reason, tier: m.tier || null, machine: m.machine || null, coordinate: coord(positions, e), storage: e.storage || null }; });
const byStatus = { supported: 0, approximate: 0, unsupported: 0 }; items.forEach(i => byStatus[i.status]++);
const coordinates = items.filter(i => i.coordinate).length;
const plan = { schemaVersion: 1, generatedAt: new Date().toISOString(), input: inputPath, warning: '仅生成导入计划，不修改服务器世界或存档', stats: { devices: devices.length, containers: containers.length, entities: entities.length, edges: edges.length, networks: networks.length, dimensions: Object.keys(dimensions).length, coordinates, byStatus, byDimension: dimensions }, items, edges: edges.map(e => ({ id: e.id || null, kind: e.kind || null, material: e.material || null, from: e.from || null, to: e.to || null, network: e.network || null, status: 'approximate', reason: '保留拓扑供服务器侧复核，不执行连接' })), networks: networks.map(n => ({ id: n.id || null, name: n.name || null, voltage: n.voltage || null, devices: arr(n.devices), status: 'approximate', reason: '电网需在 GTNH 中手工接线' })) };
fs.mkdirSync(path.dirname(out), { recursive: true }); fs.mkdirSync(path.dirname(doc), { recursive: true }); fs.writeFileSync(out, JSON.stringify(plan, null, 2) + '\n');
const types = {}; items.forEach(i => { types[i.type] = (types[i.type] || 0) + 1; });
const typeRows = Object.keys(types).sort().map(t => { const i = items.find(x => x.type === t); return '| ' + t + ' | ' + types[t] + ' | ' + i.status + ' | ' + (i.target || 'manual') + ' |'; }).join('\n');
const dimRows = Object.keys(dimensions).sort().map(d => '| ' + d + ' | ' + dimensions[d] + ' |').join('\n');
const markdown = '# GTNH 存档导入计划\n\n> 由 `scripts/gtnh-import-plan.mjs` 生成；仅描述计划，**不会修改服务器世界**。\n\n- 输入：`' + inputPath + '`\n- 生成时间：' + plan.generatedAt + '\n- 实体：' + entities.length + '（设备 ' + devices.length + '，容器 ' + containers.length + '）\n- 连线：' + edges.length + '；网络：' + networks.length + '；维度：' + Object.keys(dimensions).length + '；有坐标实体：' + coordinates + '\n- 状态：supported ' + byStatus.supported + '，approximate ' + byStatus.approximate + '，unsupported ' + byStatus.unsupported + '\n\n## 维度统计\n\n| 维度 | 实体数 |\n| --- | ---: |\n' + dimRows + '\n\n## 类型映射\n\n| 类型 | 数量 | 状态 | 计划目标 |\n| --- | ---: | --- | --- |\n' + typeRows + '\n\n## 状态说明\n\n- **supported**：bench/furnace/cauldron/chest/largeChest 映射原版方块。\n- **approximate**：GT 常见 LV/MV/HV 机器按名称生成计划项；容器、连线和电网需复核。\n- **unsupported**：多方块和传送门标记为 manual，不自动放置。\n\n脚本只读 JSON 并写入输出文件，不连接服务器、不执行放置命令。\n';
fs.writeFileSync(doc, markdown); console.log(JSON.stringify({ output: out, docs: doc, stats: plan.stats }, null, 2));