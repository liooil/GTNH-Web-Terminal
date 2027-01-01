import { drawMinimap, FactoryPinch, panMinimap, wheelScale, zoomAt } from '../render/factory-view';
import { Atlas } from '../render/atlas';
import { addPlatformTiles } from '../render/platform';
import { Renderer } from '../render/renderer';
import { GTIDLE_SPECS } from '../gtidle/catalog';
import { localAtlas } from './local-atlas';
import {
  buildTerminalScene,
  facingRotation,
  terminalDimensions,
  type GtnhSnapshot,
  type TerminalScene,
} from './adapter';

export interface Terminal3DMountOptions {
  minimap?: HTMLCanvasElement;
  onZoom?: (percent: number) => void;
  onSelect?: (id: string, fromLabel: boolean) => void;
}

interface Cell { x: number; z: number }
interface Placement {
  remove: boolean;
  hover(cell: Cell | null): void;
  pick(cell: Cell): void;
  rotate(): void;
}
interface Preview {
  blocks: (Cell & { kind: 'bench' | 'furnace' | 'chest' | 'cauldron' })[];
  facing: keyof typeof facingRotation;
  mode: 'plan' | 'invalid' | 'place' | 'remove';
}

export interface Terminal3DHandle {
  setLayers(names: boolean, roof: boolean, ids?: boolean): void;
  dimensions(): number[];
  focusSelected(): void;
  resetZoom(): void;
  setPlacement(handlers: Placement | null): void;
  setPreview(preview: Preview | null): void;
  setSnapshot(snapshot: GtnhSnapshot | null): void;
  setSelected(id: string | null): void;
  getSelected(): string | null;
  getDimension(): number | null;
  setDimension(dimension: number): void;
  recenter(): void;
  zoomIn(): void;
  zoomOut(): void;
  resize(): void;
  destroy(): void;
}

let atlasPromise: Promise<Atlas> | null = null;

function loadAtlas(): Promise<Atlas> {
  if (!atlasPromise) {
    atlasPromise = localAtlas().then(async atlas => {
      await addPlatformTiles(atlas);
      return atlas;
    });
    atlasPromise.catch(() => { atlasPromise = null; });
  }
  return atlasPromise;
}

interface DragState {
  pointerId: number;
  startX: number;
  startY: number;
  centerX: number;
  centerY: number;
  moved: boolean;
}

class Terminal3DController implements Terminal3DHandle {
  private readonly canvas: HTMLCanvasElement;
  private readonly labelLayer: HTMLElement;
  private readonly options: Terminal3DMountOptions;
  private readonly renderer: Renderer;
  private readonly ghost = new Set<string>();
  private readonly labelEls = new Map<string, HTMLButtonElement>();
  private snapshot: GtnhSnapshot | null = null;
  private scene: TerminalScene | null = null;
  private dimension: number | null = null;
  private selectedId: string | null = null;
  private labelsSignature = '';
  private raf = 0;
  private lastAnimFrame = -1;
  private dirty = true;
  private destroyed = false;
  private drag: DragState | null = null;
  private readonly pinch = new FactoryPinch();
  private names = true;
  private ids = false;
  private readonly reduced = window.matchMedia('(prefers-reduced-motion: reduce)');
  private roof = false;
  private mapDirty = true;
  private placement: Placement | null = null;
  private preview: Preview | null = null;
  private resizeObserver: ResizeObserver | null = null;
  private fitWhenVisible = false;

  constructor(
    canvas: HTMLCanvasElement,
    labelLayer: HTMLElement,
    atlas: Atlas,
    options: Terminal3DMountOptions,
  ) {
    this.canvas = canvas;
    this.labelLayer = labelLayer;
    this.options = options;
    this.renderer = new Renderer(canvas, atlas);
    this.renderer.theme = 'classic';
    this.renderer.dimBiome = 'overworld';
    this.renderer.mezzanine = false;
    this.renderer.overlay = 'normal';

    options.minimap?.addEventListener('pointerdown', this.onMinimap);
    canvas.addEventListener('lostpointercapture', this.onPointerUp);
    canvas.addEventListener('pointerdown', this.onPointerDown);
    canvas.addEventListener('pointerleave', this.onPointerLeave);
    window.addEventListener('pointermove', this.onPointerMove);
    window.addEventListener('pointerup', this.onPointerUp);
    window.addEventListener('pointercancel', this.onPointerUp);
    canvas.addEventListener('wheel', this.onWheel, { passive: false });
    canvas.addEventListener('dblclick', this.onDoubleClick);
    canvas.addEventListener('keydown', this.onKeyDown);
    canvas.addEventListener('contextmenu', this.onContextMenu);
    window.addEventListener('resize', this.onWindowResize);
    if (typeof ResizeObserver !== 'undefined') {
      this.resizeObserver = new ResizeObserver(() => {
        if (this.destroyed) return;
        this.resize();
      });
      this.resizeObserver.observe(canvas);
    }
    this.raf = requestAnimationFrame(this.frame);
  }

  setSnapshot(snapshot: GtnhSnapshot | null): void {
    if (this.destroyed) return;
    this.snapshot = snapshot;
    const dimensions = terminalDimensions(snapshot);
    if (dimensions.length === 0) {
      this.scene = null;
      this.options.minimap?.getContext('2d')?.clearRect(0, 0, this.options.minimap.width, this.options.minimap.height);
      this.setPreview(null);
      this.dimension = null;
      this.selectedId = null;
      this.clearLabels();
      // Never leave stale old meshes behind when the last machine disappears or the player logs out.
      this.renderer.buildScene({ chunks: [], nodes: [], wires: [] }, {}, this.ghost, () => null);
      this.dirty = false;
      return;
    }

    const selectedNode = (snapshot?.nodes ?? []).find(node => node.id === this.selectedId);
    let nextDimension = this.dimension;
    if (selectedNode && dimensions.includes(selectedNode.dim)) nextDimension = selectedNode.dim;
    if (nextDimension === null || !dimensions.includes(nextDimension)) {
      const machine = (snapshot?.nodes ?? []).find(node => node.kind === 'machine');
      nextDimension = machine ? machine.dim : dimensions[0];
    }
    const dimensionChanged = nextDimension !== this.dimension;
    const previousScene = this.scene;
    this.dimension = nextDimension;
    this.scene = buildTerminalScene(snapshot, nextDimension);
    if (this.preview && (previousScene?.origin.x !== this.scene?.origin.x || previousScene?.origin.z !== this.scene?.origin.z)) {
      this.setPreview(this.preview);
    }
    if (this.scene && !this.scene.visuals.has(this.selectedId ?? '')) this.selectedId = null;

    const signature = this.makeLabelsSignature();
    if (signature !== this.labelsSignature) {
      this.labelsSignature = signature;
      this.rebuildLabels();
    } else {
      this.updateLabelsText();
    }
    const before = previousScene?.state.platforms, after = this.scene?.state.platforms;
    const layoutChanged = before?.size !== after?.size || (after && [...after.keys()].some(k => !before?.has(k)));
    if (dimensionChanged || !previousScene || layoutChanged) this.fitCamera();
    this.dirty = true;
  }

  dimensions(): number[] {
    return terminalDimensions(this.snapshot);
  }

  setLayers(names: boolean, roof: boolean, ids = false): void {
    this.ids = ids;
    this.names = names;
    this.roof = roof;
    this.labelLayer.hidden = !!this.placement || !(names || ids);
    this.updateLabelsText();
    this.dirty = true;
  }

  setPlacement(handlers: Placement | null): void {
    if (this.destroyed) return;
    this.placement = handlers;
    this.labelLayer.hidden = !!handlers || !(this.names || this.ids);
    this.canvas.style.cursor = handlers ? 'crosshair' : 'grab';
    if (handlers) this.setDimension(0);
    else this.setPreview(null);
    this.dirty = true;
  }

  setPreview(preview: Preview | null): void {
    if (this.destroyed) return;
    this.preview = preview;
    const scene = this.scene;
    if (!scene || scene.dimension !== 0 || !this.placement || !preview?.blocks.length) {
      this.renderer.setBlueprint([], 0, 'plan');
      this.renderer.setCursor(null);
      return;
    }
    const rot = facingRotation[preview.facing];
    const blocks = preview.blocks.map(({ x, z, kind }) => {
      const chest = kind === 'chest';
      return { x: x - scene.origin.x, y: z - scene.origin.z, visual: {
        ...GTIDLE_SPECS[kind], latch: rot,
        woodenChest: chest ? 'normal' as const : undefined,
      } };
    });
    const { x, y } = blocks[0];
    const ok = preview.mode !== 'invalid';
    this.renderer.setCursor({ x, y, w: 1, d: 1, rot, ok, color: ok ? [0.3, 0.88, 0.62] : [1, 0.2, 0.2] });
    this.renderer.setBlueprint(blocks, rot, preview.mode);
  }

  setSelected(id: string | null): void {
    if (this.destroyed) return;
    const anchor = id && this.scene?.chestAnchor.get(id) || id;
    const next = anchor && this.scene?.visuals.has(anchor) ? anchor : null;
    if (next === this.selectedId) return;
    this.selectedId = next;
    for (const [nodeId, element] of this.labelEls) {
      element.classList.toggle('selected', nodeId === this.selectedId);
    }
    this.dirty = true;
  }

  getSelected(): string | null {
    return this.selectedId;
  }

  getDimension(): number | null {
    return this.dimension;
  }

  setDimension(dimension: number): void {
    if (this.destroyed || !this.snapshot || dimension === this.dimension || (this.placement && dimension !== 0)) return;
    if (!terminalDimensions(this.snapshot).includes(dimension)) return;
    this.scene = buildTerminalScene(this.snapshot, dimension);
    if (!this.scene) return;
    this.dimension = dimension;
    if (!this.scene.visuals.has(this.selectedId ?? '')) this.selectedId = null;
    this.labelsSignature = this.makeLabelsSignature();
    this.rebuildLabels();
    this.fitCamera();
    this.dirty = true;
  }

  recenter(): void {
    if (this.destroyed) return;
    this.fitCamera();
  }

  resetZoom(): void {
    this.zoomBy(1 / this.renderer.zoom);
  }

  focusSelected(): void {
    const hit = this.scene?.state.nodes.find(n => n.id === this.selectedId);
    const visual = hit && this.scene?.visuals.get(hit.id);
    if (!hit || !visual) return;
    this.renderer.center = [hit.x + visual.w / 2, hit.y + visual.d / 2];
    this.renderer.zoom = Math.max(this.renderer.zoom, 1.25);
    this.resize();
  }

  zoomIn(): void {
    this.zoomBy(1.25);
  }

  zoomOut(): void {
    this.zoomBy(1 / 1.25);
  }

  resize(): void {
    if (!this.canvas.clientWidth || !this.canvas.clientHeight) return;
    if (this.fitWhenVisible) {
      this.fitWhenVisible = false;
      this.fitCamera();
      return;
    }
    this.mapDirty = true;
    this.options.onZoom?.(Math.round(this.renderer.zoom * 100));
    this.renderer.resize();
    this.renderer.updateCamera();
  }

  destroy(): void {
    if (this.destroyed) return;
    this.destroyed = true;
    cancelAnimationFrame(this.raf);
    this.options.minimap?.removeEventListener('pointerdown', this.onMinimap);
    this.canvas.removeEventListener('lostpointercapture', this.onPointerUp);
    this.canvas.removeEventListener('pointerdown', this.onPointerDown);
    this.canvas.removeEventListener('pointerleave', this.onPointerLeave);
    this.labelLayer.hidden = false;
    this.canvas.style.cursor = '';
    this.placement = null;
    window.removeEventListener('pointermove', this.onPointerMove);
    window.removeEventListener('pointerup', this.onPointerUp);
    window.removeEventListener('pointercancel', this.onPointerUp);
    this.canvas.removeEventListener('wheel', this.onWheel);
    this.canvas.removeEventListener('dblclick', this.onDoubleClick);
    this.canvas.removeEventListener('keydown', this.onKeyDown);
    this.canvas.removeEventListener('contextmenu', this.onContextMenu);
    window.removeEventListener('resize', this.onWindowResize);
    this.resizeObserver?.disconnect();
    this.resizeObserver = null;
    this.clearLabels();
  }

  private fitCamera(): void {
    // A new scene may arrive while another terminal page is active.
    this.fitWhenVisible = !this.canvas.clientWidth || !this.canvas.clientHeight;
    if (this.fitWhenVisible) return;
    if (!this.scene) {
      this.renderer.center = [0, 0];
      this.renderer.zoom = 0.5;
      this.renderer.updateCamera();
      return;
    }
    this.mapDirty = true;
    const bounds = this.scene.bounds;
    this.renderer.center = [(bounds.minX + bounds.maxX) / 2, (bounds.minY + bounds.maxY) / 2];
    // An isometric cell spans 64 x 32 CSS pixels at zoom 1.
    const span = Math.max(2, (bounds.maxX - bounds.minX + bounds.maxY - bounds.minY) / 2);
    this.renderer.zoom = Math.max(0.2, Math.min(1.35,
      this.canvas.clientWidth / (64 * (span + 2)), this.canvas.clientHeight / (32 * (span + 5))));
    this.resize();
  }

  private zoomBy(factor: number, anchorX?: number, anchorY?: number): void {
    zoomAt(this.renderer, this.renderer.zoom * factor, anchorX, anchorY);
    this.options.onZoom?.(Math.round(this.renderer.zoom * 100));
    this.mapDirty = true;
  }

  private readonly onMinimap = (e: PointerEvent): void => {
    if (!this.scene || !this.options.minimap || e.button !== 0) return;
    panMinimap(this.options.minimap, this.scene.state.chunks, this.renderer, e);
    this.mapDirty = true;
  };

  private makeLabelsSignature(): string {
    if (!this.scene) return '';
    return this.scene.state.nodes
      .map(node => {
        const data = this.scene?.nodesById.get(node.id);
        return node.id + '|' + (data?.label ?? '') + '|' + (data?.kind ?? '');
      })
      .join(';');
  }

  private rebuildLabels(): void {
    this.labelLayer.innerHTML = '';
    this.labelEls.clear();
    if (!this.scene) return;
    for (const node of this.scene.state.nodes) {
      const data = this.scene.nodesById.get(node.id);
      if (!data) continue;
      const label = document.createElement('button');
      label.type = 'button';
      label.className = 'view3d-label' + (data.kind === 'container' ? ' container' : '');
      label.addEventListener('dblclick', () => this.focusSelected());
      label.dataset.nodeId = node.id;
      label.classList.toggle('selected', node.id === this.selectedId);
      label.addEventListener('click', event => {
        event.stopPropagation();
        this.selectFromScene(node.id, true);
      });
      this.labelLayer.appendChild(label);
      this.labelEls.set(node.id, label);
    }
    this.updateLabelsText();
  }

  private updateLabelsText(): void {
    if (!this.scene) return;
    for (const [id, element] of this.labelEls) {
      const data = this.scene.nodesById.get(id);
      const text = [this.names && data?.label, this.ids && id].filter(Boolean).join(' · ') || id;
      if (element.textContent !== text) element.textContent = text;
    }
  }

  private clearLabels(): void {
    this.labelLayer.innerHTML = '';
    this.labelEls.clear();
    this.labelsSignature = '';
  }

  private selectFromScene(id: string, fromLabel = false): void {
    const node = this.scene?.nodesById.get(id);
    if (!node || (node.kind !== 'machine' && node.kind !== 'container')) return;
    this.setSelected(id);
    this.options.onSelect?.(id, fromLabel);
  }

  private updateLabels(): void {
    if (!this.scene || !this.labelLayer) return;
    const layerRect = this.labelLayer.getBoundingClientRect();
    if (layerRect.width < 2 || layerRect.height < 2) return;
    for (const [id, element] of this.labelEls) {
      const node = this.scene.state.nodes.find(candidate => candidate.id === id);
      const visual = this.scene.visuals.get(id);
      if (!node || !visual) continue;
      const below = this.scene.nodesById.get(id)?.kind === 'container';
      const point = below
        ? this.renderer.worldToScreen(node.x + visual.w / 2, node.y + visual.d / 2, 0.02)
        : this.renderer.worldToScreen(node.x + visual.w / 2, node.y + visual.d / 2, visual.h + 0.28);
      element.hidden = point.x < layerRect.left || point.x > layerRect.right ||
        point.y < layerRect.top || point.y > layerRect.bottom;
      if (element.hidden) continue;
      const x = Math.max(8, Math.min(layerRect.width - 8, point.x - layerRect.left));
      const y = Math.max(16, Math.min(layerRect.height - (below ? 34 : 8), point.y - layerRect.top));
      element.style.left = x + 'px';
      element.style.top = y + 'px';
      element.style.transform = below ? 'translate(-50%, 6px)' : 'translate(-50%, -100%)';
    }
  }

  private readonly frame = (now: number): void => {
    if (this.destroyed) return;
    this.raf = requestAnimationFrame(this.frame);
    if (!this.canvas.clientWidth || !this.canvas.clientHeight) return;
    const animFrame = this.reduced.matches ? 0 : Math.floor(now / 260) % 4;
    if (animFrame !== this.lastAnimFrame) {
      this.lastAnimFrame = animFrame;
      this.dirty = true;
    }
    if (!this.scene) {
      this.renderer.render();
      return;
    }
    if (this.dirty) {
      this.renderer.animFrame = animFrame;
      this.mapDirty = true;
      this.renderer.showGlassRoof = this.roof && !this.placement && !!this.scene.state.platforms?.size;
      this.renderer.selectedId = this.selectedId;
      this.renderer.selectedIds = this.selectedId ? new Set([this.selectedId]) : new Set();
      this.renderer.buildScene(
        this.scene.state,
        {},
        this.ghost,
        node => this.scene?.visuals.get(node.id) ?? null,
      );
      this.dirty = false;
    }
    this.renderer.updateFlowPulses(now * 0.001);
    this.renderer.render();
    if (!this.labelLayer.hidden) this.updateLabels();
    const mini = this.options.minimap;
    if (this.mapDirty && mini && mini.clientWidth) {
      drawMinimap(mini, this.scene.state, this.renderer, id => this.scene?.visuals.get(id));
      this.mapDirty = false;
    }
  };

  private readonly onPointerDown = (event: PointerEvent): void => {
    if (event.button !== 0 || !this.scene) return;
    try { this.canvas.setPointerCapture(event.pointerId); } catch { return; }
    if (this.pinch.down(event, this.renderer.zoom)) {
      this.drag = null;
      this.placement?.hover(null);
      return;
    }
    this.drag = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      centerX: this.renderer.center[0],
      centerY: this.renderer.center[1],
      moved: false,
    };
    this.canvas.style.cursor = 'grabbing';
  };

  private placementCell(event: PointerEvent): Cell | null {
    const scene = this.scene;
    if (!scene || scene.dimension !== 0 || scene.autoLayout) return null;
    const { clientX, clientY } = event;
    // During removal prefer the visible block over the ground cell behind it.
    const hit = this.placement?.remove && this.renderer.pickMachine(scene.state, clientX, clientY,
      n => scene.visuals.get(n.id) ?? null);
    const cell = hit || this.renderer.pickCell(clientX, clientY);
    return cell && { x: scene.origin.x + cell.x, z: scene.origin.z + cell.y };
  }

  private readonly onPointerLeave = (): void => { this.placement?.hover(null); };

  private readonly onPointerMove = (event: PointerEvent): void => {
    const pinch = this.pinch.move(event);
    if (pinch) {
      this.zoomBy(pinch.zoom / this.renderer.zoom, pinch.midX, pinch.midY);
      return;
    }
    if (!this.drag && this.placement && event.target === this.canvas) this.placement.hover(this.placementCell(event));
    if (!this.drag || event.pointerId !== this.drag.pointerId) return;
    const dx = event.clientX - this.drag.startX;
    const dy = event.clientY - this.drag.startY;
    if (Math.abs(dx) > 3 || Math.abs(dy) > 3) this.drag.moved = true;
    if (!this.drag.moved) return;
    const [worldDx, worldDy] = this.renderer.screenDeltaToWorld(dx, dy);
    this.mapDirty = true;
    this.renderer.center = [this.drag.centerX - worldDx, this.drag.centerY - worldDy];
    this.renderer.updateCamera();
  };

  private readonly onPointerUp = (event: PointerEvent): void => {
    if (this.pinch.up(event)) {
      this.canvas.style.cursor = this.placement ? 'crosshair' : 'grab';
      return;
    }
    if (!this.drag || event.pointerId !== this.drag.pointerId) return;
    const drag = this.drag;
    this.drag = null;
    this.canvas.style.cursor = this.placement ? 'crosshair' : 'grab';
    try {
      this.canvas.releasePointerCapture(event.pointerId);
    } catch (ignored) {}
    if (drag.moved || !this.scene || event.type !== 'pointerup') return;
    if (this.placement) {
      const cell = this.placementCell(event);
      if (cell) this.placement.pick(cell);
      return;
    }
    const hit = this.renderer.pickMachine(
      this.scene.state,
      event.clientX,
      event.clientY,
      node => this.scene?.visuals.get(node.id) ?? null,
    );
    if (hit) this.selectFromScene(hit.id);
  };

  private readonly onKeyDown = (event: KeyboardEvent): void => {
    if (!this.scene || event.altKey || event.ctrlKey || event.metaKey || event.isComposing) return;
    const dx = event.key === 'ArrowLeft' ? -48 : event.key === 'ArrowRight' ? 48 : 0;
    const dy = event.key === 'ArrowUp' ? -48 : event.key === 'ArrowDown' ? 48 : 0;
    if (!dx && !dy && event.key !== 'Home') return;
    event.preventDefault();
    if (event.key === 'Home') return this.recenter();
    const [x, y] = this.renderer.screenDeltaToWorld(dx, dy);
    this.renderer.center[0] += x;
    this.renderer.center[1] += y;
    this.renderer.updateCamera();
    this.mapDirty = true;
  };

  private readonly onWheel = (event: WheelEvent): void => {
    if (!this.scene) return;
    event.preventDefault();
    const factor = wheelScale(event.deltaY);
    this.zoomBy(factor, event.clientX, event.clientY);
  };

  private readonly onDoubleClick = (event: MouseEvent): void => {
    if (!this.scene || this.placement) return;
    const hit = this.renderer.pickMachine(
      this.scene.state,
      event.clientX,
      event.clientY,
      node => this.scene?.visuals.get(node.id) ?? null,
    );
    if (!hit || !this.scene.visuals.has(hit.id)) return;
    this.selectFromScene(hit.id);
    this.focusSelected();
  };

  private readonly onContextMenu = (event: Event): void => {
    event.preventDefault();
    this.placement?.rotate();
  };

  private readonly onWindowResize = (): void => {
    this.resize();
  };
}

export async function mountTerminal3D(
  canvas: HTMLCanvasElement,
  labelLayer: HTMLElement,
  options: Terminal3DMountOptions = {},
): Promise<Terminal3DHandle> {
  const atlas = await loadAtlas();
  if (!canvas.isConnected) throw new Error('3D canvas is not attached');
  return new Terminal3DController(canvas, labelLayer, atlas, options);
}
