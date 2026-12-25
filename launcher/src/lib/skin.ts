// Draws Minecraft player skins on a 2D canvas: the whole figure, seen from any side. The figure is
// made of boxes, and without perspective every side of a box is a flat, slanted picture, which a 2D
// canvas can draw. So there is no WebGL, and nothing runs unless the picture changes.

type Vec = [number, number, number];

interface Box {
  /** Width, height and depth in skin pixels. */
  size: Vec;
  /** The figure stands on y = 0 and looks toward +z. Its right hand is at -x. */
  centre: Vec;
  /** Top-left corner of the unfolded box in the skin, and of its outer layer. */
  uv: [number, number];
  outer: [number, number] | null;
  /** How far the outer layer stands off. */
  gap: number;
  /** Arms and legs: height of the joint, and how far they swing forward (radians). */
  joint?: number;
  swing?: number;
  /** Old skins only have right limbs; the left ones are mirrored. */
  mirrored?: boolean;
}

/** One side of a box: where its picture is, and how that picture lies in space. */
interface Side {
  sx: number;
  sy: number;
  w: number;
  h: number;
  origin: Vec;
  right: Vec;
  down: Vec;
}

const SHADES = 24;
/** Where the game ignores transparency: the inner layer. x, y, width, height. */
const INNER = [
  [0, 0, 32, 16],
  [0, 16, 64, 16],
  [16, 48, 32, 16],
] as const;

/** How high the head begins. */
const NECK = 24;

function boxes(slim: boolean, old: boolean): Box[] {
  const arm = slim ? 3 : 4;
  const armX = 4 + arm / 2;
  const limb = (x: number, y: number, w: number, uv: Box['uv'], outer: Box['uv'], joint: number, swing: number) => ({
    size: [w, 12, 4] as Vec,
    centre: [x, y, 0] as Vec,
    uv,
    outer: old ? null : outer,
    gap: 0.25,
    joint,
    swing,
  });
  const left = { mirrored: old };
  return [
    { size: [8, 8, 8], centre: [0, 28, 0], uv: [0, 0], outer: [32, 0], gap: 0.5 },
    { size: [8, 12, 4], centre: [0, 18, 0], uv: [16, 16], outer: old ? null : [16, 32], gap: 0.25 },
    limb(-armX, 18, arm, [40, 16], [40, 32], 22, 0.2),
    { ...limb(armX, 18, arm, old ? [40, 16] : [32, 48], [48, 48], 22, -0.2), ...left },
    limb(-2, 6, 4, [0, 16], [0, 32], 12, -0.16),
    { ...limb(2, 6, 4, old ? [0, 16] : [16, 48], [0, 48], 12, 0.16), ...left },
  ];
}

function sides({ size: [w, h, d], mirrored }: Box, [u, v]: [number, number], gap: number): Side[] {
  const [x, y, z] = [w / 2 + gap, h / 2 + gap, d / 2 + gap];
  const list: Side[] = [
    { sx: u + d, sy: v + d, w, h, origin: [-x, y, z], right: [2 * x, 0, 0], down: [0, -2 * y, 0] }, // Front
    { sx: u, sy: v + d, w: d, h, origin: [-x, y, -z], right: [0, 0, 2 * z], down: [0, -2 * y, 0] }, // Its right
    { sx: u + d + w, sy: v + d, w: d, h, origin: [x, y, z], right: [0, 0, -2 * z], down: [0, -2 * y, 0] }, // Its left
    { sx: u + 2 * d + w, sy: v + d, w, h, origin: [x, y, -z], right: [-2 * x, 0, 0], down: [0, -2 * y, 0] }, // Back
    { sx: u + d, sy: v, w, h: d, origin: [-x, y, -z], right: [2 * x, 0, 0], down: [0, 0, 2 * z] }, // Top
    { sx: u + d + w, sy: v, w, h: d, origin: [-x, -y, z], right: [2 * x, 0, 0], down: [0, 0, -2 * z] }, // Bottom
  ];
  if (!mirrored) return list;
  const flip = ([a, b, c]: Vec): Vec => [-a, b, c];
  return list.map((side) => ({ ...side, origin: flip(side.origin), right: flip(side.right), down: flip(side.down) }));
}

/**
 * A canvas in main memory. What the graphics card keeps can be gone after another program has needed it,
 * and a game does: the figure was missing when the launcher came back.
 */
function pencil(canvas: HTMLCanvasElement): CanvasRenderingContext2D {
  return canvas.getContext('2d', { willReadFrequently: true })!;
}

/** Potent Client's own character, for players without a skin or as long as it can't be loaded: x, y, width, height, colour. */
const OURS: [number, number, number, number, string][] = [
  // Head: skin, hair at the top, the sides and the back, and a face.
  [0, 8, 32, 8, '#d9a684'],
  [8, 0, 8, 8, '#1c1526'],
  [16, 0, 8, 8, '#c08f70'],
  [0, 8, 32, 2, '#1c1526'],
  [0, 10, 5, 2, '#1c1526'],
  [19, 10, 13, 5, '#1c1526'],
  [8, 10, 1, 1, '#1c1526'],
  [12, 10, 4, 1, '#1c1526'],
  [9, 12, 1, 1, '#ffffff'],
  [10, 12, 1, 1, '#7e22ce'],
  [13, 12, 1, 1, '#7e22ce'],
  [14, 12, 1, 1, '#ffffff'],
  [11, 14, 2, 1, '#a86f58'],
  // Hoodie, with the star of the logo on its front.
  [16, 16, 24, 16, '#241a36'],
  [20, 20, 8, 1, '#a855f7'],
  [23, 23, 2, 4, '#c084fc'],
  [22, 24, 4, 2, '#c084fc'],
  [16, 30, 24, 2, '#161020'],
  [40, 16, 16, 16, '#6d28d9'],
  [32, 48, 16, 16, '#6d28d9'],
  [40, 28, 16, 1, '#a855f7'],
  [32, 60, 16, 1, '#a855f7'],
  [40, 29, 16, 3, '#d9a684'],
  [32, 61, 16, 3, '#d9a684'],
  [48, 16, 4, 4, '#d9a684'],
  [40, 48, 4, 4, '#d9a684'],
  // Trousers and shoes.
  [0, 16, 16, 16, '#352b4d'],
  [16, 48, 16, 16, '#352b4d'],
  [0, 29, 16, 3, '#ece8f5'],
  [16, 61, 16, 3, '#ece8f5'],
  [8, 16, 4, 4, '#b9b3c7'],
  [24, 48, 4, 4, '#b9b3c7'],
];

/** A skin that is ready to be drawn. */
export class Skin {
  #source: HTMLCanvasElement;
  #shaded = new Map<number, HTMLCanvasElement>();
  #boxes: Box[];

  private constructor(picture: HTMLImageElement | HTMLCanvasElement, slim: boolean) {
    const old = picture.height * 2 === picture.width;
    this.#boxes = boxes(slim, old);
    this.#source = document.createElement('canvas');
    this.#source.width = 64;
    this.#source.height = 64;
    const context = pencil(this.#source);
    context.imageSmoothingEnabled = false;
    context.drawImage(picture, 0, 0, 64, old ? 32 : 64);
    for (const [x, y, w, h] of INNER) {
      const area = context.getImageData(x, y, w, h);
      for (let i = 3; i < area.data.length; i += 4) area.data[i] = 255;
      context.putImageData(area, x, y);
    }
    if (old) {
      // Old skins without a hat have a filled hat area instead of an empty one.
      const hat = context.getImageData(32, 0, 32, 16).data;
      if (hat.every((value, i) => i % 4 !== 3 || value > 127)) context.clearRect(32, 0, 32, 16);
    }
  }

  static async load(address: string, slim: boolean): Promise<Skin> {
    const picture = new Image();
    await new Promise<void>((resolve, reject) => {
      picture.onload = () => resolve();
      picture.onerror = () => reject(new Error('the skin is not a picture'));
      picture.src = address;
    });
    if (picture.width < 64 || picture.height < 32) throw new Error('the skin is too small');
    return new Skin(picture, slim);
  }

  static ours(): Skin {
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = 64;
    const context = pencil(canvas);
    for (const [x, y, w, h, color] of OURS) {
      context.fillStyle = color;
      context.fillRect(x, y, w, h);
    }
    return new Skin(canvas, false);
  }

  /** The skin under a certain light, from 0 to 1. A canvas can't darken a picture while drawing it. */
  #lit(light: number): HTMLCanvasElement {
    const step = Math.round(light * SHADES);
    const known = this.#shaded.get(step);
    if (known) return known;
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = 64;
    const context = pencil(canvas);
    context.drawImage(this.#source, 0, 0);
    context.globalCompositeOperation = 'source-atop';
    context.fillStyle = `rgba(12, 4, 28, ${1 - step / SHADES})`;
    context.fillRect(0, 0, 64, 64);
    this.#shaded.set(step, canvas);
    return canvas;
  }

  /** The face, with whatever is worn on the head, on an 8x8 canvas. */
  drawFace(canvas: HTMLCanvasElement): void {
    canvas.width = canvas.height = 8;
    const context = pencil(canvas);
    context.drawImage(this.#source, 8, 8, 8, 8, 0, 0, 8, 8);
    context.drawImage(this.#source, 40, 8, 8, 8, 0, 0, 8, 8);
  }

  /**
   * The whole figure, turned by `yaw` and seen from above by `pitch` (radians). Fills the canvas.
   * `aside` and `down` say where the head looks, seen from the body.
   */
  drawFigure(canvas: HTMLCanvasElement, yaw: number, pitch: number, aside = 0, down = 0): void {
    const context = pencil(canvas);
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.clearRect(0, 0, canvas.width, canvas.height);
    context.imageSmoothingEnabled = false;
    // 32 pixels tall, and a bit more for hats and for looking down on it.
    const scale = Math.min(canvas.height / 37, canvas.width / 21);
    const [sinYaw, cosYaw, sinPitch, cosPitch] = [Math.sin(yaw), Math.cos(yaw), Math.sin(pitch), Math.cos(pitch)];
    const turn = ([x, y, z]: Vec): Vec => {
      const [a, b] = [x * cosYaw + z * sinYaw, z * cosYaw - x * sinYaw];
      // To the right, up, toward the viewer.
      return [a, y * cosPitch - b * sinPitch, b * cosPitch + y * sinPitch];
    };
    const [middle, ground] = [canvas.width / 2, canvas.height - 2.6 * scale];

    const parts = this.#boxes.map((box, i) => {
      // The head comes first. It nods at the neck, and then turns there.
      const head = i === 0;
      const [sin, cos] = [Math.sin(head ? -down : (box.swing ?? 0)), Math.cos(head ? -down : (box.swing ?? 0))];
      const [sinAside, cosAside] = head ? [Math.sin(aside), Math.cos(aside)] : [0, 1];
      const joint = head ? NECK : (box.joint ?? 0);
      const swing = ([x, y, z]: Vec): Vec => {
        const [b, c] = [y * cos + z * sin, z * cos - y * sin];
        return [x * cosAside + c * sinAside, b, c * cosAside - x * sinAside];
      };
      const place = ([x, y, z]: Vec): Vec => {
        const [a, b, c] = swing([x + box.centre[0], y + box.centre[1] - joint, z + box.centre[2]]);
        return turn([a, b + joint, c]);
      };
      return { box, place, direction: (v: Vec) => turn(swing(v)), depth: place([0, 0, 0])[2] };
    });
    parts.sort((a, b) => a.depth - b.depth);

    for (const { box, place, direction } of parts) {
      const draw = (side: Side, facing: boolean, overlap: number) => {
        const [ox, oy] = place(side.origin);
        const [right, down] = [direction(side.right), direction(side.down)];
        // Positive if this side faces the viewer. The outer layer is also seen from behind, through
        // its holes.
        const area = -(right[0] * down[1] - right[1] * down[0]);
        if (area > 0 !== facing || Math.abs(area) < 0.01) return;
        // Points into the box.
        const normal: Vec = [
          right[1] * down[2] - right[2] * down[1],
          right[2] * down[0] - right[0] * down[2],
          right[0] * down[1] - right[1] * down[0],
        ];
        const length = Math.hypot(...normal);
        // The light comes from above and in front, a little from the left.
        const light = Math.max(0, (0.32 * normal[0] - 0.62 * normal[1] - 0.72 * normal[2]) / length);
        const texture = this.#lit(facing ? Math.min(1, 0.52 + 0.55 * light) : 0.45);
        context.setTransform(
          (right[0] * scale) / side.w,
          (-right[1] * scale) / side.w,
          (down[0] * scale) / side.h,
          (-down[1] * scale) / side.h,
          middle + ox * scale,
          ground - oy * scale,
        );
        // Slightly larger, so that no gap shows between two sides.
        const o = overlap / scale;
        context.drawImage(texture, side.sx, side.sy, side.w, side.h, -o, -o, side.w + 2 * o, side.h + 2 * o);
      };
      const inner = sides(box, box.uv, 0);
      const outer = box.outer ? sides(box, box.outer, box.gap) : [];
      outer.forEach((side) => draw(side, false, 0));
      inner.forEach((side) => draw(side, true, 0.7));
      outer.forEach((side) => draw(side, true, 0));
    }
    context.setTransform(1, 0, 0, 1, 0, 0);
  }
}
