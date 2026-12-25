<script lang="ts">
  // A cube in a colour of its own, so that instances can be told apart at a glance.
  let { id, size = 48 }: { id: string; size?: number } = $props();

  /** The top, the left and the right side. */
  const COLOURS = [
    ['#c9a2ff', '#9b55f2', '#6d28d9'],
    ['#f5b3ff', '#d946ef', '#a21caf'],
    ['#b6c1ff', '#6f7ff7', '#4338ca'],
    ['#ffffff', '#d3c8e8', '#9d8fbd'],
    ['#8f7bb8', '#5b4388', '#3b2069'],
    ['#ffb0d8', '#ec4899', '#a81f63'],
  ];
  const colours = $derived.by(() => {
    // With this start, the instances that come from the versions of before all look different.
    let hash = 114;
    for (const letter of id) hash = (Math.imul(hash, 131) + letter.charCodeAt(0)) >>> 0;
    return COLOURS[((hash ^ (hash >>> 15)) >>> 0) % COLOURS.length];
  });
</script>

<svg width={size} height={size} viewBox="0 0 48 48" aria-hidden="true">
  <path d="M24 2.5 43 13.5 24 24.5 5 13.5z" fill={colours[0]} />
  <path d="M5 13.5 24 24.5v21L5 34.5z" fill={colours[1]} />
  <path d="M43 13.5 24 24.5v21l19-11z" fill={colours[2]} />
</svg>

<style>
  svg {
    flex-shrink: 0;
  }
</style>
