<script lang="ts">
  import { tick } from 'svelte';
  import { friendsState, doing } from '../lib/friends.svelte';
  import Icon from '../lib/Icon.svelte';
  import SkinFace from '../lib/SkinFace.svelte';
  import { accountsState, confirmState, nav, settingsState } from '../lib/state.svelte';
  import Switch from '../lib/Switch.svelte';
  import type { ChatMessage, Friend } from '../lib/types';

  const LONGEST = 500;
  /** Messages of the same person that are closer together than this belong together. */
  const TOGETHER = 5 * 60 * 1000;

  let wanted = $state('');
  let adding = $state(false);
  let added = $state<string | null>(null);
  let text = $state('');
  let sending = $state(false);
  let showBlocked = $state(false);
  let list = $state<HTMLElement>();
  let field = $state<HTMLTextAreaElement>();
  let focused = $state(document.hasFocus());

  const view = $derived(friendsState.view);
  const partner = $derived(friendsState.partner);
  const chat = $derived(friendsState.chat);
  const online = $derived(view.state === 'online');
  const visible = $derived(nav.page === 'friends' && focused);

  // Whoever looks at a chat has seen what is new in it.
  $effect(() => {
    if (visible && online && partner && partner.unread > 0 && chat) void friendsState.act({ do: 'read', with: partner.id });
  });

  // New messages are followed, unless the player has scrolled up to read old ones.
  let shown = { id: '', last: 0, first: 0 };
  $effect.pre(() => {
    const now = { id: friendsState.open ?? '', last: chat?.messages.at(-1)?.id ?? 0, first: chat?.messages[0]?.id ?? 0 };
    const before = shown;
    shown = now;
    if (!list || !chat) return;
    const element = list;
    const below = element.scrollHeight - element.scrollTop - element.clientHeight;
    const mine = chat.messages.at(-1)?.from === view.me;
    const follow = before.id !== now.id || before.last === 0 || (before.last !== now.last && (below < 80 || mine));
    const older = before.id === now.id && now.first < before.first;
    void tick().then(() => {
      if (follow) element.scrollTop = element.scrollHeight;
      else if (older) element.scrollTop = element.scrollHeight - element.clientHeight - below;
    });
  });

  async function add(event: SubmitEvent) {
    event.preventDefault();
    const name = wanted.trim();
    if (!name || adding) return;
    adding = true;
    added = null;
    if (await friendsState.act({ do: 'add', name })) {
      added = name;
      wanted = '';
    }
    adding = false;
  }

  async function send() {
    const what = text.trim();
    if (!what || sending || what.length > LONGEST) return;
    sending = true;
    if (await friendsState.send(what)) text = '';
    sending = false;
    await tick();
    field?.focus();
  }

  function typed(event: KeyboardEvent) {
    if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
      event.preventDefault();
      void send();
    }
  }

  function open(friend: Friend) {
    if (friendsState.open !== friend.id) text = '';
    friendsState.show(friend.id);
    void tick().then(() => field?.focus());
  }

  async function remove(friend: Friend) {
    const question = { title: `Remove ${friend.name}?`, text: 'Your chat is deleted for both of you.', action: 'Remove' };
    if (await confirmState.ask(question, true)) await friendsState.act({ do: 'remove', id: friend.id });
  }

  async function block(friend: Friend) {
    const text = `${friend.name} can't write to you or ask you any more, and isn't told. Your chat is deleted for both of you.`;
    const question = { title: `Block ${friend.name}?`, text, action: 'Block' };
    if (await confirmState.ask(question, true)) await friendsState.act({ do: 'block', id: friend.id });
  }

  async function report(friend: Friend) {
    const text = `The people behind Potent Client get to read the last 50 messages of this chat. ${friend.name} is blocked and isn't told, and your chat is deleted for both of you.`;
    const question = { title: `Report ${friend.name}?`, text, action: 'Report and block' };
    if (await confirmState.ask(question, true)) await friendsState.act({ do: 'report', id: friend.id });
  }

  const turnOn = () => settingsState.update((settings) => (settings.launcher.friends = true)).catch((e) => (friendsState.error = String(e)));

  const day = (at: number) => new Date(at).toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' });
  const time = (at: number) => new Date(at).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' });
  const newDay = (messages: ChatMessage[], i: number) => i === 0 || day(messages[i - 1].at) !== day(messages[i].at);
  const continues = (messages: ChatMessage[], i: number) =>
    !newDay(messages, i) && messages[i - 1].from === messages[i].from && messages[i].at - messages[i - 1].at < TOGETHER;
</script>

<svelte:window onfocus={() => (focused = true)} onblur={() => (focused = false)} />

{#snippet face(friend: Friend, size: number)}
  <span class="face">
    <SkinFace account={friend} address={friendsState.skins[friend.id] ?? null} {size} />
    {#if friend.relation === 'friend'}<span class={['dot', friend.presence.state]}></span>{/if}
  </span>
{/snippet}

{#if view.state === 'unavailable' || view.state === 'off' || view.state === 'no_account'}
  <div class="empty">
    <div class="card welcome">
      <span class="sign"><Icon name="users" size={34} /></span>
      <h1>Friends</h1>
      {#if view.state === 'unavailable'}
        <p class="muted">The friends server isn't online yet. This page starts to work with an update once it is.</p>
      {:else if view.state === 'no_account'}
        <p class="muted">Your friends belong to your Minecraft account. Sign in to see them.</p>
        <button class="primary" onclick={() => (accountsState.dialogOpen = true)}>Sign in</button>
      {:else}
        <p class="muted">See when friends with Potent Client are playing, and chat with them here and in the game.</p>
        <ul>
          <li>Only friends can write to you, and you choose who that is.</li>
          <li>Friends see which version you play, never on which server.</li>
          <li>Our server keeps your player name, your friends and your messages of the last 30 days. Messages aren't end-to-end encrypted.</li>
        </ul>
        <button class="primary" onclick={turnOn}>Turn on friends</button>
      {/if}
      {#if friendsState.error}<p class="note bad">{friendsState.error}</p>{/if}
    </div>
  </div>
{:else}
  <div class="friends">
    <aside class="card">
      <form onsubmit={add}>
        <input type="text" bind:value={wanted} placeholder="Add a friend by name" aria-label="Player name" maxlength="25" spellcheck="false" autocomplete="off" disabled={!online} />
        <button class="primary icon" disabled={!online || adding || !wanted.trim()} title="Send a request" aria-label="Send a request"><Icon name="plus" size={18} /></button>
      </form>
      {#if added}<p class="note">You asked {added}.</p>{/if}
      {#if view.state !== 'online' && accountsState.active?.needs_sign_in}
        <p class="note warn again">Microsoft asks you to sign in again. <button onclick={() => (accountsState.dialogOpen = true)}>Sign in</button></p>
      {:else if view.state === 'offline'}
        <p class="note warn">{view.reason ?? 'There is no connection.'} Trying again…</p>
      {:else if view.state === 'connecting'}
        <p class="note">Connecting…</p>
      {/if}
      {#if friendsState.error && !partner}<p class="note bad" role="alert">{friendsState.error}</p>{/if}

      <div class="people">
        {#if friendsState.asking.length > 0}
          <h2>Want to be your friend</h2>
          {#each friendsState.asking as person (person.id)}
            <div class="person">
              {@render face(person, 34)}
              <strong class="name">{person.name}</strong>
              <button class="primary icon" title="Accept" aria-label="Accept {person.name}" disabled={!online} onclick={() => friendsState.act({ do: 'accept', id: person.id })}><Icon name="check" size={16} /></button>
              <button class="icon" title="Decline" aria-label="Decline {person.name}" disabled={!online} onclick={() => friendsState.act({ do: 'remove', id: person.id })}><Icon name="close" size={16} /></button>
              <button class="icon" title="Block" aria-label="Block {person.name}" disabled={!online} onclick={() => block(person)}><Icon name="ban" size={16} /></button>
              <button class="icon" title="Report" aria-label="Report {person.name}" disabled={!online} onclick={() => report(person)}><Icon name="flag" size={16} /></button>
            </div>
          {/each}
        {/if}

        <h2 hidden={!online && friendsState.friends.length === 0}>Friends{friendsState.friends.length > 0 ? ` · ${friendsState.friends.length}` : ''}</h2>
        {#each friendsState.friends as friend (friend.id)}
          <button class={['person', 'friend', { active: friendsState.open === friend.id }]} aria-current={friendsState.open === friend.id ? 'true' : undefined} onclick={() => open(friend)}>
            {@render face(friend, 38)}
            <span class="about">
              <strong class="name">{friend.name}</strong>
              <span class={['line', { new: friend.unread > 0 }]}>
                {#if friend.unread > 0 && friend.last}{friend.last.text}{:else}{doing(friend)}{/if}
              </span>
            </span>
            {#if friend.unread > 0}<span class="unread">{friend.unread > 99 ? '99+' : friend.unread}</span>{/if}
          </button>
        {:else}
          <p class="muted hint" hidden={!online}>Nobody yet. Your friends need Potent Client too, with friends turned on.</p>
        {/each}

        {#if friendsState.asked.length > 0}
          <h2>You asked</h2>
          {#each friendsState.asked as person (person.id)}
            <div class="person">
              {@render face(person, 34)}
              <strong class="name">{person.name}</strong>
              <button class="icon" title="Take back" aria-label="Take back the request to {person.name}" disabled={!online} onclick={() => friendsState.act({ do: 'remove', id: person.id })}><Icon name="close" size={16} /></button>
            </div>
          {/each}
        {/if}

        {#if friendsState.blocked.length > 0}
          <button class="ghost blocked" aria-expanded={showBlocked} onclick={() => (showBlocked = !showBlocked)}>Blocked · {friendsState.blocked.length}</button>
          {#if showBlocked}
            {#each friendsState.blocked as person (person.id)}
              <div class="person">
                {@render face(person, 34)}
                <strong class="name">{person.name}</strong>
                <button disabled={!online} onclick={() => friendsState.act({ do: 'unblock', id: person.id })}>Unblock</button>
              </div>
            {/each}
          {/if}
        {/if}
      </div>

      <div class="hide">
        <span>Look offline</span>
        <Switch label="Look offline" checked={view.hidden} disabled={!online} onchange={(hidden) => friendsState.act({ do: 'hide', hidden })} />
      </div>
    </aside>

    <section class="card chat" aria-label="Chat">
      {#if partner}
        <header>
          {@render face(partner, 40)}
          <span class="about">
            <strong class="name big">{partner.name}</strong>
            <span class="line">{doing(partner)}</span>
          </span>
          <button class="icon" title="Remove from friends" aria-label="Remove {partner.name}" disabled={!online} onclick={() => remove(partner)}><Icon name="trash" size={17} /></button>
          <button class="icon" title="Block" aria-label="Block {partner.name}" disabled={!online} onclick={() => block(partner)}><Icon name="ban" size={17} /></button>
          <button class="icon" title="Report" aria-label="Report {partner.name}" disabled={!online} onclick={() => report(partner)}><Icon name="flag" size={17} /></button>
        </header>

        <div class="messages" bind:this={list} role="log" aria-live="polite">
          {#if chat}
            {#if !chat.whole}<button class="ghost older" onclick={friendsState.older}>Show older messages</button>{/if}
            {#each chat.messages as message, i (message.id)}
              {#if newDay(chat.messages, i)}<p class="day">{day(message.at)}</p>{/if}
              <div class={['message', { mine: message.from === view.me, continues: continues(chat.messages, i) }]}>
                <p title={time(message.at)}>{message.text}</p>
                {#if !(i + 1 < chat.messages.length && continues(chat.messages, i + 1))}<span class="time">{time(message.at)}</span>{/if}
              </div>
            {:else}
              <p class="muted middle">This is the beginning of your chat with {partner.name}.</p>
            {/each}
          {/if}
        </div>

        {#if friendsState.error}<p class="note bad" role="alert">{friendsState.error}</p>{/if}
        <form class="write" onsubmit={(event) => (event.preventDefault(), void send())}>
          <textarea bind:this={field} bind:value={text} rows="1" maxlength={LONGEST} placeholder={online ? `Write to ${partner.name}` : 'No connection'} aria-label="Message" onkeydown={typed}></textarea>
          {#if text.length > LONGEST - 100}<span class="faint count">{LONGEST - text.length}</span>{/if}
          <button class="primary icon" disabled={!online || sending || !text.trim()} title="Send" aria-label="Send"><Icon name="send" size={18} /></button>
        </form>
      {:else}
        <div class="nobody">
          <span class="sign"><Icon name="users" size={34} /></span>
          <p class="muted">{friendsState.friends.length > 0 ? 'Choose a friend to chat with.' : online ? 'Add a friend by their player name to get started.' : 'Your friends show up here once there is a connection.'}</p>
        </div>
      {/if}
    </section>
  </div>
{/if}

<style>
  .card {
    border: 1px solid var(--border);
    background: var(--surface);
    border-radius: var(--radius-lg);
  }

  .empty {
    height: 100%;
    display: grid;
    place-items: center;
    padding: 20px;
    overflow-y: auto;
  }

  .welcome {
    max-width: 500px;
    padding: 34px 38px;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 14px;
    text-align: center;
  }

  .welcome h1 {
    font: 700 34px var(--font);
  }

  .welcome ul {
    margin: 0;
    padding-left: 18px;
    display: flex;
    flex-direction: column;
    gap: 7px;
    text-align: left;
    font-size: 13px;
    color: var(--muted);
  }

  .welcome .primary {
    padding: 11px 26px;
    border-radius: 8px;
  }

  .sign {
    display: grid;
    place-items: center;
    width: 68px;
    height: 68px;
    border-radius: 12px;
    background: var(--surface-2);
    color: var(--accent-bright);
  }

  .friends {
    height: 100%;
    max-width: 1180px;
    margin: 0 auto;
    padding: 10px 32px 22px;
    display: grid;
    grid-template-columns: 300px minmax(0, 1fr);
    gap: 16px;
  }

  aside,
  .chat {
    min-height: 0;
    display: flex;
    flex-direction: column;
  }

  aside {
    gap: 10px;
    padding: 14px 14px 0;
  }

  aside form {
    display: flex;
    gap: 8px;
  }

  aside input {
    flex: 1;
    min-width: 0;
  }

  .icon {
    display: inline-grid;
    place-items: center;
    flex-shrink: 0;
    width: 34px;
    height: 34px;
    padding: 0;
  }

  .people {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    display: flex;
    flex-direction: column;
    gap: 3px;
    margin: 0 -8px;
    padding: 0 8px 8px;
  }

  h2 {
    margin: 10px 4px 5px;
    font-size: 12px;
    font-weight: 700;
    color: var(--muted);
  }

  .person {
    display: flex;
    align-items: center;
    gap: 9px;
    padding: 6px;
    border-radius: 8px;
  }

  .person .icon {
    width: 30px;
    height: 30px;
  }

  .friend {
    width: 100%;
    border-color: transparent;
    background: transparent;
    text-align: left;
  }

  .friend.active {
    background: var(--surface-2) !important;
    border-color: rgba(168, 85, 247, 0.4);
  }

  .face {
    position: relative;
    display: inline-grid;
    flex-shrink: 0;
  }

  .dot {
    position: absolute;
    right: -3px;
    bottom: -3px;
    width: 13px;
    height: 13px;
    border: 2.5px solid #171023;
    border-radius: 50%;
    background: #6f6881;
  }

  .dot.online {
    background: #fff;
  }

  .dot.playing {
    background: var(--accent);
  }

  .about {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    line-height: 1.35;
  }

  .name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-size: 13.5px;
  }

  .name.big {
    font-size: 16px;
  }

  .line {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-size: 12px;
    color: var(--muted);
  }

  .line.new {
    color: var(--text);
    font-weight: 700;
  }

  .unread {
    min-width: 20px;
    padding: 0 6px;
    border-radius: 7px;
    background: var(--fill);
    color: #fff;
    font-size: 11.5px;
    font-weight: 700;
    line-height: 20px;
    text-align: center;
  }

  .again {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  .again button {
    flex-shrink: 0;
  }

  .hint {
    padding: 4px;
    font-size: 13px;
  }

  .blocked {
    align-self: flex-start;
    margin-top: 8px;
    padding: 4px;
    font-size: 12px;
    font-weight: 700;
  }

  .hide {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin: 0 -14px;
    padding: 11px 16px;
    border-top: 1px solid var(--border);
    font-size: 13px;
  }

  header {
    display: flex;
    align-items: center;
    gap: 11px;
    padding: 13px 16px;
    border-bottom: 1px solid var(--border);
  }

  .messages {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    display: flex;
    flex-direction: column;
    gap: 9px;
    padding: 16px 18px;
  }

  /* A short chat stands at the bottom, next to the text field. */
  .messages > :first-child {
    margin-top: auto;
  }

  .older {
    align-self: center;
    font-size: 12.5px;
  }

  .day {
    align-self: center;
    margin-block: 6px 2px;
    font-size: 12px;
    color: var(--faint);
  }

  .message {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 3px;
    max-width: 74%;
  }

  .message.continues {
    margin-top: -6px;
  }

  .message p {
    padding: 8px 13px;
    border-radius: 5px 15px 15px 15px;
    background: var(--surface-2);
    overflow-wrap: anywhere;
    user-select: text;
  }

  .message.mine {
    align-self: flex-end;
    align-items: flex-end;
  }

  .message.mine p {
    border-radius: 15px 5px 15px 15px;
    background: #6d28d9;
    color: #fff;
  }

  .time {
    padding: 0 4px;
    font-size: 11px;
    color: var(--faint);
  }

  .middle {
    margin: auto;
  }

  .chat > .note {
    margin: 0 14px;
  }

  .write {
    display: flex;
    align-items: flex-end;
    gap: 9px;
    padding: 12px 14px 14px;
  }

  .write .icon {
    width: 42px;
    height: 42px;
    border-radius: 8px;
  }

  textarea {
    flex: 1;
    min-width: 0;
    max-height: 130px;
    padding: 10px 13px;
    border-radius: 8px;
    resize: none;
    field-sizing: content;
  }

  .count {
    align-self: center;
    font-size: 12px;
  }

  .nobody {
    margin: auto;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 14px;
    padding: 24px;
    text-align: center;
  }

  @media (max-width: 980px) {
    .friends {
      grid-template-columns: 250px minmax(0, 1fr);
      padding-inline: 18px;
    }
  }
</style>
