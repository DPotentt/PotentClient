<script lang="ts" module>
  import cave from '../assets/cave.jpg';
  import end from '../assets/end.svg';
  import type { Background } from './types';

  export const BACKGROUNDS: { id: Background; label: string }[] = [
    { id: 'end', label: 'The End' },
    { id: 'cave', label: 'Cave' },
    { id: 'hexagons', label: 'Hexagons' },
    { id: 'mountains', label: 'Mountains' },
    { id: 'waves', label: 'Waves' },
    { id: 'plain', label: 'Plain' },
  ];
</script>

<script lang="ts">
  import { plusState } from './plus.svelte';

  // What is behind the whole window: a picture, or flat shapes with clear edges. Everything is painted once; only
  // `transform` and `opacity` move, slowly.
  // An own picture comes with Potent+. Without it, the End is there.
  let { kind: wanted, motion = true }: { kind: Background; motion?: boolean } = $props();
  const kind = $derived(wanted === 'own' && !plusState.pictures.launcher ? 'end' : wanted);

  // Fixed places, so the sky is the same every time.
  const stars = Array.from({ length: 40 }, (_, i) => ({ x: (i * 988.8) % 1600, y: (i * 197 + 40) % 430, size: 2 + (i % 3) }));
  const move = $derived(motion);
</script>

<div class="background" aria-hidden="true">
  {#if kind === 'own'}
    <img src={plusState.pictures.launcher} alt="" decoding="async" />
    <div class="shade"></div>
  {:else if kind === 'end'}
    <img src={end} alt="" decoding="async" />
  {:else if kind === 'cave'}
    <img src={cave} alt="" decoding="async" />
  {:else if kind === 'hexagons'}
    <!-- One honeycomb, like the flask of the logo. It leaves the place free where Home has its text. -->
    <!-- Each group is a picture of its own: then fading it costs next to nothing, because nothing is painted again. -->
    <svg viewBox="0 0 1600 900" preserveAspectRatio="xMidYMid slice"><path fill="#170f28" d="M1309 -79 1378 -40 1378 39 1309 79 1241 40 1241 -40zM1528 47 1596 86 1596 166 1528 205 1459 166 1459 86zM1600 173 1669 212 1669 292 1600 331 1532 292 1532 212zM1237 47 1305 86 1305 166 1237 205 1168 166 1168 86zM1600 -79 1669 -40 1669 39 1600 79 1532 40 1532 -40zM1528 299 1596 338 1596 418 1528 457 1459 418 1459 338zM73 551 141 590 141 670 73 709 4 670 4 590zM145 677 214 716 214 796 145 835 77 796 77 716zM291 677 359 716 359 796 291 835 223 796 223 716zM73 299 141 338 141 418 73 457 4 418 4 338zM1746 425 1814 464 1814 544 1746 583 1677 544 1677 464zM1382 551 1451 590 1451 670 1382 709 1314 670 1314 590zM727 -79 796 -40 796 39 727 79 659 40 659 -40zM582 677 650 716 650 796 582 835 514 796 514 716zM1018 677 1087 716 1087 796 1018 835 950 796 950 716z" /></svg>
    <svg class={[move && 'ambient one']} viewBox="0 0 1600 900" preserveAspectRatio="xMidYMid slice"><path fill="#1f1438" d="M1455 -79 1523 -40 1523 39 1455 79 1387 40 1387 -40zM1455 173 1523 212 1523 292 1455 331 1387 292 1387 212zM1673 47 1742 86 1742 166 1673 205 1605 166 1605 86zM0 677 68 716 68 796 0 835 -68 796 -68 716zM1600 425 1669 464 1669 544 1600 583 1532 544 1532 464zM1237 299 1305 338 1305 418 1237 457 1168 418 1168 338zM218 551 287 590 287 670 218 709 150 670 150 590zM873 -79 941 -40 941 39 873 79 805 40 805 -40z" /></svg>
    <svg class={[move && 'ambient two']} viewBox="0 0 1600 900" preserveAspectRatio="xMidYMid slice"><path fill="#2b1a52" d="M1673 299 1742 338 1742 418 1673 457 1605 418 1605 338zM1382 47 1451 86 1451 166 1382 205 1314 166 1314 86zM0 425 68 464 68 544 0 583 -68 544 -68 464zM1528 551 1596 590 1596 670 1528 709 1459 670 1459 590zM436 677 505 716 505 796 436 835 368 796 368 716z" /></svg>
    <svg class={[move && 'ambient three']} viewBox="0 0 1600 900" preserveAspectRatio="xMidYMid slice"><path fill="#452484" d="M1309 173 1378 212 1378 292 1309 331 1241 292 1241 212zM1819 47 1887 86 1887 166 1819 205 1750 166 1750 86zM1819 551 1887 590 1887 670 1819 709 1750 670 1750 590z" /></svg>
  {:else if kind === 'mountains'}
    <svg viewBox="0 0 1600 900" preserveAspectRatio="xMidYMax slice">
      {#each stars as s, i (i)}<rect x={s.x} y={s.y} width={s.size} height={s.size} fill="#7c6a9c" />{/each}
      <path fill="#7c3aed" d="M1180 120h90v30h30v90h-30v30h-90v-30h-30v-90h30z" />
      <path fill="#1c1233" d="M0 900V560L180 430L330 540L520 360L700 520L880 400L1060 560L1270 330L1440 470L1600 390V900z" />
      <path fill="#291847" d="M0 900V680L150 600L300 690L480 540L660 700L850 590L1010 680L1180 520L1390 690L1600 560V900z" />
      <path fill="#3b2069" d="M0 900V790L220 690L410 800L620 700L830 810L1040 690L1250 800L1420 700L1600 780V900z" />
    </svg>
  {:else if kind === 'waves'}
    <!-- Twice as wide as the window and the same in both halves, so that sliding never ends. -->
    <svg class={['wide', move && 'ambient slide slow']} viewBox="0 0 3200 900" preserveAspectRatio="none"><path fill="#1a1130" d="M0 430q200 -110 400 0t400 0q200 -110 400 0t400 0q200 -110 400 0t400 0q200 -110 400 0t400 0V900H0z" /></svg>
    <svg class={['wide', move && 'ambient slide back']} viewBox="0 0 3200 900" preserveAspectRatio="none"><path fill="#28184a" d="M0 590q200 -90 400 0t400 0q200 -90 400 0t400 0q200 -90 400 0t400 0q200 -90 400 0t400 0V900H0z" /></svg>
    <svg class={['wide', move && 'ambient slide']} viewBox="0 0 3200 900" preserveAspectRatio="none"><path fill="#3d2170" d="M0 740q200 -70 400 0t400 0q200 -70 400 0t400 0q200 -70 400 0t400 0q200 -70 400 0t400 0V900H0z" /></svg>
  {/if}
</div>

<style>
  /* Text stays readable on a bright picture too. */
  .shade {
    position: absolute;
    inset: 0;
    background: rgba(14, 10, 26, 0.6);
  }

  .background {
    position: absolute;
    inset: 0;
    overflow: hidden;
    pointer-events: none;
    background: var(--bg);
  }

  svg,
  img {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
  }

  img {
    object-fit: cover;
  }

  .ambient {
    will-change: transform, opacity;
  }

  .one {
    animation: breathe 9s ease-in-out infinite alternate;
  }

  .two {
    animation: breathe 7s ease-in-out -3s infinite alternate;
  }

  .three {
    animation: breathe 6s ease-in-out -5s infinite alternate;
  }

  @keyframes breathe {
    from {
      opacity: 1;
    }
    to {
      opacity: 0.35;
    }
  }

  .wide {
    width: 200%;
  }

  .slide {
    animation: slide 40s linear infinite;
  }

  .slow {
    animation-duration: 80s;
  }

  .back {
    animation-duration: 58s;
    animation-direction: reverse;
  }

  @keyframes slide {
    to {
      transform: translate3d(-50%, 0, 0);
    }
  }
</style>
