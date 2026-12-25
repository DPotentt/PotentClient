<script lang="ts">
  import Icon from '../lib/Icon.svelte';
  import ModuleOptions from '../lib/ModuleOptions.svelte';
  import { modulesState } from '../lib/modules.svelte';
  import { plusState } from '../lib/plus.svelte';
  import { confirmState, nav } from '../lib/state.svelte';
  import Switch from '../lib/Switch.svelte';
  import type { ModuleView } from '../lib/types';

  const LONGEST = 2000;
  const IDEAS = [
    'Make my critical hits green and bigger',
    'A combo counter that grows with every hit',
    'Turn the whole menu dark red',
    'Red edges on the screen when I have less than 3 hearts',
    'Pink grass and a purple sky',
    'Play a soft bell when my armour is about to break',
  ];

  let text = $state('');
  let seconds = $state(0);

  const member = $derived(plusState.view.member);
  const view = $derived(modulesState.view);
  const current = $derived(modulesState.current);
  const working = $derived(modulesState.working);
  const here = $derived(working !== null && working.id === modulesState.open);
  const allowance = $derived(view.allowance);
  const offline = $derived(allowance?.ready === false);
  const empty = $derived(allowance?.ready === true && allowance.left === 0);

  $effect(() => {
    if (nav.page === 'create' && member) void modulesState.check();
  });

  $effect(() => {
    if (!working) return;
    const count = () => (seconds = Math.floor((Date.now() - working.since) / 1000));
    count();
    const timer = setInterval(count, 1000);
    return () => clearInterval(timer);
  });

  function show(id: string | null) {
    modulesState.show(id);
    text = '';
  }

  async function send() {
    const sent = text;
    if ((await modulesState.wish(sent)) && text === sent) text = '';
  }

  function key(event: KeyboardEvent) {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    void send();
  }

  /** An answer may appear below what can be seen. */
  function reveal(node: HTMLElement) {
    node.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }

  async function remove(module: ModuleView) {
    const words = 'It goes away in the game too, and it can’t be brought back.';
    if (await confirmState.ask({ title: `Delete ${module.name}?`, text: words, action: 'Delete' }, true)) {
      await modulesState.change(module.id, { do: 'delete' });
    }
  }
</script>

{#snippet composer(placeholder: string, action: string)}
  <div class="composer">
    <textarea bind:value={text} {placeholder} aria-label={placeholder} rows="3" maxlength={LONGEST} disabled={here} onkeydown={key}></textarea>
    <div class="send">
      <span class="faint small">
        {#if offline}The AI isn't online yet.
        {:else if empty}You have used all requests. Each one comes back 30 days after you used it.
        {:else if allowance}{allowance.left} of {allowance.most} requests left
        {/if}
      </span>
      <button class="primary with-icon" onclick={send} disabled={!!working || !text.trim() || offline || empty}>
        <Icon name="wand" size={16} /> {action}
      </button>
    </div>
  </div>
  {#if working}
    <p class="note" role="status" {@attach reveal}>
      {#if here}
        <span class="ambient dot"></span> Working on it for {seconds} s. This can take a minute or two, and you can do something else meanwhile.
      {:else}
        The AI is still busy with “{working.text}”.
      {/if}
    </p>
  {/if}
  {#if modulesState.said}<p class="note" role="status" {@attach reveal}>{modulesState.said}</p>{/if}
  {#if modulesState.error}<p class="note bad" role="alert" {@attach reveal}>{modulesState.error}</p>{/if}
{/snippet}

<div class="page">
  <div class="page-inner">
    {#if !member}
      <section class="gate">
        <span class="eyebrow">Potent+</span>
        <h1>Make the game <b>yours</b></h1>
        <p class="big muted">Say what you want to have. The AI builds a module from it, and seconds after it's done it runs in your game, without a restart and on every version.</p>
        <ul>
          {#each IDEAS as idea (idea)}<li>{idea}</li>{/each}
        </ul>
        <p class="muted">Modules change how things look, what's on your screen, and sounds. They send nothing to servers and give no advantage.</p>
        {#if view.modules.length > 0}
          <p class="note">Your {view.modules.length === 1 ? 'module is' : `${view.modules.length} modules are`} kept here, and back in the game as soon as you have Potent+ again.</p>
        {/if}
        <button class="primary buy" onclick={() => nav.show('plus')}>See Potent+</button>
      </section>
    {:else}
      <div class="desk">
        <aside>
          <button class={['new with-icon', { active: !current }]} onclick={() => show(null)}><Icon name="plus" size={16} /> New module</button>
          {#each view.modules as one (one.id)}
            <div class={['entry', { active: current?.id === one.id }]}>
              <button class="pick" onclick={() => show(one.id)} aria-current={current?.id === one.id ? 'true' : undefined}>
                <strong>{one.name}</strong>
                <span class="faint small">{one.on ? 'In your game' : 'Off'}</span>
              </button>
              <Switch label={one.name} checked={one.on} onchange={(on) => modulesState.change(one.id, { do: 'switch', on })} />
            </div>
          {/each}
        </aside>

        <div class="main">
          {#if current}
            <section class="panel">
              <header>
                <div>
                  <h2>{current.name}</h2>
                  <p class="muted">{current.about}</p>
                </div>
                <div class="tools">
                  {#if current.can_undo}
                    <button class="with-icon" onclick={() => modulesState.change(current.id, { do: 'undo' })} disabled={here}>
                      <Icon name="undo" size={16} /> Undo last change
                    </button>
                  {/if}
                  <button class="with-icon" onclick={() => remove(current)} disabled={here}><Icon name="trash" size={16} /> Delete</button>
                </div>
              </header>
              {#if current.options.length > 0}<ModuleOptions module={current} />{/if}
            </section>
            <section class="panel talk">
              <ul class="wishes">
                {#each current.wishes as wish, i (i)}<li class="wish">{wish}</li>{/each}
              </ul>
              {#if current.says}<p class="says">{current.says}</p>{/if}
              {@render composer('What should be different?', 'Change it')}
            </section>
          {:else}
            <section class="panel first">
              <h1 class="page-title">What do you <b>want to have?</b></h1>
              <p class="muted">
                Colours, particles, things on your screen, sounds, messages for yourself, and the settings of Potent Client. It works in the game right away. What
                sends something to a server or gives an advantage isn't possible.
              </p>
              {@render composer('Make my critical hits green and bigger', 'Make it')}
              <div class="ideas">
                {#each IDEAS as idea (idea)}<button onclick={() => (text = idea)} disabled={here}>{idea}</button>{/each}
              </div>
              <p class="faint small">What you write goes through our server to the AI, which is Claude by Anthropic. Don't write anything private.</p>
            </section>
          {/if}
        </div>
      </div>
    {/if}
  </div>
</div>

<style>
  .gate {
    position: relative;
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 16px;
    padding: 34px 8px;
  }

  .gate > :global(p) {
    max-width: 620px;
  }

  .eyebrow {
    font-size: 17px;
    font-weight: 300;
  }

  .gate h1 {
    font: 300 52px/1.1 var(--font);
    letter-spacing: -0.035em;
  }

  .big {
    font-size: 16px;
  }

  .gate ul {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 14px;
    align-self: stretch;
    margin: 8px 0;
    padding: 0;
    list-style: none;
  }

  .gate li {
    padding: 18px 18px 20px;
    border: 1px solid var(--border);
    border-bottom: 5px solid var(--fill);
    border-radius: var(--radius);
    background: var(--surface);
    font-size: 15px;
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

  .desk {
    display: grid;
    grid-template-columns: 260px minmax(0, 1fr);
    align-items: start;
    gap: 18px;
  }

  aside {
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .new {
    justify-content: center;
    height: 44px;
    border-radius: var(--radius);
    font-weight: 700;
  }

  .entry {
    display: flex;
    align-items: center;
    gap: 10px;
    padding-right: 12px;
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
  }

  .active {
    border-color: var(--accent-bright);
  }

  .pick {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: flex-start;
    min-width: 0;
    padding: 10px 0 10px 14px;
    border: none;
    background: none !important;
    text-align: left;
  }

  .pick strong {
    max-width: 100%;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .main {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-width: 0;
  }

  .panel {
    border: 1px solid var(--border);
    padding: 18px 20px 20px;
    border-radius: var(--radius-lg);
    background: var(--surface);
  }

  .panel header {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 20px;
    margin-bottom: 8px;
  }

  h2 {
    font-size: 21px;
    font-weight: 700;
    letter-spacing: -0.01em;
    overflow-wrap: anywhere;
  }

  .tools {
    display: flex;
    flex-shrink: 0;
    gap: 8px;
  }

  .talk,
  .first {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .wishes {
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    gap: 6px;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .wish,
  .says {
    max-width: 80%;
    padding: 9px 13px;
    border-radius: 10px;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
  }

  .wish {
    background: #3b2468;
  }

  .says {
    align-self: flex-start;
    background: var(--surface-2);
  }

  .composer {
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 12px;
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--bg);
  }

  .composer:focus-within {
    border-color: var(--accent-bright);
  }

  .composer textarea {
    padding: 2px;
    border: none;
    outline: none;
    background: none;
    font-size: 15px;
    resize: none;
  }

  .send {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  .dot {
    display: inline-block;
    width: 8px;
    height: 8px;
    margin-right: 5px;
    border-radius: 50%;
    background: var(--accent-bright);
    animation: wait 0.8s infinite alternate ease-in-out;
  }

  @keyframes wait {
    to {
      opacity: 0.25;
    }
  }

  .ideas {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }

  .ideas button {
    border-radius: 999px;
    font-size: 13px;
  }
</style>
