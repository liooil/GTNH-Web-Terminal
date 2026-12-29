import { Atlas } from '../render/atlas';
import { ATLAS_UV } from './gtnh-atlas-uv';

// Layer names only. Slot order and aliases are owned by the fixed WT UV layout.
const casings: Record<string, string[]> = {
  ulv: ['MACHINE_ULV_SIDE', 'MACHINE_ULV_TOP'],
  bronze: ['MACHINE_BRONZE_SIDE', 'MACHINE_BRONZE_TOP'],
  bronze_bricks: ['MACHINE_BRONZEBRICKS_SIDE', 'MACHINE_BRONZEBRICKS_TOP'],
  steel: ['MACHINE_STEEL_SIDE', 'MACHINE_STEEL_TOP'],
  lv: ['MACHINE_LV_SIDE', 'MACHINE_LV_TOP'],
  mv: ['MACHINE_MV_SIDE', 'MACHINE_MV_TOP'],
  hv: ['MACHINE_HV_SIDE', 'MACHINE_HV_TOP'],
  solid_steel: ['MACHINE_CASING_SOLID_STEEL', 'MACHINE_CASING_SOLID_STEEL'],
  tank: ['MACHINE_CASING_TANK', 'MACHINE_CASING_TANK'],
  plascrete: ['BLOCK_PLASCRETE', 'BLOCK_PLASCRETE'],
  bronze_plated: ['MACHINE_BRONZEPLATEDBRICKS', 'MACHINE_BRONZEPLATEDBRICKS'],
};
const machines: Record<string, string[]> = {
  steam_furnace: ['electric_furnace', 'bronze'],
  steam_macerator: ['macerator', 'bronze'],
  steam_compressor: ['compressor', 'bronze'],
  steam_alloy_furnace: ['alloy_smelter', 'bronze'],
  rubber_extractor: ['extractor', 'bronze'],
  miner: ['miner', 'bronze'],
  lv_macerator: ['macerator', 'lv'],
  lv_alloy_furnace: ['alloy_smelter', 'lv'],
  lv_bender: ['bender', 'lv'],
  lv_wiremill: ['wiremill', 'lv'],
  lv_assembler: ['assembler', 'lv'],
  lv_miner: ['miner', 'lv'],
  water_pump: ['pump', 'bronze'],
  gt_centrifuge_lv: ['centrifuge', 'lv'],
  gt_centrifuge_mv: ['centrifuge', 'mv'],
  gt_electrolyzer_lv: ['electrolyzer', 'lv'],
  gt_electrolyzer_mv: ['electrolyzer', 'mv'],
  gt_chemical_reactor_lv: ['chemical_reactor', 'lv'],
  gt_chemical_reactor_mv: ['chemical_reactor', 'mv'],
  gt_fluid_extractor_lv: ['fluid_extractor', 'lv'],
  gt_brewery_lv: ['fermenter', 'lv'],
  gt_electric_furnace_lv: ['electric_furnace', 'lv'],
  gt_distillery_lv: ['distillery', 'lv'],
  gt_fluid_canner_lv: ['fluid_canner', 'lv'],
  gt_canner_lv: ['canner', 'lv'],
  gt_pump_lv: ['pump', 'lv'],
  gt_circuit_assembler_lv: ['circuitassembler', 'lv'],
  gt_polarizer_lv: ['polarizer', 'lv'],
  gt_extruder_mv: ['extruder', 'mv'],
  gt_lathe_lv: ['lathe', 'lv'],
  gt_ore_washer_lv: ['ore_washer', 'lv'],
  gt_forge_hammer_lv: ['hammer', 'lv'],
  gt_assembler_mv: ['assembler', 'mv'],
  gt_assembler_hv: ['assembler', 'hv'],
  gt_mixer_lv: ['mixer', 'lv'],
  gt_mixer_mv: ['mixer', 'mv'],
  gt_sifter_lv: ['sifter', 'lv'],
  gt_cutter_lv: ['cutter', 'lv'],
  gt_cutter_mv: ['cutter', 'mv'],
  gt_laser_engraver_lv: ['laser_engraver', 'lv'],
  gt_laser_engraver_mv: ['laser_engraver', 'mv'],
  gt_chemical_bath_mv: ['chemical_bath', 'mv'],
  gt_compressor_lv: ['compressor', 'lv'],
  gt_fluid_solidifier_lv: ['fluid_solidifier', 'lv'],
  gt_forming_press_lv: ['press', 'lv'],
};
// Casing, front, active front, top, active top.
const special: Record<string, string[]> = {
  steam_boiler: ['bronze_bricks', 'BOILER_FRONT', 'BOILER_FRONT_ACTIVE'],
  gt_hp_solar: ['steel', 'BOILER_FRONT', '', 'BOILER_SOLAR'],
  steam_turbine: ['lv', 'STEAM_TURBINE_SIDE', 'STEAM_TURBINE_SIDE_ACTIVE'],
  gt_steam_turbine_mv: ['mv', 'STEAM_TURBINE_SIDE', 'STEAM_TURBINE_SIDE_ACTIVE'],
  gt_gas_turbine_mv: ['mv', 'GAS_TURBINE_SIDE', 'GAS_TURBINE_SIDE_ACTIVE'],
  chest: ['lv', 'AUTOMATION_CHESTBUFFER'],
  battery_buffer: ['lv', 'OVERLAY_ENERGY_OUT_MULTI_4A_LV'],
  gt_battery_mv: ['mv', 'OVERLAY_ENERGY_OUT_MULTI_4A_MV'],
  gt_transformer_mvlv: ['mv', 'OVERLAY_ENERGY_IN_MV', '', 'OVERLAY_ENERGY_OUT_LV'],
  gt_tank: ['tank', 'MACHINE_CASING_TANK_8'],
  gt_drawer: ['ulv', 'AUTOMATION_SUPERBUFFER'],
};
for (const tier of ['lv', 'mv', 'hv']) {
  const top = 'DIESEL_GENERATOR_TOP';
  special['gt_diesel_' + tier] = [tier, top, top + '_ACTIVE', top, top + '_ACTIVE'];
}
// Body, controller base, overlay, active, coil.
const structures: Record<string, string[]> = {
  brick_blast_furnace: ['MACHINE_CASING_DENSEBRICKS', 'MACHINE_CASING_BRICKEDBLASTFURNACE_INACTIVE', '', 'MACHINE_CASING_BRICKEDBLASTFURNACE_ACTIVE'],
  coke_oven: ['COKE_OVEN_CASING', '', 'COKE_OVEN_OVERLAY_INACTIVE', 'COKE_OVEN_OVERLAY_ACTIVE'],
  gt_ebf: ['MACHINE_CASING_SOLID_STEEL', '', 'OVERLAY_FRONT_ELECTRIC_BLAST_FURNACE', 'OVERLAY_FRONT_ELECTRIC_BLAST_FURNACE_ACTIVE', 'MACHINE_COIL_KANTHAL'],
  gt_cleanroom: ['BLOCK_PLASCRETE', '', 'MACHINE_CASING_GRATE'],
  gt_steam_grinder: ['MACHINE_BRONZEPLATEDBRICKS', '', 'basicmachines/macerator/OVERLAY_FRONT', 'basicmachines/macerator/OVERLAY_FRONT_ACTIVE'],
  gt_rc_tank: ['MACHINE_CASING_TANK', '', 'MACHINE_CASING_TANK_10'],
};
const pipes: Record<string, string> = {item:'ITEM_PIPE_TIN', fluid:'PIPE_BRONZE', power:'CABLE'};

function layers(key: string): string[] {
  const [kind, id, face, active] = key.split(':');
  const top = face === 'top';
  if (kind === 'pipe') return ['MACHINE_CASING_' + pipes[id]];
  if (kind === 'casing') return [casings[id][+top]];
  if (kind === 'mb') {
    const [body, base, overlay, on, coil] = structures[id];
    if (face === 'coil') return [coil];
    if (face === 'body') return [body];
    return [base || body, active ? on : overlay].filter(Boolean);
  }
  if (kind !== 'm') return [];
  const custom = special[id];
  const [machine, casing] = machines[id] || ['', custom[0]];
  const base = casings[casing][+top];
  if (face === 'side') return [base];
  if (custom) return [base, custom[(top ? 3 : 1) + Number(!!active)]].filter(Boolean);
  const overlay = id === 'steam_furnace' && !top ? 'OVERLAY_FRONT_STEAM_FURNACE'
    : `basicmachines/${machine}/OVERLAY_${face.toUpperCase()}`;
  return [base, overlay + (active ? '_ACTIVE' : '')];
}

function paint(ctx: CanvasRenderingContext2D, key: string, frame: number) {
  const rect = (color: string, x: number, y: number, w: number, h: number) => {
    ctx.fillStyle = color; ctx.fillRect(x, y, w, h);
  };
  const active = key.includes('active');
  rect(key === '__white' ? '#fff' : key.includes('tank') ? '#2c3948' : '#344451', 0, 0, 16, 16);
  if (key === '__white') return;
  rect(/steam|bronze|brick/.test(key) ? '#a26b4c' : '#687e89', 1, 1, 14, 14);
  rect('#afc9cd', 2, 2, 12, 1);
  if (/front|ctrl|chimney|active/.test(key)) {
    rect('#233541', 3, 4, 10, 9);
    rect(active ? '#ffb54d' : '#7b9ba1', 4, 6, 8, 2);
    rect(active ? '#f57446' : '#456974', 4 + frame, 9, 5, 2);
  }
}

export async function localAtlas(): Promise<Atlas> {
  const atlas = Atlas.createDynamic(ATLAS_UV.tileSize, ATLAS_UV.cols);
  const keys = Object.keys(ATLAS_UV.uv).filter(k => !/^m:[^:]+:item$/.test(k));
  const recipes = keys.map(layers);
  const names = [...new Set(recipes.flat())];
  const images = new Map<string, HTMLImageElement>();
  let cursor = 0;
  async function load() {
    while (cursor < names.length) {
      const name = names[cursor++];
      const image = new Image();
      const path = (name.includes('/') ? name : 'iconsets/' + name) + '.png';
      image.src = '/api/v1/artwork/texture?path=gregtech/textures/blocks/' + path;
      try {
        await image.decode();
        const w = image.naturalWidth, h = image.naturalHeight;
        if (w > 0 && w <= 256 && h >= w && h % w === 0 && w * h <= 65536) images.set(name, image);
      } catch { /* A missing overlay must not shift any UV. */ }
    }
  }
  await Promise.all(Array.from({length: 6}, load));
  keys.forEach((key, i) => {
    const frame = Number(key.split(':')[4]) || 0;
    atlas.putTile(key, ctx => {
      const stack = recipes[i];
      if (!stack.length || !images.has(stack[0]) || key.includes('tank')) paint(ctx, key, frame);
      for (const [layer, name] of stack.entries()) {
        const image = images.get(name);
        if (!image) {
          if (layer && key.includes('active')) { ctx.fillStyle = '#ffbd56'; ctx.fillRect(4 + frame, 9, 5, 2); }
          continue;
        }
        const w = image.naturalWidth, y = layer ? frame % (image.naturalHeight / w) * w : 0;
        ctx.drawImage(image, 0, y, w, w, 0, 0, 16, 16);
      }
      if (key.startsWith('pipe:')) { ctx.fillStyle = '#ffffff38'; ctx.fillRect(0, 0, 16, 16); }
    });
  });
  for (const key of Object.keys(ATLAS_UV.uv)) {
    if (/^m:[^:]+:item$/.test(key)) atlas.alias(key, key.replace(/:item$/, ':front'));
  }
  return atlas;
}
