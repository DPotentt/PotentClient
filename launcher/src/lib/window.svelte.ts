// The window this page is in. Its frame is drawn by the page: see WindowButtons.svelte, and the elements with
// `data-tauri-drag-region`, which move the window. The edges still resize it, Tauri takes care of that.

import { isTauri } from '@tauri-apps/api/core';
import { getCurrentWindow } from '@tauri-apps/api/window';

class OwnWindow {
  maximized = $state(false);
  // In the preview, the browser has its own buttons, and ours do nothing.
  readonly #window = isTauri() ? getCurrentWindow() : null;

  constructor() {
    if (!this.#window) return;
    void this.#look();
    let pending = 0;
    // Many events come while an edge is dragged.
    void this.#window.onResized(() => {
      clearTimeout(pending);
      pending = window.setTimeout(() => void this.#look(), 60);
    });
  }

  async #look() {
    this.maximized = (await this.#window?.isMaximized().catch(() => false)) ?? false;
  }

  minimize = () => void this.#window?.minimize().catch(failed);
  toggleMaximize = () => void this.#window?.toggleMaximize().catch(failed);
  close = () => void this.#window?.close().catch(failed);
}

const failed = (e: unknown) => console.warn('the window did not do it', e);

export const ownWindow = new OwnWindow();
