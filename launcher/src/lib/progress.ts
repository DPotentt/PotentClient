import type { Activity } from './types';

/**
 * How much of a download is done, from 0 to 1. Large files are limited by the connection's speed and
 * thousands of small ones by its response time, so both count: a full install spent roughly four
 * fifths of its time on the large ones (DEVLOG, 2026-12-22).
 */
export function fraction(activity: Activity): number | null {
  if (activity.state !== 'downloading' || activity.files_total === 0) return null;
  const files = activity.files_done / activity.files_total;
  const bytes = activity.bytes_total > 0 ? activity.bytes_done / activity.bytes_total : files;
  return Math.min(1, 0.8 * bytes + 0.2 * files);
}

export function percent(activity: Activity): string | null {
  const done = fraction(activity);
  return done === null ? null : `${Math.floor(done * 100)}%`;
}

/** What is going on, in a few words. */
export function describe(activity: Activity): string {
  switch (activity.state) {
    case 'idle':
      return '';
    case 'checking':
      return `Checking Minecraft ${activity.version}`;
    case 'downloading':
      return `Downloading Minecraft ${activity.version}`;
    case 'removing':
      return `Removing Minecraft ${activity.version}`;
    case 'running':
      if (activity.closing) return 'Minecraft is closing';
      return `${activity.client_mod?.state === 'starting' ? 'Starting' : 'Playing'} Minecraft ${activity.version}`;
  }
}
