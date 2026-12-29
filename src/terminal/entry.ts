import type { GtnhSnapshot } from './adapter';
import type { Terminal3DHandle, Terminal3DMountOptions } from './terminal3d';
import { mountTerminal3D } from './terminal3d';

export interface GtnhTerminal3DGlobal {
  mount(
    canvas: HTMLCanvasElement,
    labelLayer: HTMLElement,
    options?: Terminal3DMountOptions,
  ): Promise<Terminal3DHandle>;
}

declare global {
  interface Window {
    GTNH3D?: GtnhTerminal3DGlobal;
  }
}

if (typeof window !== 'undefined') {
  window.GTNH3D = { mount: mountTerminal3D };
}

export type { GtnhSnapshot, Terminal3DHandle, Terminal3DMountOptions };
