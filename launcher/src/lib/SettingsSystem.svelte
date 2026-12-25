<script lang="ts">
  // The computer and its graphics devices.
  import { api } from './api';
  import { deviceTypeLabel, gib } from './format';
  import { Loadable } from './loadable.svelte';
  import Row from './Row.svelte';
  import { gpuState } from './state.svelte';

  const system = new Loadable(() => api.systemInfo());
  const s = $derived(system.data);
  const vk = $derived(gpuState.data?.vulkan ?? null);
  void system.load();
</script>

<Row title="Computer" words="system cpu memory cores kernel">
  {#if system.error}<p class="error">{system.error}</p>{/if}
  {#if s}
    <dl class="kv">
      <dt>System</dt>
      <dd>{s.os}{s.os_version ? ` ${s.os_version}` : ''} ({s.arch})</dd>
      {#if s.kernel}<dt>Kernel</dt><dd>{s.kernel}</dd>{/if}
      <dt>CPU</dt>
      <dd>{s.cpu}, {s.physical_cores ? `${s.physical_cores} cores, ` : ''}{s.logical_cores} threads</dd>
      <dt>Memory</dt>
      <dd>{gib(s.total_memory_mb)} in total, {gib(s.available_memory_mb)} free when the launcher looked</dd>
    </dl>
  {/if}
</Row>
<Row title="Graphics (Vulkan)" text="Looked up in a program of its own, so that a faulty driver can't crash the launcher." words="gpu driver device">
  {#snippet control()}
    <button onclick={() => gpuState.load(true)} disabled={gpuState.loading}>{gpuState.loading ? 'Looking…' : 'Look again'}</button>
  {/snippet}
  {#if gpuState.error}<p class="error">{gpuState.error}</p>{/if}
  {#if vk && !vk.available}
    <p class="note warn">Vulkan is not available: {vk.error ?? 'no devices found'}. Minecraft will use OpenGL.</p>
  {/if}
  {#each vk?.devices ?? [] as d (`${d.vendor_id}-${d.device_id}-${d.name}`)}
    <div class="device">
      <div class="head">
        <strong>{d.name}</strong>
        <span class={['badge', { warn: d.device_type === 'cpu' }]}>{deviceTypeLabel(d.device_type)}</span>
        {#if d.meets_minecraft_vulkan}
          <span class="badge ok">Meets Minecraft {gpuState.data?.requirements_from}'s Vulkan requirements</span>
        {:else}
          <span class="badge bad" title={d.missing.join(', ')}>Missing: {d.missing.join(', ')}</span>
        {/if}
      </div>
      <span class="muted">Vulkan {d.api_version}{d.driver_name ? ` · ${d.driver_name}` : ''}{d.driver_info ? `, ${d.driver_info}` : ''}</span>
    </div>
  {/each}
</Row>

<style>
  .kv {
    margin: 0;
  }

  .device {
    padding: 11px 14px;
    border-radius: 8px;
    background: rgba(255, 255, 255, 0.035);
  }

  .device .muted {
    font-size: 12.5px;
  }

  .head {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 5px 9px;
    margin-bottom: 3px;
  }

  .error {
    color: var(--danger);
  }
</style>
