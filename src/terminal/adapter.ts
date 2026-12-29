import type { Medium, NodeStatus, SceneData, SceneNode, SceneWire } from '../core/types';
import { GTIDLE_SPECS, type GtIdleVisualSpec } from '../gtidle/catalog';
import type { RenderScene, RenderVisual, TopMeter } from '../render/renderer';
import type { PlatformStyle } from '../render/platform';

/** The subset of /api/v1/snapshot consumed by the first 3D terminal view. */
export interface GtnhSlot {
  index: number;
  role: string;
  item: string;
  meta: number;
  count: number;
  label: string;
}

export interface GtnhEnergy {
  stored: number;
  capacity: number;
  inputVoltage: number;
  inputAmperage: number;
  outputVoltage: number;
  outputAmperage: number;
}

export interface GtnhNode {
  id: string;
  kind: string;
  label: string;
  dim: number;
  x: number;
  y: number;
  z: number;
  metaTileId?: number;
  visualType?: string;
  facing?: 'north' | 'east' | 'south' | 'west';
  readOnly?: boolean;
  active?: boolean;
  working?: boolean;
  progress?: number;
  progressMax?: number;
  eut?: number;
  energy?: GtnhEnergy;
  recipeMap?: string;
  input?: { start: number; count: number };
  output?: { start: number; count: number };
  slots?: GtnhSlot[];
  containerType?: string;
  chestKind?: 'normal' | 'trapped';
}

export interface GtnhPlatform extends PlatformStyle {
  dim: number;
  cx: number;
  cz: number;
}

export interface GtnhSnapshot {
  schemaVersion?: number;
  ready?: boolean;
  revision?: number;
  nodes?: GtnhNode[];
  platforms?: GtnhPlatform[];
  edges?: unknown[];
  dimensions?: { id: number; name?: string }[];
  stats?: { machines?: number; containers?: number; truncated?: boolean };
}

export interface TerminalScene {
  dimension: number;
  /** Projected (0,0) in absolute overworld block coordinates. */
  origin: { x: number; z: number };
  state: RenderScene;
  specs: Map<string, GtIdleVisualSpec>;
  visuals: Map<string, RenderVisual>;
  nodesById: Map<string, GtnhNode>;
  /** Both original inventories remain in nodesById; the scene draws only the lower-coordinate half. */
  chestAnchor: Map<string, string>;
  bounds: { minX: number; minY: number; maxX: number; maxY: number };
  /** true when world x/z were too sparse (or colliding) and a compact auto-layout was used. */
  autoLayout: boolean;
}

const CHUNK = 16;
const SPATIAL_MAX_SPAN = 64;
const AUTO_GRID_STEP = 3;

export const facingRotation = { south: 0, east: 1, north: 2, west: 3 } as const;

// These are the visual-only GTIdle catalog keys. Real GTNH recipes/state never come from GTIdle.
const MACHINE_SPEC_HINTS: ReadonlyArray<readonly [RegExp, keyof typeof GTIDLE_SPECS]> = [
  [/macerator/i, 'lvMacerator'],
  [/assembler/i, 'assembler'],
  [/alloy\s*smelter/i, 'lvAlloySmelter'],
  [/electric\s*furnace/i, 'lvElectricFurnace'],
  [/compressor/i, 'lvCompressor'],
  [/extruder/i, 'mvExtruder'],
  [/wiremill/i, 'lvWiremill'],
  [/bender/i, 'lvBender'],
  [/lathe/i, 'lvLathe'],
  [/cutter/i, 'lvCutter'],
  [/mixer/i, 'lvMixer'],
  [/centrifuge/i, 'lvCentrifuge'],
  [/electrolyzer/i, 'lvElectrolyzer'],
  [/chemical\s*reactor/i, 'lvChemicalReactor'],
  [/fluid\s*canner|canner/i, 'lvFluidCanner'],
  [/fluid\s*solidifier/i, 'lvFluidSolidifier'],
  [/forming\s*press/i, 'lvFormingPress'],
  [/laser\s*engraver/i, 'lvLaserEngraver'],
  [/sifter/i, 'lvSifter'],
  [/ore\s*washer/i, 'lvOreWasher'],
  [/polarizer/i, 'lvPolarizer'],
  [/brewery/i, 'lvBrewery'],
  [/distillery/i, 'lvDistillery'],
];

function voltageTier(voltage: number | undefined): number {
  if (voltage === undefined) return 2;
  if (voltage >= 512) return 4;
  if (voltage >= 128) return 3;
  if (voltage >= 32) return 2;
  return 1;
}

/** Maps a live GTNH machine/chest to an existing gtidle-3d visual spec. */
export function visualSpecForNode(node: GtnhNode): GtIdleVisualSpec {
  if (typeof node.visualType === 'string' && Object.hasOwn(GTIDLE_SPECS, node.visualType)) {
    return GTIDLE_SPECS[node.visualType];
  }
  if (node.kind === 'container') return GTIDLE_SPECS.chest;
  const haystack = (node.label || '') + ' ' + (node.recipeMap || '');
  for (const [pattern, key] of MACHINE_SPEC_HINTS) {
    if (pattern.test(haystack)) return GTIDLE_SPECS[key];
  }
  // Unknown basic machines render as a plain LV casing block, not a random wrong machine texture.
  return {
    name: node.label || node.id,
    w: 1,
    d: 1,
    h: 1,
    tier: voltageTier(node.energy?.inputVoltage),
    tileKey: 'unknown_basic_machine',
    category: 'machine',
  };
}

function statusForNode(node: GtnhNode): NodeStatus {
  if (node.kind !== 'machine') return 'idle';
  if (node.working === false) return 'off';
  if (node.active) return 'running';
  if (node.readOnly && !node.energy?.capacity) return 'idle';
  if ((node.energy?.stored ?? 0) <= 0) return 'no-power';
  return 'idle';
}

function topMeterForNode(node: GtnhNode): TopMeter | null {
  const energy = node.energy;
  if (node.kind !== 'machine' || !energy || energy.capacity <= 0) return null;
  const ratio = Math.max(0, Math.min(1, energy.stored / energy.capacity));
  const color: [number, number, number] = node.active ? [0.38, 0.78, 0.96] : [0.42, 0.82, 0.62];
  return { ratio, color };
}

function renderVisualForNode(node: GtnhNode, spec: GtIdleVisualSpec): RenderVisual {
  const wood = spec.tileKey === 'chest' && (!node.containerType || node.containerType === 'chest');
  return {
    w: spec.w,
    d: spec.d,
    h: wood ? 14 / 16 : spec.h,
    tier: spec.tier,
    tileKey: spec.tileKey,
    woodenChest: wood ? node.chestKind ?? 'normal' : undefined,
    latch: node.facing ? facingRotation[node.facing] : undefined,
    multiblock: spec.multiblock,
    coilKey: spec.coilKey,
    isChest: node.kind === 'container',
    topMeter: topMeterForNode(node),
  };
}

export function terminalDimensions(snapshot: GtnhSnapshot | null | undefined): number[] {
  const seen = new Set<number>();
  for (const platform of snapshot?.platforms ?? []) seen.add(platform.dim);
  for (const node of snapshot?.nodes ?? []) {
    if (node.kind === 'machine' || node.kind === 'container') seen.add(node.dim);
  }
  return [...seen].sort((a, b) => a - b);
}

/** Pair only unambiguous same-kind neighbours in world space, before projecting or compacting. */
function pairChests(nodes: GtnhNode[], specs: Map<string, GtIdleVisualSpec>): Map<string, string> {
  const key = (n: GtnhNode, dx = 0, dz = 0) =>
    `${n.chestKind ?? 'normal'}:${n.x + dx},${n.y},${n.z + dz}`;
  const cells = new Map<string, GtnhNode>();
  for (const n of nodes) {
    if (n.kind === 'container' && (!n.containerType || n.containerType === 'chest') && specs.get(n.id) === GTIDLE_SPECS.chest) {
      cells.set(key(n), n);
    }
  }
  const neighbours = (n: GtnhNode) => [
    cells.get(key(n, 1)), cells.get(key(n, -1)), cells.get(key(n, 0, 1)), cells.get(key(n, 0, -1)),
  ].filter((other): other is GtnhNode => !!other);
  const anchors = new Map<string, string>();
  for (const n of cells.values()) {
    const adjacent = neighbours(n);
    if (adjacent.length !== 1) continue;
    const other = adjacent[0];
    if (other.x < n.x || other.z < n.z || neighbours(other).length !== 1) continue;
    anchors.set(other.id, n.id);
    const alongZ = other.z !== n.z;
    specs.set(n.id, alongZ ? { ...GTIDLE_SPECS.largeChest, w: 1, d: 2 } : GTIDLE_SPECS.largeChest);
  }
  return anchors;
}

/**
 * Converts the live server snapshot into the exact SceneData consumed by gtidle-3d's Renderer.
 * Real machine labels/status/EU stay from GTNH; only the 2D layout and visual spec are derived here.
 */
export function buildTerminalScene(snapshot: GtnhSnapshot | null | undefined, dimension: number): TerminalScene | null {
  const nodes = (snapshot?.nodes ?? []).filter(
    node => node.dim === dimension && (node.kind === 'machine' || node.kind === 'container'),
  );
  const platforms = (snapshot?.platforms ?? []).filter(p => p.dim === dimension);
  if (!nodes.length && !platforms.length) return null;

  const specs = new Map<string, GtIdleVisualSpec>();
  const visuals = new Map<string, RenderVisual>();
  const nodesById = new Map<string, GtnhNode>();
  let minWx = Infinity, maxWx = -Infinity, minWz = Infinity, maxWz = -Infinity;
  for (const node of nodes) {
    specs.set(node.id, visualSpecForNode(node));
    nodesById.set(node.id, node);
    minWx = Math.min(minWx, node.x);
    maxWx = Math.max(maxWx, node.x);
    minWz = Math.min(minWz, node.z);
    maxWz = Math.max(maxWz, node.z);
  }

  const seenCoords = new Set<string>();
  let duplicate = false;
  for (const node of nodes) {
    const key = node.x + ',' + node.z;
    if (seenCoords.has(key)) duplicate = true;
    seenCoords.add(key);
  }
  // A compacted grid of machines would no longer line up with the built floors and torches.
  const autoLayout = !platforms.length && (duplicate || maxWx - minWx > SPATIAL_MAX_SPAN || maxWz - minWz > SPATIAL_MAX_SPAN);
  for (const p of platforms) {
    minWx = Math.min(minWx, p.cx * CHUNK);
    minWz = Math.min(minWz, p.cz * CHUNK);
  }
  const chestAnchor = pairChests(nodes, specs);
  const order = nodes.filter(n => !chestAnchor.has(n.id))
    .sort((a, b) => a.x - b.x || a.z - b.z || a.id.localeCompare(b.id));
  const cols = Math.ceil(Math.sqrt(order.length));
  // Preserve the real chunk-local placement (not just the bounding box offset), but rebase to chunk 0,0.
  const chunkBaseX = Math.floor(minWx / CHUNK) * CHUNK;
  const chunkBaseZ = Math.floor(minWz / CHUNK) * CHUNK;

  const sceneNodes: SceneNode[] = [];
  const chunks = new Set<string>();
  let minGx = Infinity, minGy = Infinity, maxX = 0, maxY = 0;
  const styles = new Map<string, PlatformStyle>();
  for (const p of platforms) {
    const x = p.cx * CHUNK - chunkBaseX, y = p.cz * CHUNK - chunkBaseZ;
    const key = `${x / CHUNK},${y / CHUNK}`;
    chunks.add(key);
    styles.set(key, p);
    minGx = Math.min(minGx, x);
    minGy = Math.min(minGy, y);
    maxX = Math.max(maxX, x + CHUNK);
    maxY = Math.max(maxY, y + CHUNK);
  }
  order.forEach((node, index) => {
    const spec = specs.get(node.id)!;
    const gx = autoLayout ? (index % cols) * AUTO_GRID_STEP : node.x - chunkBaseX;
    const gy = autoLayout ? Math.floor(index / cols) * AUTO_GRID_STEP : node.z - chunkBaseZ;
    const progressMax = node.progressMax ?? 0;
    const progress = progressMax > 0 ? Math.max(0, Math.min(1, (node.progress ?? 0) / progressMax)) : 0;
    sceneNodes.push({
      id: node.id,
      type: 'gtnh:' + (node.kind || 'node'),
      x: gx,
      y: gy,
      rot: node.facing ? facingRotation[node.facing] : spec.tileKey === 'chest' && spec.d === 2 ? 1 : 0,
      status: statusForNode(node),
      progress,
    });
    visuals.set(node.id, renderVisualForNode(node, spec));
    minGx = Math.min(minGx, gx);
    minGy = Math.min(minGy, gy);
    maxX = Math.max(maxX, gx + spec.w);
    maxY = Math.max(maxY, gy + spec.d);
    for (let cx = Math.floor(gx / CHUNK); cx <= Math.floor((gx + spec.w - 1) / CHUNK); cx++) {
      for (let cy = Math.floor(gy / CHUNK); cy <= Math.floor((gy + spec.d - 1) / CHUNK); cy++) {
        chunks.add(cx + ',' + cy);
      }
    }
  });

  // Edges are intentionally not invented here. The first live server snapshot only has nodes.
  const wires: SceneWire[] = [];
  const state: RenderScene = { chunks: [...chunks], nodes: sceneNodes, wires };
  if (snapshot?.platforms) state.platforms = styles;
  return {
    dimension,
    origin: { x: chunkBaseX, z: chunkBaseZ },
    state,
    specs,
    visuals,
    nodesById,
    chestAnchor,
    bounds: { minX: minGx, minY: minGy, maxX: Math.max(minGx + 1, maxX), maxY: Math.max(minGy + 1, maxY) },
    autoLayout,
  };
}

export type { Medium, NodeStatus, SceneData, SceneNode, SceneWire };
