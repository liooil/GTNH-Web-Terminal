import type { Atlas } from './atlas';

export interface PlatformStyle {
  /** Mixed grass/dirt only. Local indices use z * 16 + x. */
  grassCells?: number[];
  floor: 'grass' | 'dirt' | 'cobblestone' | 'planks';
  roof: boolean;
  lighting: 'torch' | 'glowstone';
  /** Local x/z cells, excluding the eight torches mounted on perimeter posts. */
  torches: { x: number; z: number }[];
}

const blocks: Record<string, string> = {
  'platform:dirt': 'dirt',
  'platform:planks': 'planks_oak',
  'platform:cobblestone': 'cobblestone',
  'platform:glass': 'glass',
  'platform:glowstone': 'glowstone',
  'm:mc_bench:top': 'crafting_table_top',
  'm:mc_bench:side': 'crafting_table_side',
  'm:mc_bench:front': 'crafting_table_front',
  'm:stone_furnace:top': 'furnace_top',
  'm:stone_furnace:side': 'furnace_side',
  'm:stone_furnace:front': 'furnace_front_off',
  'm:stone_furnace:front:active': 'furnace_front_on',
  'm:mc_cauldron:top': 'cauldron_top',
  'm:mc_cauldron:side': 'cauldron_side',
  'm:mc_cauldron:inner': 'cauldron_inner',
  'm:mc_cauldron:bottom': 'cauldron_bottom',
};
const chests = ['normal', 'trapped', 'normal_double', 'trapped_double'];

function pattern(name: string, width: number, height: number) {
  const canvas = document.createElement('canvas');
  canvas.width = width; canvas.height = height;
  const ctx = canvas.getContext('2d')!;
  const rect = (color: string, x: number, y: number, w: number, h: number) => {
    ctx.fillStyle = color; ctx.fillRect(x, y, w, h);
  };
  const tile = name.split('/').pop()!;
  if (height === 64) {
    rect('#965433', 0, 0, width, height);
    for (let x = 0; x < width; x += 6) rect('#c88044', x, 0, 4, height);
    for (const y of [0, 13, 17, 34, 41]) rect('#513934', 0, y, width, 2);
    rect(tile.startsWith('trapped') ? '#fd6650' : '#ffdc77', 1, 1, 2, 4);
  } else if (tile === 'grass_side_overlay') {
    rect('#cfd1c4', 0, 0, 16, 4);
  } else if (tile === 'glass') {
    for (const offset of [0, 15]) {
      rect('#acf3fa', offset, 0, 1, 16); rect('#acf3fa', 0, offset, 16, 1);
    }
    rect('#e7ffff', 4, 3, 1, 5);
  } else {
    const wood = /planks|crafting/.test(tile);
    const light = /torch|glowstone/.test(tile);
    rect(wood ? '#b47c4a' : light ? '#ffcf67' : tile === 'grass_top' ? '#cecece' :
      /dirt|grass/.test(tile) ? '#956143' : tile.startsWith('cauldron') ? '#475660' : '#849199', 0, 0, 16, 16);
    for (let i = 0; i < 16; i += 4) {
      rect('#0003', 0, i, 16, 1); rect('#fff4', (i * 3 + 2) % 13, i + 1, 3, 1);
      if (tile === 'crafting_table_top') rect('#0004', i, 0, 1, 16);
    }
    if (tile.includes('front') || tile === 'cauldron_inner') {
      rect('#27323b', 2, 3, 12, 10);
      rect(tile.endsWith('_on') ? '#ff982c' : '#60676c', 4, 7, 8, 4);
    }
    if (light) rect('#fff1aa', 7, 6, 2, 2);
  }
  return canvas;
}

async function texture(name: string, width = 16, height = 16) {
  const image = new Image();
  image.src = '/api/v1/artwork/texture?path=minecraft/textures/' + name + '.png';
  try {
    await image.decode();
    if (image.naturalWidth === width && image.naturalHeight === height) return image;
  } catch { /* use an independent tile, even if every request fails */ }
  return pattern(name, width, height);
}

// Fixed plains multiplier on the two vanilla grayscale masks. Preserve transparent pixels.
function grassTint(image: HTMLImageElement | HTMLCanvasElement): HTMLCanvasElement {
  const tile = document.createElement('canvas');
  tile.width = tile.height = 16;
  const ctx = tile.getContext('2d')!;
  ctx.drawImage(image, 0, 0);
  const pixels = ctx.getImageData(0, 0, 16, 16);
  const rgba = pixels.data;
  for (let i = 0; i < rgba.length; i += 4) {
    rgba[i] *= 145 / 255;
    rgba[i + 1] *= 189 / 255;
    rgba[i + 2] *= 89 / 255;
  }
  ctx.putImageData(pixels, 0, 0);
  return tile;
}

export async function addPlatformTiles(atlas: Atlas): Promise<void> {
  const names = [...Object.values(blocks), 'grass_top', 'grass_side', 'grass_side_overlay', 'torch_on'];
  const [images, sheets] = await Promise.all([
    Promise.all(names.map(name => texture('blocks/' + name))),
    Promise.all(chests.map(name => texture('entity/chest/' + name, name.endsWith('_double') ? 128 : 64, 64))),
  ]);
  const png = Object.fromEntries(names.map((name, i) => [name, images[i]]));
  const tile = (key: string, draw: (ctx: CanvasRenderingContext2D) => void) => {
    if (atlas.tileSize !== 16 || atlas.has(key)) throw new Error('原版材质图集冲突 ' + key);
    // A half-pixel inset would narrow the two-pixel rim past the inner cauldron walls.
    atlas.putTile(key, draw, 0.01);
    if (!atlas.has(key)) throw new Error('原版材质图集空间不足 ' + key);
  };
  for (const [key, name] of Object.entries(blocks)) tile(key, ctx => ctx.drawImage(png[name], 0, 0));
  tile('platform:grass', ctx => ctx.drawImage(grassTint(png.grass_top), 0, 0));
  tile('platform:grass_side', ctx => {
    ctx.drawImage(png.grass_side, 0, 0);
    ctx.drawImage(grassTint(png.grass_side_overlay), 0, 0);
  });
  // Only the central two columns of a standing torch are opaque.
  tile('platform:torch', ctx => ctx.drawImage(png.torch_on, 7, 6, 2, 10, 0, 0, 16, 16));
  tile('platform:torch_top', ctx => ctx.drawImage(png.torch_on, 7, 6, 2, 2, 0, 0, 16, 16));
  atlas.putSheets(chests.map((name, i) => ['chest:' + name, sheets[i]]));
}
