<script lang="ts">
  import Row from './Row.svelte';
  import Switch from './Switch.svelte';

  let {
    title,
    text,
    words,
    disabled = false,
    checked = $bindable(),
  }: { title: string; text?: string; words?: string; disabled?: boolean; checked: boolean } = $props();
</script>

<Row {title} {text} {words}>
  {#snippet control()}<Switch label={title} {checked} {disabled} onchange={(on) => (checked = on)} />{/snippet}
</Row>
