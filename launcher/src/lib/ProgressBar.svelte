<script lang="ts">
  // `value` from 0 to 1, or null while nobody knows how long it takes.
  let { value, label, thin = false }: { value: number | null; label: string; thin?: boolean } = $props();
</script>

<div
  class={['track', { thin }]}
  role="progressbar"
  aria-label={label}
  aria-valuemin="0"
  aria-valuemax="100"
  aria-valuenow={value === null ? undefined : Math.floor(value * 100)}
>
  <div class={['fill', { unknown: value === null }]} style={value === null ? '' : `transform: scaleX(${value})`}></div>
</div>

<style>
  .track {
    height: 10px;
    border-radius: 999px;
    overflow: hidden;
    background: var(--bg);
  }

  .track.thin {
    height: 4px;
  }

  .fill {
    height: 100%;
    border-radius: inherit;
    background: var(--accent);
    transform-origin: 0 50%;
    transition: transform 0.3s linear;
  }

  .fill.unknown {
    width: 35%;
    animation: wander 1.3s ease-in-out infinite alternate;
  }

  @keyframes wander {
    from {
      transform: translateX(-20%);
    }
    to {
      transform: translateX(206%);
    }
  }
</style>
