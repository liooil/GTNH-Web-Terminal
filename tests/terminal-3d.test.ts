import { describe, expect, it } from 'vitest';
import { buildTerminalScene, terminalDimensions, visualSpecForNode, type GtnhNode, type GtnhSnapshot } from '../src/terminal/adapter';
import { GTIDLE_SPECS } from '../src/gtidle/catalog';

function machine(overrides: Partial<GtnhNode> = {}): GtnhNode {
  return {
    id: 'block:0:68:200:-35',
    kind: 'machine',
    label: 'Basic Macerator',
    dim: 0,
    x: 68,
    y: 200,
    z: -35,
    active: true,
    working: true,
    progress: 19,
    progressMax: 400,
    energy: {
      stored: 1500,
      capacity: 2048,
      inputVoltage: 32,
      inputAmperage: 1,
      outputVoltage: 0,
      outputAmperage: 1,
    },
    recipeMap: 'gt.recipe.macerator',
    ...overrides,
  };
}

function chest(): GtnhNode {
  return {
    id: 'block:0:69:200:-35',
    kind: 'container',
    label: 'Chest',
    dim: 0,
    x: 69,
    y: 200,
    z: -35,
    slots: [{ index: 0, role: 'storage', item: 'minecraft:log', meta: 0, count: 2, label: 'Oak Wood' }],
  };
}

function snapshot(nodes: GtnhNode[]): GtnhSnapshot {
  return { schemaVersion: 1, revision: 7, ready: true, nodes, edges: [] };
}

describe('GTNH live snapshot → gtidle-3d terminal scene', () => {
  it('maps the fixture machine and chest with existing LV macerator art and chunk-local adjacency', () => {
    const scene = buildTerminalScene(snapshot([machine(), chest()]), 0)!;
    expect(scene).not.toBeNull();
    expect(scene.autoLayout).toBe(false);
    expect(scene.state.nodes.map(n => [n.id, n.x, n.y])).toEqual([
      ['block:0:68:200:-35', 4, 13],
      ['block:0:69:200:-35', 5, 13],
    ]);
    expect(scene.state.chunks).toEqual(['0,0']);
    expect(scene.specs.get('block:0:68:200:-35')).toBe(GTIDLE_SPECS.lvMacerator);
    expect(scene.specs.get('block:0:69:200:-35')).toBe(GTIDLE_SPECS.chest);

    const running = scene.state.nodes[0];
    expect(running.status).toBe('running');
    expect(running.progress).toBeCloseTo(19 / 400);
    const visual = scene.visuals.get(running.id)!;
    expect(visual.tileKey).toBe('lv_macerator');
    expect(visual.topMeter?.ratio).toBeCloseTo(1500 / 2048);
    expect(scene.visuals.get('block:0:69:200:-35')?.isChest).toBe(true);
  });

  it('keeps dimensions separate and reports only dimensions with nodes', () => {
    const other = machine({ id: 'block:1:5:64:9', dim: 1, label: 'Macerator', active: false, working: false });
    const s = snapshot([machine(), chest(), other]);
    expect(terminalDimensions(s)).toEqual([0, 1]);
    expect(buildTerminalScene(s, 0)!.state.nodes.map(n => n.id)).not.toContain(other.id);
    expect(buildTerminalScene(s, 1)!.state.nodes.map(n => n.id)).toEqual([other.id]);
    expect(buildTerminalScene(s, 0)!.state.nodes[0].status).toBe('running');
    expect(buildTerminalScene(s, 1)!.state.nodes[0].status).toBe('off');
    expect(buildTerminalScene(s, 99)).toBeNull();
  });

  it('falls back to a compact auto-layout for sparse/duplicated world coordinates without overlap', () => {
    const far = [
      machine({ id: 'a', x: 0, z: 0 }),
      machine({ id: 'b', x: 5000, z: 5000 }),
      machine({ id: 'c', x: 7000, z: 5000 }),
    ];
    const scene = buildTerminalScene(snapshot(far), 0)!;
    expect(scene.autoLayout).toBe(true);
    expect(scene.state.nodes.map(n => [n.id, n.x, n.y])).toEqual([
      ['a', 0, 0],
      ['b', 3, 0],
      ['c', 0, 3],
    ]);
    expect(new Set(scene.state.nodes.map(n => n.x + ',' + n.y)).size).toBe(3);

    const dup = buildTerminalScene(snapshot([
      machine({ id: 'd1' }),
      machine({ id: 'd2', y: 201 }),
    ]), 0)!;
    expect(dup.autoLayout).toBe(true);
    expect(dup.state.nodes.map(n => n.x)).toEqual([0, 3]);
  });

  it('uses a plain casing fallback for an unknown basic machine, never a misleading known machine texture', () => {
    const unknown = machine({ label: 'Basic Mysterious Device', recipeMap: 'gt.recipe.mystery', energy: undefined });
    const spec = visualSpecForNode(unknown);
    expect(spec.tileKey).toBe('unknown_basic_machine');
    expect(spec.name).toBe('Basic Mysterious Device');
    const scene = buildTerminalScene(snapshot([unknown]), 0)!;
    expect(scene.visuals.get(unknown.id)?.tileKey).toBe('unknown_basic_machine');
  });
});