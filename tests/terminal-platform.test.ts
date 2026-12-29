import { describe, expect, it } from 'vitest';
import { Renderer } from '../src/render/renderer';
import { buildTerminalScene, terminalDimensions, type GtnhNode, type GtnhPlatform } from '../src/terminal/adapter';

const grid = (axis: number[]) => axis.flatMap(x => axis.map(z => ({ x, z })));
const open: GtnhPlatform = {
  dim: 0, cx: -2, cz: -1, floor: 'grass', roof: false, lighting: 'torch', torches: grid([3, 8, 12]),
};
const lit: GtnhPlatform = {
  ...open, cx: -1, floor: 'cobblestone', roof: true, lighting: 'glowstone', torches: [],
};

describe('GTNH terminal platform snapshots', () => {
  it('frames complete, empty platforms without manufacturing selectable nodes', () => {
    const snapshot = { platforms: [lit, open, { ...open, dim: 7 }] };
    expect(terminalDimensions(snapshot)).toEqual([0, 7]);
    const scene = buildTerminalScene(snapshot, 0)!;
    expect(scene.state.chunks.sort()).toEqual(['0,0', '1,0']);
    expect(scene.bounds).toEqual({ minX: 0, minY: 0, maxX: 32, maxY: 16 });
    expect(scene.state.nodes).toEqual([]);
    expect(scene.visuals.size).toBe(0);
    expect(scene.state.platforms?.get('0,0')?.torches).toEqual(open.torches);
    expect(scene.state.platforms?.get('1,0')?.lighting).toBe('glowstone');
    expect(buildTerminalScene(snapshot, 3)).toBeNull();
  });

  it('preserves negative world offsets and both inventories when rebasing a double chest', () => {
    const chest = (id: string, x: number): GtnhNode => ({
      id, x, y: 200, z: -4, dim: 0, label: 'Chest', kind: 'container',
    });
    const nodes = [chest('a', -12), chest('b', -11)];
    const scene = buildTerminalScene({ platforms: [open, lit], nodes }, 0)!;
    expect(scene.state.nodes).toMatchObject([{ id: 'a', x: 20, y: 12 }]);
    expect(scene.chestAnchor.get('b')).toBe('a');
    expect(scene.nodesById.get('b')).toBe(nodes[1]);
    expect(scene.visuals.get('a')).toMatchObject({ w: 2, d: 1 });
    expect(buildTerminalScene({ nodes }, 0)?.state.platforms).toBeUndefined();
    expect(buildTerminalScene({ nodes: [] }, 0)).toBeNull();
  });

  it('keeps widely separated platform nodes in their own local cells', () => {
    const nodes = [-30, 70].map(x => ({
      id: String(x), x, z: -14, y: 200, dim: 0, kind: 'machine', label: 'Macerator',
    }));
    const scene = buildTerminalScene({ platforms: [open, { ...lit, cx: 4 }], nodes }, 0)!;
    expect(scene.autoLayout).toBe(false);
    expect(scene.state.nodes).toMatchObject([{ x: 2, y: 2 }, { x: 102, y: 2 }]);
    expect(scene.state.chunks).toEqual(['0,0', '6,0']);
  });
});

// Capture the actual static mesh before WebGL upload. A quad has six vertices of nine floats.
function rendererFixture() {
  const tiles = ['__white', 'platform:grass', 'platform:grass_side', 'platform:dirt', 'platform:planks', 'platform:cobblestone', 'platform:glass'];
  const renderer = Object.assign(Object.create(Renderer.prototype), {
    dimBiome: 'overworld', theme: 'classic', worldAnchors: [], selectedIds: new Set(), zones: [],
    atlas: { uvOf: (key: string) => [tiles.indexOf(key), 0, 1, 1] },
    upload: (_old: unknown, data: number[]) => {
      const quads = [];
      for (let i = 0; i < data.length; i += 6 * 9) {
        const [x, y, z, u] = data.slice(i, i + 4);
        // Count top faces only; side faces share the height of the block below.
        if (z !== data[i + 2 * 9 + 2]) continue;
        const width = data[i + 9] - x;
        if (z === 5 && width < 1) continue; // exclude the small bright pixels on each lamp
        quads.push({ x: Math.floor(x), z: Math.floor(y), height: +z.toFixed(2), tile: tiles[u] });
      }
      return quads;
    },
  });
  type Quad = { x: number; z: number; height: number; tile: string };
  return (...platforms: GtnhPlatform[]) => {
    const state = buildTerminalScene({ platforms }, 0)!.state;
    (renderer as Renderer).buildScene(state, {}, new Set(), () => null);
    const at = (buffer: Quad[], height: number) => buffer.filter(q => q.height === height);
    return {
      floor: at(renderer.fencesBuf, 0).filter(q => q.tile.startsWith('platform:')),
      posts: at(renderer.fencesBuf, 0.68),
      postTorches: at(renderer.fencesBuf, 1.24),
      groundTorches: at(renderer.fencesBuf, 0.56),
      glass: renderer.roofBuf as Quad[],
      lamps: at(renderer.glowstoneBuf, 5),
    };
  };
}

describe('platform meshes', () => {
  it('keeps independent fences, eight perimeter torches and nine local torches on each open floor', () => {
    const mesh = rendererFixture()(open, { ...open, cx: -1 });
    expect(mesh.floor).toHaveLength(512);
    expect(mesh.floor[0].tile).toBe('platform:grass');
    expect(mesh.posts).toHaveLength(120);
    expect(mesh.postTorches).toHaveLength(16);
    expect(mesh.groundTorches).toMatchObject([...open.torches, ...open.torches.map(t => ({ x: 16 + t.x, z: t.z }))]);
    expect(mesh.glass).toHaveLength(0);
    expect(mesh.lamps).toHaveLength(0);
  });

  it('preserves dirt and mixed live grass cells when a snapshot changes in place', () => {
    const build = rendererFixture();
    expect(build({...open, floor:'dirt'}).floor.every(q => q.tile === 'platform:dirt')).toBe(true);
    const mixed = build({...open, floor:'dirt', grassCells:[0, 19, 255]});
    expect(mixed.floor).toHaveLength(256);
    expect(mixed.floor.filter(q => q.tile === 'platform:grass')).toMatchObject([
      {x:0,z:0}, {x:3,z:1}, {x:15,z:15},
    ]);
    expect(build(open).floor.every(q => q.tile === 'platform:grass')).toBe(true);
  });

  it('invalidates cached meshes on style or local torch changes without changing chunk keys', () => {
    const build = rendererFixture();
    const glass = build({ ...open, floor: 'planks', roof: true });
    expect(glass.floor[0].tile).toBe('platform:planks');
    expect(glass.glass).toHaveLength(256);
    expect(glass.lamps).toHaveLength(0);
    expect(glass.groundTorches).toHaveLength(9);
    const glow = build({ ...lit, cx: open.cx });
    expect(glow.floor[0].tile).toBe('platform:cobblestone');
    expect(glow.glass).toHaveLength(240);
    expect(glow.groundTorches).toHaveLength(0);
    expect(glow.postTorches).toHaveLength(8);
    expect(glow.lamps).toHaveLength(16);
    const cells = new Set(glow.lamps.map(t => `${t.x},${t.z}`));
    expect(cells).toEqual(new Set(grid([3, 6, 9, 12]).map(t => `${t.x},${t.z}`)));
    expect(glow.glass.some(t => cells.has(`${t.x},${t.z}`))).toBe(false);
    expect(build(open).glass).toHaveLength(0);
    expect(build({ ...open, torches: [{ x: 5, z: 7 }] }).groundTorches).toMatchObject([{ x: 5, z: 7 }]);
  });
});
