// Shared by the GTIdle multiplayer widget and the server-backed GTNH terminal.
// Extracted from userscript/widget.ts so neither host needs the other's DOM or game bridge.
import type { Renderer, RenderScene } from './renderer';

const MIN_ZOOM = 0.2;
const MAX_ZOOM = 2.5;
const WHEEL_STEP = 1.15;

export function wheelScale(deltaY: number): number {
  return Math.abs(deltaY) < 40 ? Math.pow(1.0025, -deltaY) : (deltaY < 0 ? WHEEL_STEP : 1 / WHEEL_STEP);
}

export function zoomAt(renderer: Renderer, nextZoom: number, anchorX?: number, anchorY?: number): void {
  const clamped = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, nextZoom));
  if (Math.abs(clamped - renderer.zoom) < 1e-4) return;
  const before = anchorX !== undefined && anchorY !== undefined
    ? renderer.pickWorld(anchorX, anchorY)
    : null;
  renderer.zoom = clamped;
  renderer.resize();
  renderer.updateCamera();
  if (before && anchorX !== undefined && anchorY !== undefined) {
    const after = renderer.pickWorld(anchorX, anchorY);
    if (after) {
      renderer.center[0] += before[0] - after[0];
      renderer.center[1] += before[1] - after[1];
      renderer.updateCamera();
    }
  }
}

type Pointer = Pick<PointerEvent, 'pointerId' | 'clientX' | 'clientY'>;

export class FactoryPinch {
  private points = new Map<number, Pointer>();
  private initial: { dist: number; zoom: number } | null = null;

  down(e: Pointer, zoom: number): boolean {
    this.points.set(e.pointerId, e);
    if (this.points.size === 2) this.initial = { dist: this.measure().dist, zoom };
    return !!this.initial;
  }

  private measure() {
    const [a, b] = this.points.values();
    return {
      dist: Math.hypot(b.clientX - a.clientX, b.clientY - a.clientY) || 1,
      midX: (a.clientX + b.clientX) / 2,
      midY: (a.clientY + b.clientY) / 2,
    };
  }

  move(e: Pointer) {
    if (!this.points.has(e.pointerId)) return null;
    this.points.set(e.pointerId, e);
    if (!this.initial || this.points.size !== 2) return null;
    const { dist, midX, midY } = this.measure();
    return { zoom: this.initial.zoom * dist / this.initial.dist, midX, midY };
  }

  up(e: Pointer): boolean {
    if (!this.points.delete(e.pointerId) || !this.initial) return false;
    if (this.points.size < 2) this.initial = null;
    return true;
  }
}

export function panMinimap(canvas: HTMLCanvasElement, chunks: readonly string[], renderer: Renderer,
  e: Pick<PointerEvent, 'clientX' | 'clientY'>): void {
  const rect = canvas.getBoundingClientRect();
  const { x0, y0, span } = mapBounds(chunks);
  renderer.center = [
    x0 + ((e.clientX - rect.left) / rect.width) * span,
    y0 + ((e.clientY - rect.top) / rect.height) * span,
  ];
  renderer.updateCamera();
}

export function mapBounds(chunks: readonly string[]): { x0: number; y0: number; span: number } {
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (const key of chunks) {
    const [cx, cy] = key.split(',').map(Number);
    x0 = Math.min(x0, cx * 16); y0 = Math.min(y0, cy * 16);
    x1 = Math.max(x1, cx * 16 + 16); y1 = Math.max(y1, cy * 16 + 16);
  }
  if (!isFinite(x0)) { x0 = 0; y0 = 0; x1 = 16; y1 = 16; }
  const span = Math.max(x1 - x0, y1 - y0, 16) + 8;
  return { x0: x0 - 4, y0: y0 - 4, span };
}

interface Zone {
  zx0: number; zy0: number; zx1: number; zy1: number;
  group: { color: string }; memberIds: readonly string[];
}

export function drawMinimap(canvas: HTMLCanvasElement, scene: RenderScene, renderer: Renderer,
  dimensions: (id: string) => {w: number; d: number} | undefined, groups: readonly Zone[] = []): void {
  const ctx = canvas.getContext('2d')!;
  const { x0, y0, span } = mapBounds(scene.chunks);
  const s = canvas.width / span;
  const th = renderer.theme;
  const pal = th === 'endfield'
    ? { bg: '#eaeae6', chunk: '#ffffff', border: '#c4c4bc', sel: '#161616', run: '#1c7c48', pow: '#0068a8', idle: '#c27b00', dim: '#d0d0c8', hit: '#161616', vp: '#161616' }
    : th === 'ae'
      ? { bg: '#8a8fa6', chunk: '#b5bacd', border: '#6e738a', sel: '#ffffff', run: '#087f96', pow: '#4d5cc2', idle: '#8c6520', dim: '#7e839a', hit: '#00c4e8', vp: '#007d97' }
      : { bg: '#080a0d', chunk: '#1b2430', border: '#2b3746', sel: '#ffffff', run: '#4fc98a', pow: '#5aa0e0', idle: '#e0a13c', dim: '#2a3340', hit: '#ffe066', vp: 'rgba(224,161,60,0.85)' };

  ctx.fillStyle = pal.bg;
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  if (renderer.dimBiome === 'garden') {
    // 花园为无限无边界地图：小地图整面铺满草坪底色 + 区块网格线
    ctx.fillStyle = th === 'classic' ? '#1c3323' : pal.chunk;
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.strokeStyle = th === 'classic' ? 'rgba(92, 168, 104, 0.28)' : pal.border;
    const cMinX = Math.floor(x0 / 16) - 1;
    const cMaxX = Math.ceil((x0 + span) / 16) + 1;
    const cMinY = Math.floor(y0 / 16) - 1;
    const cMaxY = Math.ceil((y0 + span) / 16) + 1;
    for (let cx = cMinX; cx <= cMaxX; cx++) {
      const px = (cx * 16 - x0) * s;
      ctx.beginPath(); ctx.moveTo(px, 0); ctx.lineTo(px, canvas.height); ctx.stroke();
    }
    for (let cy = cMinY; cy <= cMaxY; cy++) {
      const py = (cy * 16 - y0) * s;
      ctx.beginPath(); ctx.moveTo(0, py); ctx.lineTo(canvas.width, py); ctx.stroke();
    }
  } else {
    for (const key of scene.chunks) {
      const [cx, cy] = key.split(',').map(Number);
      ctx.fillStyle = pal.chunk;
      ctx.fillRect((cx * 16 - x0) * s, (cy * 16 - y0) * s, 16 * s, 16 * s);
      ctx.strokeStyle = pal.border;
      ctx.strokeRect((cx * 16 - x0) * s, (cy * 16 - y0) * s, 16 * s, 16 * s);
    }
  }
  // 编组分区色块（与 3D 地板标线同步）
  if (groups.length > 0) {
    for (const gb of groups) {
      const rx = (gb.zx0 - x0) * s;
      const ry = (gb.zy0 - y0) * s;
      const rw = Math.max(4, (gb.zx1 - gb.zx0) * s);
      const rh = Math.max(4, (gb.zy1 - gb.zy0) * s);
      ctx.fillStyle = gb.group.color + '2e';
      ctx.fillRect(rx, ry, rw, rh);
      ctx.strokeStyle = gb.group.color;
      ctx.lineWidth = gb.memberIds.every(id => renderer.selectedIds.has(id)) ? 1.8 : 1;
      ctx.strokeRect(rx, ry, rw, rh);
    }
    ctx.lineWidth = 1;
  }
  for (const m of scene.nodes) {
    const sp = dimensions(m.id) ?? { w: 1, d: 1 };
    const sMatch = renderer.searchMatchIds;
    ctx.fillStyle = (m.id === renderer.selectedId || renderer.selectedIds.has(m.id))
      ? pal.sel
      : sMatch
        ? (sMatch.has(m.id) ? pal.hit : pal.dim)
        : (m.status === 'running' ? pal.run : m.status === 'no-power' ? pal.pow : pal.idle);
    ctx.fillRect((m.x - x0) * s, (m.y - y0) * s, Math.max(2, sp.w * s), Math.max(2, sp.d * s));
  }
  const [cx, cy] = renderer.center;
  ctx.strokeStyle = pal.vp;
  const half = span / (2 * renderer.zoom);
  ctx.strokeRect((cx - half / 2 - x0) * s, (cy - half / 2 - y0) * s, half * s, half * s);
}

