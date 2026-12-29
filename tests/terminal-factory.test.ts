import { describe, expect, it, vi } from 'vitest';
import { drawMinimap, FactoryPinch, mapBounds, panMinimap, wheelScale, zoomAt } from '../src/render/factory-view';
import type { Renderer } from '../src/render/renderer';

describe('shared GTIdle factory controls', () => {
  it('keeps an anchored world point stationary across zoom and clamps the camera', () => {
    const camera = {
      zoom:1, center:[0,0], resize:vi.fn(), updateCamera:vi.fn(),
      pickWorld(x: number, y: number) { return [this.center[0]+x/this.zoom, this.center[1]+y/this.zoom]; },
    };
    zoomAt(camera as unknown as Renderer, 20, 100, 80);
    expect(camera.zoom).toBe(2.5);
    expect(camera.pickWorld(100,80)).toEqual([100,80]);
    zoomAt(camera as unknown as Renderer, 0.01);
    expect(camera.zoom).toBe(0.2);
    expect(wheelScale(-100)).toBe(1.15);
    expect(wheelScale(100) * wheelScale(-100)).toBeCloseTo(1);
    expect(wheelScale(10)).toBeGreaterThan(wheelScale(100));
  });

  it('zooms around two fingers without treating the release as a machine or placement click', () => {
    const pinch = new FactoryPinch();
    const a = {pointerId:1,clientX:10,clientY:20};
    const b = {pointerId:2,clientX:30,clientY:20};
    expect(pinch.down(a,0.5)).toBe(false);
    expect(pinch.down(b,0.5)).toBe(true);
    expect(pinch.move({...b,clientX:50})).toEqual({zoom:1,midX:30,midY:20});
    expect(pinch.up(b)).toBe(true);
    expect(pinch.move(a)).toBeNull();
    pinch.up(a);
    expect(pinch.down(b,1)).toBe(false);
  });

  it('uses the same bounds to draw machines and to pan to a map position', () => {
    const chunks = ['-1,0','0,0'];
    expect(mapBounds(chunks)).toEqual({x0:-20,y0:-4,span:40});
    const camera = {center:[0,0],zoom:1,selectedIds:new Set(),updateCamera:vi.fn()};
    const ctx = {fillRect:vi.fn(),strokeRect:vi.fn()};
    const canvas = {width:160,height:160,getContext:() => ctx,
      getBoundingClientRect:() => ({left:10,top:20,width:80,height:80})} as unknown as HTMLCanvasElement;
    drawMinimap(canvas, {chunks,nodes:[{id:'furnace',type:'furnace',x:-8,y:6,rot:0,status:'idle',progress:0}],wires:[]},
      camera as unknown as Renderer, () => ({w:1,d:2}));
    expect(ctx.fillRect).toHaveBeenLastCalledWith(48,40,4,8);
    panMinimap(canvas,chunks,camera as unknown as Renderer,{clientX:34,clientY:40});
    expect(camera.center).toEqual([-8,6]);
    expect(camera.updateCamera).toHaveBeenCalledOnce();
  });
});
