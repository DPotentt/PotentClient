<script lang="ts">
  import { api, errorMessage } from './api';
  import DiscordLink from './DiscordLink.svelte';
  import Icon from './Icon.svelte';
  import SkinFace from './SkinFace.svelte';
  import { GITHUB, plusState } from './plus.svelte';
  import { accountsState, gameState } from './state.svelte';

  /** Where Microsoft lists the apps that may use an account. */
  const CONSENT_PAGE = 'https://account.live.com/consent/Manage';

  let dialog = $state<HTMLDialogElement>();
  let leaving = $state<string | null>(null);
  let linkError = $state<string | null>(null);
  let timer: ReturnType<typeof setTimeout> | undefined;
  const accounts = $derived(accountsState.view?.accounts ?? []);

  $effect(() => {
    if (!dialog) return;
    if (accountsState.dialogOpen && !dialog.open) dialog.showModal();
    else if (!accountsState.dialogOpen && dialog.open) dialog.close();
  });

  /** The first press asks, the second one signs out. */
  function signOut(id: string) {
    clearTimeout(timer);
    if (leaving === id) {
      leaving = null;
      void accountsState.signOut(id);
      return;
    }
    leaving = id;
    timer = setTimeout(() => (leaving = null), 4000);
  }

  function openConsentPage() {
    linkError = null;
    api.openLink(CONSENT_PAGE).catch((e) => (linkError = errorMessage(e)));
  }
</script>

<dialog bind:this={dialog} onclose={() => (accountsState.dialogOpen = false)} aria-labelledby="accounts-title">
  <header>
    <h2 id="accounts-title">Accounts</h2>
    <button class="ghost icon" onclick={() => dialog?.close()} aria-label="Close" title="Close"><Icon name="close" /></button>
  </header>

  {#if accountsState.error}<p class="note bad" role="alert">{accountsState.error}</p>{/if}
  {#if accountsState.view?.notice}<p class="note warn">{accountsState.view.notice}</p>{/if}

  {#if accounts.length > 0}
    <ul>
      {#each accounts as account (account.id)}
        {const active = $derived(account.id === accountsState.view?.active)}
        <li class={{ active }}>
          <button
            class="choose"
            onclick={() => (account.needs_sign_in ? accountsState.signIn() : accountsState.select(account.id))}
            disabled={active && !account.needs_sign_in}
            aria-pressed={active}
          >
            <SkinFace {account} size={40} />
            <span class="who">
              <strong>{account.name}</strong>
              {#if account.needs_sign_in}
                <span class="warn">Click to sign in again</span>
              {:else}
                <span>{active ? 'Plays now' : 'Switch to this account'}</span>
              {/if}
            </span>
          </button>
          <button
            class={['ghost', 'out', { sure: leaving === account.id }]}
            onclick={() => signOut(account.id)}
            aria-label="Sign out {account.name}"
          >
            <Icon name="leave" size={16} />
            {leaving === account.id ? 'Really sign out?' : 'Sign out'}
          </button>
        </li>
      {/each}
    </ul>
  {/if}

  {#if accountsState.signingIn}
    <div class="waiting" role="status">
      <span class="spinner" aria-hidden="true"></span>
      <div>
        <strong>Sign in in your browser</strong>
        <p class="muted">Microsoft's page has opened there. The launcher continues by itself when you are done.</p>
        <div class="actions">
          <button onclick={() => accountsState.signIn()}>Open the page again</button>
          <button class="ghost" onclick={() => accountsState.cancelSignIn()}>Cancel</button>
        </div>
      </div>
    </div>
  {:else}
    <button class="primary add" onclick={() => accountsState.signIn()}>
      <Icon name={accounts.length > 0 ? 'plus' : 'user'} />
      {accounts.length > 0 ? 'Add another account' : 'Sign in with Microsoft'}
    </button>
  {/if}

  {#if accountsState.active && plusState.view.offer?.discord}
    <section class="discord">
      <Icon name="discord" size={24} />
      <div>
        <strong>Discord</strong>
        <p class="muted">Shows our bot in the Potent Client server that {accountsState.active.name} is you.</p>
        <DiscordLink />
        {#if plusState.error}<p class="warn" role="alert">{plusState.error}</p>{/if}
      </div>
    </section>
  {/if}

  <footer>
    <Icon name="shield" size={20} />
    <p>
      You sign in on Microsoft's own page, so the launcher never sees your password. The sign-in is kept in your
      system's secure storage, and signing out deletes it. You can also
      <button class="link" onclick={openConsentPage}>take back Potent Client's access</button> at Microsoft at any time.
      Don't take our word for it: <button class="link" onclick={() => gameState.run(api.openLink(GITHUB))}>read the code on GitHub</button>.
      {#if linkError}<span class="warn">{linkError}</span>{/if}
    </p>
  </footer>
</dialog>

<style>
  .discord {
    display: flex;
    gap: 14px;
    padding: 14px 16px;
    border: 1px solid var(--border);
    border-radius: 10px;
  }

  .discord > div {
    flex: 1;
  }

  .discord p {
    margin-bottom: 10px;
    font-size: 13px;
  }

  dialog {
    width: min(480px, calc(100vw - 48px));
    max-height: calc(100vh - 48px);
    padding: 22px 24px 20px;
    border: 1px solid var(--border);
    border-radius: 12px;
    color: var(--text);
    background: var(--surface);
  }

  dialog[open] {
    display: flex;
    flex-direction: column;
    gap: 14px;
    animation: open 0.22s var(--ease);
  }

  dialog::backdrop {
    background: rgba(14, 5, 32, 0.78);
  }

  @keyframes open {
    from {
      opacity: 0;
      transform: translateY(10px) scale(0.985);
    }
  }

  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  h2 {
    font-size: 20px;
    font-weight: 700;
    letter-spacing: -0.01em;
  }

  .icon {
    display: inline-flex;
    padding: 6px;
    margin-right: -6px;
  }

  ul {
    display: flex;
    flex-direction: column;
    gap: 8px;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  li {
    display: flex;
    align-items: center;
    gap: 6px;
    padding-right: 8px;
    border-radius: 10px;
    background: var(--surface-2);
    border: 1px solid var(--border);
  }

  li.active {
    border-color: rgba(168, 85, 247, 0.55);
    background: var(--accent-soft);
  }

  .choose {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 12px;
    border: none;
    border-radius: 8px;
    background: none;
    text-align: left;
  }

  .choose:disabled {
    opacity: 1;
    cursor: default;
  }

  .who {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.35;
  }

  .who strong {
    font-size: 14.5px;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .who span {
    font-size: 12px;
    color: var(--muted);
  }

  .who .warn,
  footer .warn {
    color: var(--warn);
  }

  .out {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    flex-shrink: 0;
    font-size: 13px;
  }

  .out.sure {
    color: var(--danger);
    background: var(--danger-soft);
  }

  .add {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 9px;
    height: 44px;
    border-radius: 8px;
  }

  .waiting {
    display: flex;
    gap: 14px;
    padding: 14px 16px;
    border-radius: 10px;
    background: var(--surface-2);
    border: 1px solid var(--border);
  }

  .waiting p {
    margin: 2px 0 10px;
    font-size: 13px;
  }

  .actions {
    display: flex;
    gap: 8px;
  }

  .spinner {
    width: 20px;
    height: 20px;
    flex-shrink: 0;
    margin-top: 2px;
    border-radius: 50%;
    border: 2.5px solid rgba(192, 132, 252, 0.25);
    border-top-color: var(--accent-bright);
    animation: turn 0.9s linear infinite;
  }

  @keyframes turn {
    to {
      transform: rotate(360deg);
    }
  }

  footer {
    display: flex;
    gap: 11px;
    padding-top: 2px;
    font-size: 12px;
    line-height: 1.5;
    color: var(--muted);
  }

  footer :global(svg) {
    flex-shrink: 0;
    color: var(--accent-bright);
  }

  .link {
    padding: 0;
    border: none;
    background: none;
    color: var(--accent-bright);
  }

  .link:hover:not(:disabled) {
    background: none;
    text-decoration: underline;
  }
</style>
