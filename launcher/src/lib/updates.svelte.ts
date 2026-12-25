// A newer launcher: whether there is one, and putting it in place of this one.
import { api, errorMessage } from './api';
import type { NewVersion } from './types';

/** The start of the launcher has better things to do first. */
const FIRST_LOOK = 4000;

class UpdateState {
  found: NewVersion | null = $state.raw(null);
  phase: 'idle' | 'checking' | 'installing' | 'ready' = $state('idle');
  /** Part of the download that has arrived, from 0 to 1. */
  done = $state(0);
  error: string | null = $state(null);
  /** Somebody has looked, and this is the newest one. */
  newest = $state(false);
  dialogOpen = $state(false);

  /** Look for one soon. Nobody is told if that doesn't work, for example without the internet. */
  start() {
    setTimeout(() => {
      void this.check().then(() => (this.error = null));
    }, FIRST_LOOK);
  }

  async check() {
    if (this.phase !== 'idle') return;
    this.phase = 'checking';
    this.error = null;
    try {
      this.found = await api.checkUpdate();
      this.newest = this.found === null;
    } catch (e) {
      this.error = errorMessage(e);
    }
    this.phase = 'idle';
  }

  async install() {
    if (!this.found || this.phase !== 'idle') return;
    const size = this.found.size_bytes;
    this.phase = 'installing';
    this.error = null;
    this.done = 0;
    const timer = setInterval(() => {
      void api.updateLoaded().then((bytes) => (this.done = size > 0 ? bytes / size : 0));
    }, 250);
    try {
      await api.installUpdate();
      this.phase = 'ready';
    } catch (e) {
      this.error = errorMessage(e);
      this.phase = 'idle';
    }
    clearInterval(timer);
  }

  async restart() {
    try {
      await api.restart();
    } catch (e) {
      this.error = errorMessage(e);
    }
  }
}

export const updateState = new UpdateState();
