<script lang="ts">
  // Logo: a hexagonal potion flask, half full of purple liquid, with a four-point star rising from
  // it. Drawn for Potent Client. The app icon (src-tauri/icons/icon.svg) is the same mark on black.
  let { size = 24, liquid = '#a855f7', star = '#c084fc' }: { size?: number; liquid?: string; star?: string } = $props();
</script>

<svg width={size} height={size} viewBox="0 0 100 100" aria-hidden="true">
  <path d="M42 12 H58 V30 L79 42 Q83 44.3 83 49 V73 Q83 77.7 79 80 L54 94.5 Q50 96.8 46 94.5 L21 80 Q17 77.7 17 73 V49 Q17 44.3 21 42 L42 30 Z" fill="none" stroke="#f6f4fb" stroke-width="7" stroke-linejoin="round" />
  <path d="M24 60 Q37 53 50 60 T76 60 V72 Q76 75 73.4 76.5 L52 88.9 Q50 90 48 88.9 L26.6 76.5 Q24 75 24 72 Z" fill={liquid} />
  <path d="M57 36 C57.784 41.76 59.24 43.216 65 44 C59.24 44.784 57.784 46.24 57 52 C56.216 46.24 54.76 44.784 49 44 C54.76 43.216 56.216 41.76 57 36 Z" fill={star} />
</svg>
