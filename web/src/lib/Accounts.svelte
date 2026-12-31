<script lang="ts">
  import { api } from './api'
  import Crowd from './Crowd.svelte'
  import { change, formatDate, formatNumber, plural } from './format'
  import { route } from './router.svelte'
  import Status from './Status.svelte'

  const all = $derived(route.param('show') === 'all')
  const page = $derived(Math.max(1, Math.floor(Number(route.param('page'))) || 1))
  const link = (showAll: boolean, to = 1) => {
    const params = new URLSearchParams()
    if (showAll) params.set('show', 'all')
    if (to > 1) params.set('page', String(to))
    return `/${params.size ? `?${params}` : ''}`
  }
</script>

{#await Promise.all([api.accounts(!all, page), api.overview()])}
  <Status />
{:then [result, { periods }]}
  {const pages = $derived(Math.max(1, Math.ceil(result.total / result.size)))}
  <header>
    <h1>
      {#if all}{plural(result.total, 'account')}
      {:else if result.total === 0}No accounts are declining
      {:else}{plural(result.total, 'account')} {result.total === 1 ? 'is' : 'are'} losing end users{/if}
    </h1>
    <p class="muted">
      Active end users from {formatDate(periods.currentFrom)} to {formatDate(periods.currentTo)}, compared with the 28
      days before. An account is declining if it lost 30% or more, starting from at least 3.
    </p>
    <nav aria-label="Accounts shown">
      <a href={link(false)} aria-current={!all || undefined}>Declining</a>
      <a href={link(true)} aria-current={all || undefined}>All accounts</a>
    </nav>
  </header>

  {#if result.accounts.length === 0}
    <p class="muted">
      {#if page > 1}This page is empty. <a href={link(all)}>Go to the first page</a>
      {:else if all}Accounts appear here with their first event.
      {:else}Every account kept most of its end users. <a href={link(true)}>See all accounts</a>{/if}
    </p>
  {:else}
    <p class="key muted"><i class="dot"></i> active end user <i class="dot lost"></i> no longer active</p>
    <ul class="panel">
      {#each result.accounts as account (account.id)}
        <li>
          <a href="/account?id={encodeURIComponent(account.id)}">{account.name}</a>
          <Crowd now={account.activeUsers} before={account.previousActiveUsers} />
          <span class="count">
            <strong class={{ alert: account.declining }}>{change(account.activeUsers, account.previousActiveUsers)}</strong>
            <span class="muted">{formatNumber(account.previousActiveUsers)} before, {formatNumber(account.activeUsers)} now</span>
          </span>
        </li>
      {/each}
    </ul>
    {#if pages > 1}
      <nav class="pages" aria-label="Pages">
        {#if page > 1}<a href={link(all, page - 1)}>Previous</a>{/if}
        <span class="muted">Page {page} of {pages}</span>
        {#if page < pages}<a href={link(all, page + 1)}>Next</a>{/if}
      </nav>
    {/if}
  {/if}
{:catch error}
  <Status {error} />
{/await}

<style>
  header { display: grid; gap: 0.75rem; margin-bottom: 1.5rem; }
  header p { max-width: 42rem; }
  nav { display: flex; gap: 0.5rem; margin-top: 0.5rem; }
  header nav a { padding: 0.375rem 0.875rem; border-radius: 999px; text-decoration: none; color: var(--ink-2); }
  header nav a:hover { color: var(--ink); }
  header nav a[aria-current] { background: var(--ink); color: var(--page); }
  .key { font-size: 0.875rem; margin-bottom: 0.5rem; }
  .dot { display: inline-block; width: 12px; height: 12px; border-radius: 50%; background: var(--series); vertical-align: -1px; }
  .dot.lost { background: none; border: 1.5px solid var(--axis); margin-left: 1rem; }
  ul { list-style: none; margin: 0; padding-block: 0.25rem; }
  li {
    position: relative; display: grid; grid-template-columns: 13rem 1fr auto; gap: 0.5rem 1.5rem; align-items: center;
    padding: 1rem 0; border-bottom: 1px solid var(--line);
  }
  li:last-child { border-bottom: 0; }
  li a { font-weight: 650; text-decoration: none; }
  /* The whole row opens the account. */
  li a::after { content: ''; position: absolute; inset: 0 -0.75rem; border-radius: 8px; }
  li:hover a { text-decoration: underline; }
  .count { display: grid; text-align: right; grid-column: 3; }
  .count .muted { font-size: 0.875rem; }
  .alert { color: var(--alert); }
  .pages { align-items: center; gap: 1rem; margin-top: 1rem; }
  @media (max-width: 40rem) {
    li { grid-template-columns: 1fr; gap: 0.375rem; }
    .count { grid-column: 1; text-align: left; }
  }
</style>
