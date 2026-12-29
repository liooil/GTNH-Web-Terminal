import { describe, expect, it } from 'vitest';
import { GTIDLE_SPECS } from '../src/gtidle/catalog';
import { buildTerminalScene, visualSpecForNode, type GtnhNode } from '../src/terminal/adapter';

function chest(id: string, x: number, z: number, overrides: Partial<GtnhNode> = {}): GtnhNode {
  return {
    id, x, y: 64, z, dim: 0, label: '箱子', kind: 'container', containerType: 'chest',
    slots: [{ index: 26, role: 'storage', item: 'minecraft:log', meta: 0, count: 1, label: 'Oak' }],
    ...overrides,
  };
}

describe('Web Terminal wooden chest visuals', () => {
  it('opts a single chest into the inset wooden model only in the terminal', () => {
    const scene = buildTerminalScene({ nodes: [chest('a', 0, 0)] }, 0)!;
    expect(scene.visuals.get('a')).toMatchObject({ woodenChest: 'normal', w: 1, d: 1, h: 14 / 16, topMeter: null });
    expect(GTIDLE_SPECS.chest).not.toHaveProperty('woodenChest');
  });

  it.each([[1, 0, 2, 1, 0], [0, 1, 1, 2, 1]])(
    'joins adjacent blocks (%i, %i) across chunk boundaries without reindexing either inventory',
    (dx, dz, w, d, rot) => {
      const a = chest('a', -1, -1), b = chest('b', -1 + dx, -1 + dz);
      const scene = buildTerminalScene({ nodes: [b, a] }, 0)!;
      expect(scene.state.nodes).toMatchObject([{ id: 'a', x: 15, y: 15, rot }]);
      expect(scene.visuals.get('a')).toMatchObject({ woodenChest: 'normal', w, d });
      expect(scene.state.chunks).toHaveLength(2);
      expect(scene.chestAnchor.get('b')).toBe('a');
      for (const n of [a, b]) {
        expect(scene.nodesById.get(n.id)).toBe(n);
        expect(n.slots?.map(s => s.index)).toEqual([26]);
      }
    },
  );

  it('pairs in world space before auto-layout, keeping trapped and normal chests separate', () => {
    const scene = buildTerminalScene({ nodes: [
      chest('a', 0, 0), chest('b', 1, 0, { chestKind: 'trapped' }),
      chest('c', 1, 1, { chestKind: 'trapped' }), chest('d', 500, 0),
    ] }, 0)!;
    expect(scene.autoLayout).toBe(true);
    expect([...scene.chestAnchor]).toEqual([['c', 'b']]);
    expect(scene.visuals.get('b')).toMatchObject({ woodenChest: 'trapped', w: 1, d: 2 });
  });

  it('rejects ambiguous rows, stacked blocks, other dimensions and drawers', () => {
    const scene = buildTerminalScene({ nodes: [
      chest('a', 0, 0), chest('b', 1, 0), chest('c', 2, 0), chest('d', 0, 1, { y: 65 }),
      chest('e', 0, 2, { y: 65, dim: 1 }), chest('f', 0, 2, { y: 65, visualType: 'oakDrawer' }),
    ] }, 0)!;
    expect(scene.chestAnchor.size).toBe(0);
    expect(scene.visuals.get('f')?.woodenChest).toBeUndefined();
  });

  it('prefers explicit catalog keys for read-only machines and ignores inherited keys', () => {
    const n = chest('m', 1, 1, { kind: 'machine', readOnly: true, slots: [], label: 'Macerator', visualType: 'furnace' });
    const scene = buildTerminalScene({ nodes: [n] }, 0)!;
    expect(scene.specs.get('m')).toBe(GTIDLE_SPECS.furnace);
    expect(scene.state.nodes[0].status).toBe('idle');
    expect(visualSpecForNode({ ...n, visualType: 'constructor' })).toBe(GTIDLE_SPECS.lvMacerator);
  });
});
