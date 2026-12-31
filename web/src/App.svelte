<script lang="ts">
  import AccountView from './lib/AccountView.svelte'
  import Accounts from './lib/Accounts.svelte'
  import { api } from './lib/api'
  import { followLinks, route } from './lib/router.svelte'
  import Status from './lib/Status.svelte'
  import { theme } from './lib/theme.svelte'
  import { Button } from '@ui-sdk/svelte/button'

  // Its calendar and search are most of the JavaScript, and the other screens don't need them.
  const trends = () => Promise.all([import('./lib/Trends.svelte'), api.overview()])
  const overview = api.overview()
  const title = $derived(route.path === '/trends' ? 'Trends' : route.path === '/account' ? 'Account' : 'Accounts')
</script>

<svelte:head><title>{title} | account-pulse</title></svelte:head>
<svelte:document onclick={followLinks} />

<div class="bar">
  <a class="brand" href="/">account-pulse</a>
  <nav aria-label="Main">
    <a href="/" aria-current={route.path !== '/trends' ? 'page' : undefined}>Accounts</a>
    <a href="/trends" aria-current={route.path === '/trends' ? 'page' : undefined}>Trends</a>
  </nav>
  {#await overview then { workspace }}<span class="workspace muted">{workspace}</span>{:catch}{/await}
  <Button class="theme" aria-label={theme.dark ? 'Use the light theme' : 'Use the dark theme'} onclick={theme.toggle}>
    <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
      {#if theme.dark}<circle cx="12" cy="12" r="4" /><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
      {:else}<path d="M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5Z" />{/if}
    </svg>
  </Button>
</div>

<main>
  {#if route.path === '/trends'}
    {#await trends()}<Status />{:then [{ default: Trends }, data]}<Trends overview={data} />{:catch error}<Status {error} />{/await}
  {:else if route.path === '/account'}
    <AccountView />
  {:else}
    <Accounts />
  {/if}
</main>

<footer class="muted">Days start at midnight UTC.</footer>

<style>
  .bar, main, footer { max-width: 72rem; margin-inline: auto; padding-inline: clamp(1rem, 4vw, 2rem); }
  .bar { display: flex; flex-wrap: wrap; align-items: center; gap: 0.25rem 1.25rem; padding-block: 1.25rem; }
  .brand { font-weight: 750; letter-spacing: -0.02em; font-size: 1.125rem; text-decoration: none; }
  nav { display: flex; gap: 1.25rem; }
  nav a { text-decoration: none; color: var(--ink-2); padding-block: 0.25rem; border-bottom: 2px solid transparent; }
  @media (hover: hover) and (pointer: fine) { nav a:hover { color: var(--ink); } }
  nav a[aria-current] { color: var(--ink); border-color: var(--ink); }
  .workspace { margin-left: auto; font-size: 0.9375rem; }
  .bar :global(.theme) { width: 2rem; padding: 0; border: 0; background: none; color: var(--ink-2); }
  @media (hover: hover) and (pointer: fine) { .bar :global(.theme:hover) { color: var(--ink); background: var(--track); } }
  main { padding-block: 1rem 3rem; min-height: 70vh; }
  footer { padding-block: 1.5rem; font-size: 0.875rem; }
</style>
