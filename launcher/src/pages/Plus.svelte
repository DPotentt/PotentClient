<script lang="ts">
  import { api, errorMessage } from '../lib/api';
  import DiscordLink from '../lib/DiscordLink.svelte';
  import { formatDate } from '../lib/format';
  import Icon, { type IconName } from '../lib/Icon.svelte';
  import Logo from '../lib/Logo.svelte';
  import { plusState } from '../lib/plus.svelte';
  import { accountsState, confirmState, nav } from '../lib/state.svelte';
  import type { BottleColour, Perk } from '../lib/types';

  const view = $derived(plusState.view);
  const offer = $derived(view.offer);
  const status = $derived(view.status);
  const player = $derived(accountsState.active);
  const free = (perk: Perk) => offer?.free.includes(perk) ?? false;
  const own = $derived(view.colours.find((colour) => colour.id === view.colour));
  const months = $derived(status?.months ?? 0);
  const until = $derived(status?.until ? formatDate(new Date(status.until).toISOString()) : null);
  const forEverybody = 'Free for everybody';

  // What the player sees here should be true now, not ten minutes ago.
  $effect(() => {
    if (nav.page === 'plus' && view.available && view.me) void api.checkPlus(false).catch(() => {});
  });

  const open = (colour: BottleColour) => view.member && (!status || colour.months <= Math.max(1, months));
  const when = (colour: BottleColour) => (colour.months === 1 ? 'From the start' : `From month ${colour.months}`);

  const openTerms = () => api.openLink('https://potentclient.com/terms').catch((e) => (plusState.error = errorMessage(e)));

  async function cancel() {
    const text = `You keep Potent+ until ${until ?? 'the end of what you have paid'}, and nothing is charged after that. Then the modules that you made with it stop working. They and your months wait for you in case you come back.`;
    if (await confirmState.ask({ title: 'Cancel Potent+?', text, action: 'Cancel Potent+' }, true)) await plusState.act({ do: 'cancel' });
  }
</script>

{#snippet perk(icon: IconName, title: string, text: string, everybody = false)}
  <div class="perk">
    <span class="sign"><Icon name={icon} size={20} /></span>
    <div>
      <strong>{title}</strong>
      <p class="muted">{text}</p>
      {#if everybody}<p class="everybody">{forEverybody}</p>{/if}
    </div>
  </div>
{/snippet}

<div class="page">
  <div class="page-inner">
    <section class="hero">
      <div class="words">
        {#if view.member}
          <span class="eyebrow">Thank you</span>
          <h1>You have <b>Potent+</b></h1>
          {#if status}
            <p class="big muted">
              {months === 1 ? 'Your first month' : `${months} months so far`}{#if until}{status.renews ? `, the next payment is around ${until}` : `, until ${until}`}{/if}.
            </p>
            {#if status.renews}
              <button onclick={cancel} disabled={plusState.busy}>Cancel subscription</button>
            {:else if offer?.on_sale}
              <button class="primary" onclick={() => plusState.subscribe()} disabled={plusState.busy}>Keep it for {offer.price} a month</button>
            {/if}
          {:else}
            <button onclick={() => plusState.check(true)} disabled={plusState.busy}>Show my subscription</button>
          {/if}
        {:else}
          <span class="eyebrow">Potent+</span>
          <h1>Fill <b>your bottle</b></h1>
          <p class="big muted">Extras for you, and you help Potent Client to go on.</p>
          {#if !view.available || !offer}
            <p class="note">{view.available ? "The server doesn't answer right now. The launcher keeps trying." : 'Potent+ comes later. This is what will be in it.'}</p>
          {:else if !offer.on_sale}
            <p class="note">Potent+ isn't on sale yet.</p>
          {:else if !player}
            <button class="primary buy" onclick={() => (accountsState.dialogOpen = true)}>Sign in first</button>
          {:else}
            <button class="primary buy" onclick={() => plusState.subscribe()} disabled={plusState.busy}>Get Potent+ for {offer.price} a month</button>
            {#if plusState.paying || status?.waiting}
              <p class="muted" role="status">Pay on PayPal's page in your browser. This page changes by itself once the money has arrived.</p>
            {:else}
              <p class="muted small">
                You pay with PayPal in your browser. It renews every month until you cancel, which you can do right here.
                <button class="link" onclick={() => openTerms()}>Terms and refunds</button>
              </p>
            {/if}
            {#if !status}<button class="link" onclick={() => plusState.check(true)} disabled={plusState.busy}>I have Potent+ already</button>{/if}
          {/if}
        {/if}
        {#if offer?.on_sale && offer.test}<p class="note" role="status">This is a test. PayPal only takes pretend money here, and what you get ends when Potent+ goes on sale.</p>{/if}
        {#if plusState.error}<p class="note bad" role="alert">{plusState.error}</p>{/if}
      </div>
      <div class="bottle"><Logo size={210} liquid={own?.hex ?? '#a855f7'} star={own && own.id !== 'purple' ? own.hex : '#c084fc'} /></div>
    </section>

    <section class="panel">
      <h2>Your bottle in the game</h2>
      <p class="muted">Next to your name, everybody with Potent Client sees it. The longer you stay, the more colours there are; the months don't have to be in a row.</p>
      {#if free('bottle') && !view.member}<p class="everybody">{forEverybody} in purple</p>{/if}
      <div class="colours">
        {#each view.colours as colour (colour.id)}
          <button
            class={['colour', { active: view.member && view.colour === colour.id, closed: !open(colour) }]}
            disabled={!open(colour) || plusState.busy}
            aria-pressed={view.member && view.colour === colour.id}
            onclick={() => plusState.act({ do: 'colour', colour: colour.id })}
          >
            <Logo size={58} liquid={colour.hex} star={colour.hex} />
            <strong>{colour.name}</strong>
            <span class="muted small when">{#if !open(colour)}<Icon name="lock" size={12} />{/if}{when(colour)}</span>
          </button>
        {/each}
      </div>
    </section>

    <section class="panel make">
      {@render perk('wand', '30 requests to the module maker', "Every 30 days, in place of 3. Say what you want, like green sparks for critical hits or a combo counter, and the AI builds it for your game. What you make with Potent+ works for as long as you have it. Modules change how things look and sound, and can't give anybody an advantage.")}
      <button onclick={() => nav.show('create')}>Have a look</button>
    </section>
    <div class="perks">
      <section class="panel">
        {@render perk('image', 'Your own backgrounds', "Any picture you like, behind the launcher and behind Minecraft's title screen.", free('title') && free('launcher'))}
        {#if plusState.may('title') || plusState.may('launcher')}
          <button onclick={() => nav.settings('appearance')}>Choose pictures</button>
        {/if}
      </section>
      <section class="panel">
        {@render perk('users', 'A role on Discord', 'Your own role in our Discord server, for as long as you have Potent+. Connect your account once, and our bot gives it to you.')}
        <DiscordLink />
      </section>
    </div>
    <p class="faint small">Potent Client is not an official Minecraft product. It is not approved by or associated with Mojang or Microsoft.</p>
  </div>
</div>

<style>
  .hero {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 32px;
    min-height: 290px;
    padding: 12px 60px 12px 8px;
  }

  .words {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
    max-width: 620px;
  }

  .eyebrow {
    font-size: 17px;
    font-weight: 300;
  }

  h1 {
    margin-top: -4px;
    font-size: 50px;
    font-weight: 300;
    letter-spacing: -0.035em;
    line-height: 1.1;
  }

  .big {
    font-size: 16px;
  }

  .buy {
    height: 50px;
    padding: 0 24px;
    border-radius: 10px;
    font-size: 16px;
  }

  .small {
    font-size: 12.5px;
  }

  .link {
    padding: 0;
    border: none;
    background: none !important;
    font-size: 13px;
    color: var(--accent-bright);
  }

  .link:hover:not(:disabled) {
    text-decoration: underline;
  }

  .panel {
    border: 1px solid var(--border);
    padding: 18px 20px 20px;
    border-radius: var(--radius-lg);
    background: var(--surface);
  }

  h2 {
    margin-bottom: 2px;
    font-size: 16px;
    font-weight: 700;
  }

  .colours {
    display: grid;
    grid-template-columns: repeat(8, minmax(0, 1fr));
    gap: 10px;
    margin-top: 16px;
  }

  .colour {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    padding: 14px 4px 11px;
    border-radius: var(--radius);
  }

  .colour :global(svg) {
    margin-bottom: 7px;
  }

  .when {
    display: flex;
    align-items: center;
    gap: 4px;
  }

  .colour.closed {
    background: none;
    opacity: 1;
  }

  .colour.closed > :global(svg) {
    opacity: 0.6;
  }

  .colour.active {
    border-color: var(--accent-bright);
    box-shadow: 0 0 0 1px var(--accent-bright);
  }

  .make {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 24px;
  }

  .make button {
    flex-shrink: 0;
  }

  .perks {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 14px;
  }

  .perks .panel {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 12px;
  }

  .perk {
    display: flex;
    gap: 13px;
  }

  .sign {
    display: grid;
    place-items: center;
    width: 40px;
    height: 40px;
    flex-shrink: 0;
    border-radius: 8px;
    background: var(--surface-2);
    color: #d8b4fe;
  }

  .everybody {
    font-weight: 700;
    color: var(--accent-bright);
  }

  @media (max-width: 1080px) {
    .colours {
      grid-template-columns: repeat(4, minmax(0, 1fr));
    }
  }
</style>
