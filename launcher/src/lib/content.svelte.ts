import { SvelteSet } from 'svelte/reactivity';
import { api, errorMessage } from './api';
import type { ContentFix, ContentItem, ContentKind, ContentProblem, ContentUpdate } from './types';

export const KINDS: { id: ContentKind; label: string; one: string }[] = [
  { id: 'mod', label: 'Mods', one: 'mod' },
  { id: 'resource_pack', label: 'Resource packs', one: 'resource pack' },
  { id: 'shader', label: 'Shader packs', one: 'shader pack' },
];

/** How long an answer about updates counts, in milliseconds. */
const FRESH = 10 * 60 * 1000;
const checked = new Map<string, { at: number; files: string; updates: ContentUpdate[] }>();

const key = ({ kind, file }: { kind: ContentKind; file: string }) => `${kind}/${file}`;
/** Whether something was added, removed or replaced since the last question about updates. */
const signature = (items: ContentItem[]) => items.map((item) => `${key(item)}:${item.size_bytes}`).sort().join('|');

/** What the player has added to one instance, for the page that shows it. */
export class InstanceContent {
  items: ContentItem[] | null = $state.raw(null);
  problems: ContentProblem[] = $state.raw([]);
  updates: ContentUpdate[] = $state.raw([]);
  error: string | null = $state(null);
  /** What came of the last click. */
  message: string | null = $state(null);
  checking = $state(false);
  /** The files that are being updated, and `install` while a missing mod comes. */
  readonly working = new SvelteSet<string>();
  #id: string | null = null;

  /** Show an instance's contents. Mods can also come through the file manager, so it always looks again. */
  async open(id: string | null): Promise<void> {
    if (id !== this.#id) {
      this.items = null;
      this.problems = [];
      this.updates = [];
      this.message = null;
    }
    this.#id = id;
    if (id) await this.#take(id, api.content(id));
  }

  async #take(id: string, work: Promise<ContentItem[]>): Promise<void> {
    this.error = null;
    try {
      const items = await work;
      const problems = await api.contentProblems(id);
      if (id !== this.#id) return;
      this.items = items;
      this.problems = problems;
    } catch (e) {
      if (id === this.#id) this.error = errorMessage(e);
    }
  }

  async setEnabled(item: { kind: ContentKind; file: string }, enabled: boolean): Promise<void> {
    if (this.#id) await this.#take(this.#id, api.setContentEnabled(this.#id, item, enabled));
  }

  async remove(item: ContentItem): Promise<void> {
    if (this.#id) await this.#take(this.#id, api.removeContent(this.#id, item));
  }

  updateOf(item: ContentItem): ContentUpdate | undefined {
    return this.updates.find((update) => key(update) === key(item));
  }

  isWorking(item: { kind: ContentKind; file: string }): boolean {
    return this.working.has(key(item));
  }

  /** Ask Modrinth for newer versions. By itself it only asks now and then, and stays quiet when that fails. */
  async check(byHand: boolean): Promise<void> {
    const [id, items] = [this.#id, this.items];
    if (!id || !items || this.checking) return;
    const files = signature(items);
    const known = checked.get(id);
    if (!byHand && known && known.files === files && Date.now() - known.at < FRESH) {
      this.updates = known.updates;
      return;
    }
    if (items.length === 0) return;
    this.checking = true;
    if (byHand) this.message = null;
    try {
      const updates = await api.contentUpdates(id);
      checked.set(id, { at: Date.now(), files, updates });
      if (id !== this.#id) return;
      this.updates = updates;
      if (byHand && updates.length === 0) this.message = 'Everything that Modrinth knows is up to date.';
      // It may know now what some files are.
      await this.#take(id, api.content(id));
    } catch (e) {
      if (id === this.#id && byHand) this.error = errorMessage(e);
    } finally {
      this.checking = false;
    }
  }

  async update(updates: ContentUpdate[]): Promise<void> {
    const id = this.#id;
    if (!id || this.working.size > 0) return;
    this.error = this.message = null;
    updates.forEach((update) => this.working.add(key(update)));
    try {
      const done = await api.updateContent(id, updates);
      checked.delete(id);
      if (id !== this.#id) return;
      const gone = new Set(done.map(key));
      this.updates = this.updates.filter((update) => !gone.has(key(update)));
      this.message = done.length === 1 ? `${done[0].name} is now ${done[0].to}. The old file is in the trash.` : `${done.length} files are up to date. The old ones are in the trash.`;
      await this.#take(id, api.content(id));
    } catch (e) {
      if (id === this.#id) this.error = errorMessage(e);
    } finally {
      this.working.clear();
    }
  }

  /** Do what helps against a problem, except for searching, which is another page. */
  async fix(fix: Exclude<ContentFix, { kind: 'search' }>): Promise<void> {
    const id = this.#id;
    if (!id || this.working.size > 0) return;
    if (fix.kind !== 'install') return this.setEnabled({ kind: 'mod', file: fix.file }, fix.kind === 'switch_on');
    this.error = this.message = null;
    this.working.add('install');
    try {
      const done = await api.installFromModrinth(id, 'mod', fix.project);
      if (id !== this.#id) return;
      this.message = `${done.title} ${done.version} is there now.`;
      await this.#take(id, api.content(id));
    } catch (e) {
      if (id === this.#id) this.error = errorMessage(e);
    } finally {
      this.working.clear();
    }
  }
}
