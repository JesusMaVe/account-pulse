<script lang="ts">
  import AccountView from './lib/AccountView.svelte'
  import Accounts from './lib/Accounts.svelte'
  import { api } from './lib/api'
  import Login from './lib/Login.svelte'
  import { followLinks, go, route } from './lib/router.svelte'
  import Status from './lib/Status.svelte'
  import { session } from './lib/session.svelte'
  import { theme } from './lib/theme.svelte'
  import { Button } from '@ui-sdk/svelte/button'
  import {
    Select, SelectContent, SelectItem, SelectItemIndicator, SelectTrigger, SelectValue,
  } from '@ui-sdk/svelte/select'

  // The calendar and the search are most of the JavaScript, and the list of accounts doesn't need them.
  const trends = () => Promise.all([import('./lib/Trends.svelte'), api.overview()])
  const funnel = () => Promise.all([import('./lib/Funnel.svelte'), api.overview()])
  const retention = () => import('./lib/Retention.svelte')
  const PAGES: Record<string, string> = { '/': 'Accounts', '/trends': 'Trends', '/funnel': 'Funnel', '/retention': 'Retention' }
  /** Trends and the funnel are about the same days. */
  const days = $derived(new URLSearchParams(['from', 'to'].flatMap((name) => (route.param(name) ? [[name, route.param(name)]] : []))).toString())
  const link = (path: string) => (days && (path === '/trends' || path === '/funnel') ? `${path}?${days}` : path)
  session.load()
  const member = $derived(session.current?.email ? session.current : undefined)
  const workspace = $derived(member?.workspaces.find(({ slug }) => slug === session.workspace))
  const workspaces = $derived(member?.workspaces.map(({ slug, name }) => ({ value: slug, label: name })) ?? [])
  const title = $derived(session.current && !member ? 'Sign in' : route.path === '/account' ? 'Account' : (PAGES[route.path] ?? 'Accounts'))

  let failed = $state(false)
  async function signOut() {
    failed = false
    try {
      await session.signOut()
      history.replaceState(null, '', '/')
      go('/', { replace: true })
    } catch {
      failed = true
    }
  }
</script>

<svelte:head><title>{title} | account-pulse</title></svelte:head>
<svelte:document onclick={followLinks} />

<div class="bar">
  <a class="brand" href="/">account-pulse</a>
  {#if workspace}
  <nav aria-label="Main">
    {#each Object.entries(PAGES) as [path, name] (path)}
      <a href={link(path)} aria-current={(path === '/' ? !PAGES[route.path] || route.path === '/' : route.path === path) ? 'page' : undefined}>{name}</a>
    {/each}
  </nav>
  {/if}
  <div class="session">
    {#if workspaces.length > 1}
      <Select items={workspaces} presentation="auto" bind:value={() => session.workspace, (slug) => go(`/?workspace=${encodeURIComponent(slug ?? '')}`)}>
        <SelectTrigger aria-label="Workspace"><SelectValue /></SelectTrigger>
        <SelectContent>
          {#each workspaces as { value, label } (value)}
            <SelectItem {value}>{label}<SelectItemIndicator /></SelectItem>
          {/each}
        </SelectContent>
      </Select>
    {:else if workspace}<span class="muted">{workspace.name}</span>{/if}
    {#if member}<Button class="quiet" onclick={signOut}>Sign out</Button>{/if}
  <Button class="theme" aria-label={theme.dark ? 'Use the light theme' : 'Use the dark theme'} onclick={theme.toggle}>
    <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
      {#if theme.dark}<circle cx="12" cy="12" r="4" /><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
      {:else}<path d="M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5Z" />{/if}
    </svg>
  </Button>
  </div>
</div>

{#if failed}<p class="failed" role="alert">Signing out failed, so you are still signed in. Try again.</p>{/if}
<main>
  {#if !session.current}
    <Status error={session.error} />
  {:else if !member}
    <Login demo={session.current.demo} />
  {:else if !workspace}
    <p class="none">
      {#if member.workspaces.length}You cannot see this workspace, or it does not exist. <a href="/?workspace={encodeURIComponent(member.workspaces[0].slug)}">Open {member.workspaces[0].name}</a>
      {:else}{member.email} does not belong to any workspace yet.{/if}
    </p>
  {:else if route.path === '/trends'}
    {#await trends()}<Status />{:then [{ default: Trends }, data]}<Trends overview={data} />{:catch error}<Status {error} />{/await}
  {:else if route.path === '/funnel'}
    {#await funnel()}<Status />{:then [{ default: Funnel }, data]}<Funnel overview={data} />{:catch error}<Status {error} />{/await}
  {:else if route.path === '/retention'}
    {#await retention()}<Status />{:then { default: Retention }}<Retention />{:catch error}<Status {error} />{/await}
  {:else if route.path === '/account'}
    <AccountView />
  {:else}
    <Accounts />
  {/if}
</main>

{#if workspace}<footer class="muted">Days start at midnight UTC.</footer>{/if}

<style>
  .bar, main, footer, .failed { max-width: 72rem; margin-inline: auto; padding-inline: clamp(1rem, 4vw, 2rem); }
  .bar { display: flex; flex-wrap: wrap; align-items: center; gap: 0.25rem 1.25rem; padding-block: 1.25rem; }
  .brand { font-weight: 750; letter-spacing: -0.02em; font-size: 1.125rem; text-decoration: none; }
  nav { display: flex; gap: 1.25rem; }
  nav a { text-decoration: none; color: var(--ink-2); padding-block: 0.25rem; border-bottom: 2px solid transparent; }
  @media (hover: hover) and (pointer: fine) { nav a:hover { color: var(--ink); } }
  nav a[aria-current] { color: var(--ink); border-color: var(--ink); }
  .session { display: flex; flex-wrap: wrap; align-items: center; gap: 0.25rem 0.75rem; margin-left: auto; font-size: 0.9375rem; }
  .none { padding: 2rem 0; }
  .bar :global(.quiet) { padding: 0 0.5rem; border: 0; background: none; color: var(--ink-2); }
  .bar :global(.theme) { width: 2rem; padding: 0; border: 0; background: none; color: var(--ink-2); }
  @media (hover: hover) and (pointer: fine) { .bar :global(:is(.theme, .quiet):hover) { color: var(--ink); background: var(--track); } }
  main { padding-block: 1rem 3rem; min-height: 70vh; }
  footer { padding-block: 1.5rem; font-size: 0.875rem; }
</style>
