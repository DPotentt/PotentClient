// Friends and chat. The launcher's core keeps the connection; this is what it says, and which chat is open.

import { api, errorMessage, watchFriends } from './api';
import type { Chat, Friend, FriendAction, FriendsView } from './types';

const NOTHING: FriendsView = { state: 'off', reason: null, me: null, hidden: false, people: [], version: 0 };
/** Friends who are there come first. */
const ORDER = { playing: 0, online: 1, offline: 2 };

class FriendsState {
  view: FriendsView = $state.raw(NOTHING);
  /** Id of the friend whose chat is open. */
  open: string | null = $state(null);
  chat: Chat | null = $state.raw(null);
  /** Why something didn't work. */
  error: string | null = $state(null);
  /** Skins as `data:` addresses, by the id of the player. */
  skins: Record<string, string> = $state({});
  friends: Friend[] = $derived(
    this.view.people
      .filter((person) => person.relation === 'friend')
      .sort(
        (a, b) =>
          ORDER[a.presence.state] - ORDER[b.presence.state] || (b.last?.id ?? 0) - (a.last?.id ?? 0) || a.name.localeCompare(b.name),
      ),
  );
  asking: Friend[] = $derived(this.view.people.filter((person) => person.relation === 'asking'));
  asked: Friend[] = $derived(this.view.people.filter((person) => person.relation === 'asked'));
  blocked: Friend[] = $derived(this.view.people.filter((person) => person.relation === 'blocked'));
  /** For the number next to the name of the page. */
  news: number = $derived(this.asking.length + this.friends.reduce((sum, friend) => sum + friend.unread, 0));
  partner: Friend | null = $derived(this.friends.find((friend) => friend.id === this.open) ?? null);
  #asked = new Set<string>();

  start(): void {
    watchFriends((view) => {
      const before = this.view;
      this.view = view;
      if (before.me !== view.me || !this.partner) {
        this.close();
      } else if (view.state === 'online') {
        const last = (of: FriendsView) => of.people.find((person) => person.id === this.open)?.last?.id;
        if (before.state !== 'online' || last(before) !== last(view)) void this.#load(false);
      }
      for (const { id } of view.people) this.#loadSkin(id);
    }).catch((e) => (this.error = errorMessage(e)));
  }

  #loadSkin(id: string) {
    if (this.#asked.has(id)) return;
    this.#asked.add(id);
    // Only a picture. Until it is there, the first letter of the name is shown.
    api.friendSkin(id).then(
      (picture) => picture && (this.skins[id] = picture),
      () => setTimeout(() => this.#asked.delete(id), 60_000),
    );
  }

  close(): void {
    this.open = null;
    this.chat = null;
  }

  show(id: string): void {
    this.error = null;
    if (this.open === id) return;
    this.open = id;
    this.chat = null;
    void this.#load(false);
  }

  older = () => this.#load(true);

  async #load(more: boolean): Promise<void> {
    const id = this.open;
    if (!id) return;
    await this.#try(async () => {
      const chat = await api.friendChat(id, more);
      // Another one can be open by now, and an answer that took longer can be older.
      const newest = (of: Chat | null) => of?.messages.at(-1)?.id ?? 0;
      if (this.open === id && newest(chat) >= newest(this.chat)) this.chat = chat;
    });
  }

  /** Whether it worked. */
  async #try(work: () => Promise<void>): Promise<boolean> {
    this.error = null;
    try {
      await work();
      return true;
    } catch (e) {
      this.error = errorMessage(e);
      return false;
    }
  }

  act = (action: FriendAction) => this.#try(() => api.changeFriends(action));

  send(text: string): Promise<boolean> {
    const to = this.open;
    if (!to) return Promise.resolve(false);
    return this.#try(async () => {
      await api.sendToFriend(to, text);
      if (this.open === to) this.chat = await api.friendChat(to, false);
    });
  }
}

export const friendsState = new FriendsState();

/** What a friend does, in words. */
export function doing({ presence }: Friend): string {
  if (presence.state === 'playing') return `Playing ${presence.version}`;
  return presence.state === 'online' ? 'Online' : 'Offline';
}
