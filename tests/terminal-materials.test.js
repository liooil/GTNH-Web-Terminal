import { afterEach, describe, expect, it, vi } from 'vitest';
import { Atlas } from '../src/render/atlas';
import { addPlatformTiles } from '../src/render/platform';
import { Renderer } from '../src/render/renderer';
import { ATLAS_UV } from '../src/terminal/gtnh-atlas-uv';
import { localAtlas } from '../src/terminal/local-atlas';
import { vanillaMaterials } from '../scripts/terminal-artwork.mjs';

const textures = vanillaMaterials();
afterEach(() => vi.unstubAllGlobals());

// Read headers of synthetic PNGs. Record canvas writes by destination
// pixel so a painted tile, a wrong file, or an accidental rescale cannot pass.
async function load(fail = '', resize = '', layers = []) {
  const draws = new Map();
  vi.stubGlobal('Image', class {
    async decode() {
      const prefix = '/api/v1/artwork/texture?path=';
      if (!this.src.startsWith(prefix) || this.src.endsWith(fail || '!')) throw new Error(this.src);
      this.path = this.src.slice(prefix.length);
      if (this.path.startsWith('gregtech/')) {
        this.naturalWidth = 16; this.naturalHeight = 64; return;
      }
      const png = textures.get(this.path);
      expect(png.toString('ascii', 1, 4)).toBe('PNG');
      this.naturalWidth = resize && this.src.endsWith(resize) ? 16 : png.readUInt32BE(16);
      this.naturalHeight = png.readUInt32BE(20);
    }
  });
  vi.stubGlobal('document', { createElement() {
    let x = 0, y = 0;
    const ctx = {
      save() {}, restore() { x = y = 0; }, clearRect() {}, fillRect() {},
      translate(dx, dy) { x = dx; y = dy; },
      drawImage(image, dx, dy, ...args) {
        if (image.path?.startsWith('gregtech/')) layers.push([x, y, image.path, dx, dy]);
        draws.set([dx + x, dy + y].join(), [image.path, ...args]);
      },
      getImageData: () => ({data: new Uint8ClampedArray(1024)}), putImageData() {},
    };
    return { getContext: () => ctx };
  }});
  const atlas = Atlas.createDynamic(ATLAS_UV.tileSize, ATLAS_UV.cols);
  atlas.slot = ATLAS_UV.usedSlots;
  atlas.uv = new Map(Object.entries(ATLAS_UV.uv));
  await addPlatformTiles(atlas);
  const source = key => draws.get(atlas.uvOf(key).slice(0, 2).map(n => Math.floor(n * atlas.size)).join());
  const renderer = Object.assign(Object.create(Renderer.prototype), {atlas, upload: (_, data) => data});
  return {atlas, source, renderer};
}

describe('Minecraft 1.7.10 terminal materials', () => {
  it('composites a casing and the requested active frame on the same machine slot', async () => {
    const layers = [];
    await load('', '', layers);
    const atlas = await localAtlas();
    const [x,y] = atlas.uvOf('m:steam_macerator:top:active:3').map(n => Math.floor(n * atlas.size));
    expect(layers.filter(v=>v[0] === x && v[1] === y)).toEqual([
      [x,y,'gregtech/textures/blocks/iconsets/MACHINE_BRONZE_TOP.png',0,0],
      [x,y,'gregtech/textures/blocks/basicmachines/macerator/OVERLAY_TOP_ACTIVE.png',0,48],
    ]);
  });

  it('preserves all 401 slots, animation frames and aliases without any image', async () => {
    await load('.png');
    const atlas = await localAtlas();
    expect(atlas.slot).toBe(401);
    for (const [name, rect] of Object.entries(ATLAS_UV.uv)) {
      expect(atlas.has(name), name).toBe(true);
      expect(atlas.uvOf(name).map(n => +n.toFixed(6)), name).toEqual(rect);
    }
    await addPlatformTiles(atlas);
    expect(atlas.has('chest:normal_double')).toBe(true);
  });

  it('copies native building faces at 1:1 and swaps only the burning front', async () => {
    const {renderer, source} = await load();
    const faces = (type, active) => Object.values(renderer.tilesFor(type, active)).map(k => source(k));
    const png = name => ['minecraft/textures/blocks/' + name + '.png'];
    expect(faces('mc_bench')).toEqual(['crafting_table_top','crafting_table_side','crafting_table_front'].map(png));
    for (const on of [false, true]) expect(faces('stone_furnace', on)).toEqual(
      ['furnace_top','furnace_side','furnace_front_' + (on ? 'on' : 'off')].map(png));
    for (const face of ['top','side','inner','bottom']) expect(source('m:mc_cauldron:' + face)).toEqual(png('cauldron_' + face));
    for (const key of ['planks','cobblestone','glass','dirt','glowstone']) {
      expect(source('platform:' + key)).toEqual(png(key === 'planks' ? 'planks_oak' : key));
    }
  });

  it('replaces missing, undecodable and wrong-size sheets independently', async () => {
    const bad = await load('crafting_table_front.png');
    expect(bad.source('m:mc_bench:front')).toEqual([undefined]);
    expect(bad.source('m:mc_bench:side')).toEqual(['minecraft/textures/blocks/crafting_table_side.png']);
    for (const result of [await load('trapped.png'), await load('', 'normal_double.png'), await load('.png')]) {
      expect(result.atlas.has('chest:trapped')).toBe(true);
      expect(result.atlas.regionOf('chest:normal_double', 100, 1, 4, 4)).toHaveLength(4);
    }
  });

  it('maps visible east/south fronts and hides north/west fronts on rotation', async () => {
    const {renderer, atlas} = await load();
    for (const tileKey of ['mc_bench','stone_furnace']) for (const rot of [0,1,2,3]) {
      const visual = {tileKey, w:1, d:1, h:1};
      renderer.setBlueprint([{x:0,y:0,visual}],rot,'plan');
      for (const [quad, facing] of [[1,1],[2,0]]) {
        const uv = atlas.uvOf('m:' + tileKey + (rot === facing ? ':front' : ':side'));
        expect(renderer.blueprintBuf.slice(54 * quad + 3, 54 * quad + 5)).toEqual([uv[0],uv[3]]);
      }
    }
  });

  it('samples native lid, body and single latch on both axes and keeps rear latches hidden', async () => {
    const {renderer, atlas, source} = await load();
    const sample = vi.spyOn(atlas, 'regionOf');
    for (const woodenChest of ['normal', 'trapped']) for (const latch of [0,1,2,3]) for (const large of [false,true]) {
      const name = woodenChest + (large ? '_double' : '');
      const key = 'chest:' + name;
      expect(source(key)).toEqual(['minecraft/textures/entity/chest/' + name + '.png']);
      const w = large && latch % 2 === 0 ? 2 : 1, d = large && latch % 2 === 1 ? 2 : 1;
      const width = large ? 30 : 14;
      const visual = {tileKey:'chest', w, d, h:14/16, woodenChest, latch};
      sample.mockClear();
      renderer.setBlueprint([{x:0,y:0,visual}],latch,'plan');
      expect(sample).toHaveBeenCalledWith(key,14,0,width,14);
      const offset = latch < 2 ? 14 : 28 + width;
      expect(sample).toHaveBeenCalledWith(key,offset,34,width,9);
      expect(sample).toHaveBeenCalledWith(key,offset,14,width,5);
      expect(sample.mock.calls.filter(c => c[2] === 1 && c[3] === 2)).toEqual(latch < 2 ? [[key,1,1,2,4]] : []);
      const mesh = renderer.blueprintBuf.slice(0, -81); // exclude placement cap and arrow
      expect(mesh.length).toBe(54 * (latch < 2 ? 8 : 5));
      for (let i = 0; i < mesh.length; i += 9) {
        expect(mesh[i] >= 0 && mesh[i] <= w && mesh[i+1] >= 0 && mesh[i+1] <= d).toBe(true);
        expect(mesh.slice(i+5,i+8)).toEqual([1,1,1]);
      }
    }
  });
});
