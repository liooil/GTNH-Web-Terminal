import { crc32, deflateSync } from 'node:zlib';

// Synthetic RGBA stripes. Never extract textures from a mod or a client.
function png(w, h, seed) {
  const chunk = (type, bytes) => {
    const out = Buffer.alloc(12 + bytes.length);
    out.writeUInt32BE(bytes.length); out.write(type, 4); bytes.copy(out, 8);
    out.writeUInt32BE(crc32(out.subarray(4, -4)), out.length - 4);
    return out;
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(w); header.writeUInt32BE(h, 4); header[8] = 8; header[9] = 6;
  const pixels = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const i = y * (w * 4 + 1) + 1 + 4 * x;
    pixels.set([seed * 7, x * 13, y * 17, x + y === 0 ? 0 : 255], i);
  }
  return Buffer.concat([Buffer.from([137,80,78,71,13,10,26,10]),chunk('IHDR',header),
    chunk('IDAT',deflateSync(pixels)),chunk('IEND',Buffer.alloc(0))]);
}

export function vanillaMaterials() {
  const files = new Map();
  const blocks = 'dirt planks_oak cobblestone glass glowstone crafting_table_top crafting_table_side crafting_table_front furnace_top furnace_side furnace_front_off furnace_front_on cauldron_top cauldron_side cauldron_inner cauldron_bottom grass_top grass_side grass_side_overlay torch_on';
  for (const name of blocks.split(' ')) files.set('minecraft/textures/blocks/' + name + '.png', png(16,16,files.size));
  for (const name of ['normal','trapped','normal_double','trapped_double']) {
    files.set('minecraft/textures/entity/chest/' + name + '.png',png(name.endsWith('_double') ? 128 : 64,64,files.size));
  }
  return files;
}
