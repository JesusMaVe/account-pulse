<script lang="ts">
  import AccountView from './lib/AccountView.svelte'
  import Accounts from './lib/Accounts.svelte'
  import { api } from './lib/api'
  import { followLinks, route } from './lib/router.svelte'
  import Status from './lib/Status.svelte'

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
  .bar { display: flex; flex-wrap: wrap; align-items: baseline; gap: 0.25rem 1.75rem; padding-block: 1.25rem; }
  .brand { font-weight: 750; letter-spacing: -0.02em; font-size: 1.125rem; text-decoration: none; }
  nav { display: flex; gap: 1.25rem; }
  nav a { text-decoration: none; color: var(--ink-2); padding-block: 0.25rem; border-bottom: 2px solid transparent; }
  nav a:hover { color: var(--ink); }
  nav a[aria-current] { color: var(--ink); border-color: var(--series); }
  .workspace { margin-left: auto; font-size: 0.9375rem; }
  main { padding-block: 1.5rem 3rem; min-height: 70vh; }
  footer { padding-block: 1.5rem; font-size: 0.875rem; }
</style>
