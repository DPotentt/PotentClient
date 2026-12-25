import type { GpuReport, Instance, Origin, VulkanDevice } from './types';

/** "2026-12-17" or an ISO timestamp → "17 Dec 2026" in the user's locale. */
export function formatDate(value: string): string {
  // Date-only strings parse as UTC midnight, which shows the previous day west of UTC. Use noon.
  const date = new Date(/^\d{4}-\d{2}-\d{2}$/.test(value) ? `${value}T12:00:00` : value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
}

/** Unix seconds → "just now", "5 min ago", "3 h ago", or a date. */
export function timeAgo(unixSeconds: number): string {
  const seconds = Math.max(0, Date.now() / 1000 - unixSeconds);
  if (seconds < 60) return 'just now';
  if (seconds < 3600) return `${Math.floor(seconds / 60)} min ago`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} h ago`;
  return formatDate(new Date(unixSeconds * 1000).toISOString());
}

/** MiB → "4 GiB" or "3.5 GiB". */
export function gib(mb: number): string {
  const value = mb / 1024;
  return `${Number.isInteger(value) ? value : value.toFixed(1)} GiB`;
}

/** Bytes → "732 MB" or "1.4 GB", counted the way download sizes usually are. */
export function fileSize(bytes: number): string {
  if (bytes > 0 && bytes < 1e5) return `${Math.max(1, Math.round(bytes / 1000))} KB`;
  const mb = bytes / 1e6;
  if (mb >= 1000) return `${(mb / 1000).toFixed(1)} GB`;
  return mb >= 10 || mb === 0 ? `${Math.round(mb)} MB` : `${mb.toFixed(1)} MB`;
}

/** Seconds → "2 min" or "40 s", for a rough idea of how long something takes or took. */
export function roughTime(seconds: number): string {
  if (seconds < 60) return `${Math.max(1, Math.round(seconds))} s`;
  if (seconds < 3600) return `${Math.round(seconds / 60)} min`;
  const minutes = Math.round(seconds / 60);
  return `${Math.floor(minutes / 60)} h ${minutes % 60} min`;
}

/** "java-runtime-epsilon/25.0.5" → "Java 25". */
export function javaLabel(runtime: string | null): string {
  const major = runtime?.split('/')[1]?.match(/^\d+/)?.[0];
  return major ? `Java ${major}` : 'Your own Java';
}

export function originLabel(origin: Origin, fetchedAt: number): string {
  if (origin.kind === 'network') return 'Up to date';
  if (origin.stale) return `Offline: saved copy from ${timeAgo(fetchedAt)}`;
  return `Updated ${timeAgo(fetchedAt)}`;
}

/** The device Minecraft would most likely use: a real GPU before a software renderer. */
export function primaryDevice(report: GpuReport | null): VulkanDevice | null {
  const devices = report?.vulkan.devices ?? [];
  const rank = (d: VulkanDevice) => ({ discrete: 0, integrated: 1, virtual: 2, other: 3, cpu: 4 })[d.device_type];
  return [...devices].sort((a, b) => rank(a) - rank(b))[0] ?? null;
}

/** "Intel(R) Iris(R) Xe Graphics" -> "Intel Iris Xe Graphics", for compact places. */
export function shortDeviceName(name: string): string {
  return name.replace(/\s*(\((R|TM|tm)\)|®|™)/g, '').replace(/\s+/g, ' ').trim();
}

export function deviceTypeLabel(type: VulkanDevice['device_type']): string {
  return {
    discrete: 'Dedicated GPU',
    integrated: 'Integrated GPU',
    virtual: 'Virtual GPU',
    cpu: 'Software renderer (slow)',
    other: 'Other device',
  }[type];
}

/** "3 h 20 min played · 5 min ago". The time is only counted since there are instances. */
export function played({ seconds_played, last_played }: Instance): string {
  if (last_played === null) return 'Not played yet';
  return seconds_played > 0 ? `${roughTime(seconds_played)} played · ${timeAgo(last_played)}` : `Played ${timeAgo(last_played)}`;
}

const COUNT = new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 });

/** 5400000 → "5.4M". */
export function count(n: number): string {
  return COUNT.format(n);
}
