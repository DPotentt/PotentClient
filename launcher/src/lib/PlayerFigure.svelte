<script lang="ts">
  // The signed-in player's skin as a figure that looks at the mouse, like the one in the game's main menu, and that can
  // be turned. It is drawn when it changes and costs nothing while it stands still. There is always a figure: without a
  // skin it is our own.
  import { Skin } from './skin';

  let { address, slim, name }: { address: string | null; slim: boolean; name: string } = $props();

  const WIDTH = 220;
  const HEIGHT = 330;
  const PITCH = 0.24;
  /** How it stands: a little toward the middle of the window. */
  const REST = -0.3;
  /** Where the eyes are, from the top. */
  const EYES = HEIGHT * 0.2;
  /** How far away the mouse is from it, as if it were in the same room. */
  const DISTANCE = HEIGHT * 0.75;
  const FURTHEST_ASIDE = 1.05;
  const FURTHEST_UP = 0.66;
  /** How much of the head's movement the body takes part in. */
  const FOLLOWS = 0.3;
  const LOOK_SECONDS = 0.08;
  const BACK_SECONDS = 0.22;
  /** How long it stays the way somebody has turned it. */
  const STAY_MS = 2500;

  let canvas = $state<HTMLCanvasElement>();
  let skin = $state.raw<Skin | null>(null);
  let dragging = $state(false);
  let degrees = $state(0);
  let last = 0;

  /** The mouse, if it is in the window. */
  let mouse: { x: number; y: number } | null = null;
  // Where it looks, and how far it is turned away from how it stands.
  let aside = REST;
  let down = 0;
  let turned = 0;
  let stayUntil = 0;
  let frame = 0;
  let before = 0;
  let waiting = 0;

  const still = window.matchMedia('(prefers-reduced-motion: reduce)');

  $effect(() => {
    let current = true;
    const show = (loaded: Skin) => {
      if (!current) return;
      skin = loaded;
      // It turns toward the user once.
      if (!still.matches) turned = -1.6;
      move();
    };
    // The real skin is usually there in a moment, and only then ours shouldn't flash up.
    let late = 0;
    if (address) {
      Skin.load(address, slim).then(show, (e) => {
        console.warn('the skin could not be read', e);
        show(Skin.ours());
      });
    } else {
      late = window.setTimeout(() => show(Skin.ours()), 900);
    }
    return () => {
      current = false;
      clearTimeout(late);
      clearTimeout(waiting);
      cancelAnimationFrame(frame);
      frame = 0;
    };
  });

  $effect(() => {
    if (canvas && skin) draw();
  });

  function draw() {
    if (!canvas || !skin) return;
    // Twice the screen's resolution: scaled down, the edges come out smooth.
    const density = Math.min(4, window.devicePixelRatio * 2);
    const [width, height] = [Math.round(WIDTH * density), Math.round(HEIGHT * density)];
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
    }
    const body = REST + FOLLOWS * aside;
    // Whoever turns it around wants to see it from behind, and not the head that still looks at the mouse.
    const looks = Math.max(0, Math.cos(turned));
    skin.drawFigure(canvas, body + turned, PITCH, (aside - body) * looks, down * looks);
  }

  /** Goes on until everything is where it belongs. */
  function move() {
    if (frame) return;
    before = 0;
    frame = requestAnimationFrame(step);
  }

  function step(now: number) {
    const seconds = before ? Math.min(0.1, (now - before) / 1000) : 1 / 60;
    before = now;
    let [toAside, toDown] = [REST, 0];
    if (mouse && canvas && !still.matches) {
      const place = canvas.getBoundingClientRect();
      toAside = limit(Math.atan2(mouse.x - place.left - place.width / 2, DISTANCE), FURTHEST_ASIDE);
      // It is seen from a little above, so whoever looks at the user looks up.
      toDown = limit(Math.atan2(mouse.y - place.top - EYES, DISTANCE) - PITCH, FURTHEST_UP);
    }
    aside = approach(aside, toAside, seconds / LOOK_SECONDS);
    down = approach(down, toDown, seconds / LOOK_SECONDS);
    const stays = dragging || now < stayUntil;
    if (!stays) turned = still.matches ? 0 : approach(turned, 0, seconds / BACK_SECONDS);
    draw();
    const done = aside === toAside && down === toDown && (stays || turned === 0);
    frame = done ? 0 : requestAnimationFrame(step);
    if (done && stays && !dragging) {
      clearTimeout(waiting);
      waiting = window.setTimeout(move, stayUntil - now + 20);
    }
  }

  const limit = (value: number, furthest: number) => Math.max(-furthest, Math.min(furthest, value));
  const approach = (value: number, target: number, times: number) => {
    const next = value + (target - value) * (1 - Math.exp(-times));
    return Math.abs(target - next) < 0.002 ? target : next;
  };

  function look(e: PointerEvent) {
    mouse = { x: e.clientX, y: e.clientY };
    move();
  }

  function lookAway() {
    mouse = null;
    move();
  }

  function turn(by: number) {
    // Never more than half a turn away, so that it goes back the short way.
    turned = ((((turned + by + Math.PI) % (2 * Math.PI)) + 2 * Math.PI) % (2 * Math.PI)) - Math.PI;
    degrees = ((Math.round((turned * 180) / Math.PI) % 360) + 360) % 360;
    stay();
  }

  function stay() {
    stayUntil = performance.now() + STAY_MS;
    move();
  }

  function drop() {
    if (!dragging) return;
    dragging = false;
    stay();
  }
</script>

<!-- WebKit may forget what is painted on a canvas while the window isn't seen. -->
<svelte:window onfocus={draw} onpointermove={look} />
<svelte:document onvisibilitychange={draw} onpointerleave={lookAway} />

<div class="player">
  <span class="tag">{name}</span>
  <canvas
    bind:this={canvas}
    class={{ dragging, shown: skin !== null }}
    style="width:{WIDTH}px; height:{HEIGHT}px"
    role="slider"
    tabindex="0"
    title="Drag to turn"
    aria-label="Skin of {name}. The arrow keys turn it."
    aria-valuemin="0"
    aria-valuemax="359"
    aria-valuenow={degrees}
    aria-valuetext="{degrees} degrees"
    onpointerdown={(e) => {
      dragging = true;
      last = e.clientX;
      e.currentTarget.setPointerCapture(e.pointerId);
    }}
    onpointermove={(e) => {
      if (!dragging) return;
      turn((e.clientX - last) * 0.013);
      last = e.clientX;
    }}
    onpointerup={drop}
    onpointercancel={drop}
    onkeydown={(e) => {
      if (e.key === 'ArrowLeft') turn(-0.2);
      else if (e.key === 'ArrowRight') turn(0.2);
      else return;
      e.preventDefault();
    }}
  ></canvas>
</div>

<style>
  .player {
    display: flex;
    flex-direction: column;
    align-items: center;
  }

  .tag {
    position: relative;
    z-index: 1;
    margin-bottom: 4px;
    padding: 3px 11px;
    border-radius: 8px;
    font-size: 12.5px;
    font-weight: 700;
    color: var(--text);
    background: var(--surface);
    border: 1px solid var(--border-strong);
  }

  canvas {
    cursor: grab;
    opacity: 0;
    transition: opacity 0.35s;
    touch-action: none;
    border-radius: 10px;
  }

  canvas.shown {
    opacity: 1;
  }

  canvas.dragging {
    cursor: grabbing;
  }
</style>
