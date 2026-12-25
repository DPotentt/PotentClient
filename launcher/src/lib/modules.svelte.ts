// The player's own modules. The launcher's core keeps them; this is what it says, and what is being made at the moment.

import { api, errorMessage, watchModules } from './api';
import type { ModuleChange, ModulesView, ModuleValue, ModuleView } from './types';

/** How long the player may keep moving a slider before the core hears about it. */
const SETTLE = 180;

class ModulesState {
  view: ModulesView = $state.raw({ modules: [], allowance: null, version: 0 });
  /** The module that is open. Nothing for a new one. */
  open: string | null = $state(null);
  /** What the AI is working on. */
  working: { text: string; id: string | null; since: number } | null = $state.raw(null);
  /** What the AI said when it made nothing. */
  said: string | null = $state(null);
  error: string | null = $state(null);
  /** Choices that the core doesn't have yet. */
  #drafts: Record<string, ModuleValue> = $state({});
  #timers: Record<string, ReturnType<typeof setTimeout>> = {};

  start(): void {
    watchModules((view) => {
      this.view = view;
      for (const one of view.modules) {
        for (const [option, value] of Object.entries(one.values)) {
          const key = `${one.id} ${option}`;
          if (this.#drafts[key] === value) delete this.#drafts[key];
        }
      }
      if (this.open && !view.modules.some((one) => one.id === this.open)) this.open = null;
    }).catch((e) => (this.error = errorMessage(e)));
  }

  get current(): ModuleView | null {
    return this.view.modules.find((one) => one.id === this.open) ?? null;
  }

  show(id: string | null): void {
    this.open = id;
    this.said = this.error = null;
  }

  check = () => api.checkModules().catch(() => {});

  /** Whether something came of it, so that the words can go. */
  async wish(text: string): Promise<boolean> {
    if (this.working || !text.trim()) return false;
    const id = this.open;
    this.said = this.error = null;
    this.working = { text: text.trim(), id, since: Date.now() };
    try {
      const done = await api.wishModule(text, id);
      this.view = await api.modules();
      // The player may be looking at another one by now.
      if (this.open === id) {
        if (done.module) this.open = done.module;
        else this.said = done.says;
      }
      return done.module !== null;
    } catch (e) {
      this.error = errorMessage(e);
      return false;
    } finally {
      this.working = null;
    }
  }

  async change(id: string, change: ModuleChange): Promise<void> {
    this.error = null;
    try {
      await api.changeModule(id, change);
      this.view = await api.modules();
    } catch (e) {
      this.error = errorMessage(e);
    }
  }

  value(module: ModuleView, option: string, start: ModuleValue): ModuleValue {
    return this.#drafts[`${module.id} ${option}`] ?? module.values[option] ?? start;
  }

  set(id: string, option: string, value: ModuleValue): void {
    const key = `${id} ${option}`;
    this.#drafts[key] = value;
    clearTimeout(this.#timers[key]);
    this.#timers[key] = setTimeout(async () => {
      await this.change(id, { do: 'set', option, value });
      if (this.#drafts[key] === value) delete this.#drafts[key];
    }, SETTLE);
  }

  async reset(id: string, option: string): Promise<void> {
    const key = `${id} ${option}`;
    clearTimeout(this.#timers[key]);
    delete this.#drafts[key];
    await this.change(id, { do: 'set', option, value: null });
  }
}

export const modulesState = new ModulesState();
