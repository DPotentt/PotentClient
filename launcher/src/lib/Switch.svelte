<script lang="ts">
  let {
    checked,
    label,
    disabled = false,
    onchange,
  }: { checked: boolean; label: string; disabled?: boolean; onchange: (on: boolean) => void } = $props();
</script>

<button type="button" class={{ on: checked }} role="switch" aria-checked={checked} aria-label={label} {disabled} onclick={() => onchange(!checked)}>
  <span></span>
</button>

<style>
  button {
    flex-shrink: 0;
    width: 42px;
    height: 24px;
    padding: 0;
    border-radius: 999px;
    border-color: var(--border-strong);
    background: var(--bg);
  }

  button.on,
  button.on:hover:not(:disabled) {
    border-color: transparent;
    background: var(--fill);
  }

  span {
    display: block;
    width: 16px;
    height: 16px;
    margin-left: 3px;
    border-radius: 50%;
    background: #cfc9dc;
    transition: transform 0.18s var(--ease);
  }

  .on span {
    background: #fff;
    transform: translateX(18px);
  }
</style>
