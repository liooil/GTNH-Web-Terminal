export const TILE = 16;
export const COLS = 32;

type Ctx = CanvasRenderingContext2D;

/**
 * 轻量级 WebGL2 像素图集管理器：
 * - 支持从 @resource / CDN URL 加载预烘焙 PNG 图集（fromHosted）；
 * - 保留剩余空槽，支持运行期动态写入新瓦片（putTile / alias），供未知新机器自动兜底。
 */
export class Atlas {
  readonly canvas: HTMLCanvasElement;
  size: number;
  tileSize = TILE;
  cols = COLS;
  readonly ctx: Ctx;
  private uv = new Map<string, [number, number, number, number]>();
  private slot = 0;

  private constructor() {
    this.canvas = document.createElement('canvas');
    this.canvas.width = TILE * COLS;
    this.canvas.height = TILE * COLS;
    const ctx = this.canvas.getContext('2d')!;
    ctx.imageSmoothingEnabled = false;
    this.ctx = ctx;
    this.size = TILE * COLS;
  }

  /** 创建空白动态图集 */
  static createDynamic(tileSize = 16, cols = 32): Atlas {
    const atlas = new Atlas();
    atlas.tileSize = tileSize;
    atlas.cols = cols;
    atlas.size = tileSize * cols;
    atlas.canvas.width = atlas.size;
    atlas.canvas.height = atlas.size;
    atlas.ctx.imageSmoothingEnabled = false;
    return atlas;
  }

  /** 从托管/缓存 URL 加载预烘焙图集，并保留空槽供运行期动态追加瓦片 */
  static async fromHosted(
    url: string,
    meta: { size: number; tileSize: number; cols: number; usedSlots: number; uv: Record<string, [number, number, number, number]> },
  ): Promise<{ atlas: Atlas; loaded: boolean }> {
    const atlas = new Atlas();
    atlas.tileSize = meta.tileSize;
    atlas.cols = meta.cols;
    atlas.size = meta.size;
    atlas.canvas.width = meta.size;
    atlas.canvas.height = meta.size;
    atlas.ctx.imageSmoothingEnabled = false;
    const img = await atlas.loadImage(url);
    let loaded = false;
    if (img) {
      atlas.ctx.clearRect(0, 0, meta.size, meta.size);
      atlas.ctx.drawImage(img, 0, 0, meta.size, meta.size);
      loaded = true;
    }
    for (const [k, v] of Object.entries(meta.uv)) {
      atlas.uv.set(k, v);
    }
    atlas.slot = meta.usedSlots;
    return { atlas, loaded };
  }

  private loadImage(url: string): Promise<HTMLImageElement | null> {
    return new Promise(resolve => {
      const img = new Image();
      if (!url.startsWith('data:') && !url.startsWith('blob:')) {
        img.crossOrigin = 'anonymous';
      }
      img.onload = () => resolve(img);
      img.onerror = () => resolve(null);
      img.src = url;
    });
  }

  /** 向图集空槽写入一个瓦片（默认内缩 0.5px，原版像素用接近完整的范围） */
  putTile(key: string, draw: (ctx: Ctx, tileSize: number) => void, inset = 0.5): [number, number, number, number] {
    const existing = this.uv.get(key);
    if (existing) return existing;
    if (this.slot >= this.cols * this.cols) {
      return this.uv.get('__white') ?? [0, 0, 0.03, 0.03];
    }
    const T = this.tileSize;
    const col = this.slot % this.cols;
    const row = Math.floor(this.slot / this.cols);
    this.ctx.save();
    this.ctx.translate(col * T, row * T);
    this.ctx.clearRect(0, 0, T, T);
    this.ctx.imageSmoothingEnabled = false;
    draw(this.ctx, T);
    this.ctx.restore();
    const S = this.size;
    const rectUV: [number, number, number, number] = [
      (col * T + inset) / S,
      (row * T + inset) / S,
      ((col + 1) * T - inset) / S,
      ((row + 1) * T - inset) / S,
    ];
    this.uv.set(key, rectUV);
    this.slot++;
    return rectUV;
  }

  /** Pack one row of native entity sheets without resampling or splitting a face across tiles. */
  putSheets(sheets: [string, HTMLImageElement | HTMLCanvasElement][]): void {
    const y = Math.ceil(this.slot / this.cols) * this.tileSize;
    let x = 0, bottom = y;
    for (const [key, image] of sheets) {
      const width = 'naturalWidth' in image ? image.naturalWidth : image.width;
      const height = 'naturalHeight' in image ? image.naturalHeight : image.height;
      const right = x + width, end = y + height;
      if (this.has(key) || right > this.size || end > this.size) throw new Error('Atlas cannot fit ' + key);
      this.ctx.clearRect(x, y, width, height);
      this.ctx.drawImage(image, x, y);
      this.uv.set(key, [x / this.size, y / this.size, right / this.size, end / this.size]);
      x = right;
      bottom = Math.max(bottom, end);
    }
    this.slot = Math.ceil(bottom / this.tileSize) * this.cols;
  }

  /** Pixel coordinates relative to an unscaled sheet. Keep nearest samples inside the face. */
  regionOf(key: string, x: number, y: number, w: number, h: number): [number, number, number, number] {
    const rect = this.uv.get(key), s = this.size;
    if (!rect || x < 0 || y < 0 || w < 1 || h < 1 ||
        x + w > (rect[2] - rect[0]) * s || y + h > (rect[3] - rect[1]) * s) {
      throw new Error('Invalid atlas region for ' + key);
    }
    return [rect[0] + (x + 0.01) / s, rect[1] + (y + 0.01) / s,
      rect[0] + (x + w - 0.01) / s, rect[1] + (y + h - 0.01) / s];
  }

  alias(key: string, targetKey: string): void {
    const uv = this.uv.get(targetKey);
    if (uv) this.uv.set(key, uv);
  }

  uvOf(key: string): [number, number, number, number] {
    return this.uv.get(key) ?? this.uv.get('__white') ?? [0, 0, 0.03125, 0.03125];
  }

  has(key: string): boolean {
    return this.uv.has(key);
  }
}
