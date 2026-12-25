// Potent+. The launcher's core follows the server; this is what it says, and the player's own pictures.

import { api, errorMessage, watchPlus } from './api';
import { readPicture } from './picture';
import type { Perk, Place, PlusAction, PlusView } from './types';

const NOTHING: PlusView = {
  available: false,
  offer: null,
  colours: [],
  me: null,
  member: false,
  colour: null,
  status: null,
  perks: [],
  title: null,
  launcher: null,
  version: 0,
};
/** Leads into our server on Discord, wherever that is at the moment. */
const DISCORD = 'https://potentclient.com/discord';
/** The code of everything of ours that runs on the player's computer. */
export const GITHUB = 'https://github.com/DPotentt/PotentClient';
export const YOUTUBE = 'https://www.youtube.com/@PotentClient';
/** How often the server is asked while the player pays or connects Discord, and for how long. */
const ASK_EVERY = 5000;
const PATIENCE = 20 * 60 * 1000;
const LINK_TIME = 15 * 60 * 1000;

class PlusState {
  view: PlusView = $state.raw(NOTHING);
  error: string | null = $state(null);
  pictureError: string | null = $state(null);
  busy = $state(false);
  /** Discord's page is open, where the player says yes. */
  linking = $state(false);
  /** PayPal's page is open. */
  paying = $state(false);
  /** The player's own backgrounds as `data:` addresses, as long as they may use them. */
  pictures: Record<Place, string | null> = $state.raw({ title: null, launcher: null });
  #shown: Record<Place, number | null> = { title: null, launcher: null };
  #asking: ReturnType<typeof setTimeout> | undefined;

  start(): void {
    watchPlus((view) => {
      if (view.me !== this.view.me) {
        this.#stopAsking();
      }
      this.view = view;
      if (view.member && this.paying) {
        this.paying = false;
      }
      if (view.status?.discord) this.linking = false;
      for (const place of ['title', 'launcher'] as const) void this.#load(place);
    }).catch((e) => (this.error = errorMessage(e)));
  }

  /** The way into our server on Discord. */
  get invite(): string {
    return this.view.offer?.invite ?? DISCORD;
  }

  /** There is an account to connect with Discord, and it isn't yet. */
  get canLink(): boolean {
    return !!this.view.offer?.discord && !!this.view.me && !this.view.status?.discord;
  }

  may = (perk: Perk) => this.view.perks.includes(perk);

  async #load(place: Place) {
    const changed = this.may(place) ? this.view[place] : null;
    if (this.#shown[place] === changed) return;
    this.#shown[place] = changed;
    const picture = changed === null ? null : await api.picture(place).catch(() => null);
    if (this.#shown[place] === changed) this.pictures = { ...this.pictures, [place]: picture };
  }

  /** Whether it worked. */
  async #try(work: () => Promise<void>): Promise<boolean> {
    this.error = null;
    this.busy = true;
    try {
      await work();
      return true;
    } catch (e) {
      this.error = errorMessage(e);
      return false;
    } finally {
      this.busy = false;
    }
  }

  check = (signIn: boolean) => this.#try(() => api.checkPlus(signIn));

  act = (action: PlusAction) =>
    this.#try(async () => {
      await api.changePlus(action);
    });

  /** Open Discord's page in the browser, and notice when the player has said yes. */
  async connectDiscord(): Promise<void> {
    if (!(await this.act({ do: 'link_discord' }))) return;
    this.linking = true;
    this.#askUntilDone(LINK_TIME);
  }

  async subscribe(): Promise<void> {
    if (!(await this.act({ do: 'subscribe' }))) return;
    this.paying = true;
    this.#askUntilDone(PATIENCE);
  }

  #askUntilDone(patience: number) {
    clearTimeout(this.#asking);
    const end = Date.now() + patience;
    const ask = async () => {
      await api.checkPlus(false).catch(() => {});
      if (!this.paying && !this.linking) return;
      if (Date.now() > end) {
        this.#stopAsking();
      } else this.#asking = setTimeout(ask, ASK_EVERY);
    };
    this.#asking = setTimeout(ask, ASK_EVERY);
  }

  #stopAsking() {
    clearTimeout(this.#asking);
    this.paying = this.linking = false;
  }

  async setPicture(place: Place, file: Blob | null): Promise<boolean> {
    this.pictureError = null;
    try {
      const picture = file && (await readPicture(file, place));
      // The same second can have two pictures.
      this.#shown[place] = null;
      await api.setPicture(place, picture);
      return true;
    } catch (e) {
      this.pictureError = errorMessage(e);
      return false;
    }
  }
}

export const plusState = new PlusState();
