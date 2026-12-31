<script lang="ts">
  import {
    Pagination, PaginationEllipsis, PaginationItem, PaginationLink, PaginationList, PaginationNext, PaginationPrevious,
  } from '@ui-sdk/svelte/pagination'
  import { SegmentedControl, SegmentedControlIndicator, SegmentedControlItem } from '@ui-sdk/svelte/segmented-control'
  import { api } from './api'
  import Crowd from './Crowd.svelte'
  import { change, formatDate, formatNumber, plural } from './format'
  import { resource } from './resource.svelte'
  import { go, route } from './router.svelte'
  import Status from './Status.svelte'

  const all = $derived(route.param('show') === 'all')
  const page = $derived(Math.max(1, Math.floor(Number(route.param('page'))) || 1))
  const link = (showAll: boolean, to = 1) => {
    const params = new URLSearchParams()
    if (showAll) params.set('show', 'all')
    if (to > 1) params.set('page', String(to))
    return `/${params.size ? `?${params}` : ''}`
  }
  // The title must describe the list it sits on, so each result remembers which one it is.
  const loaded = resource(() => {
    const showAll = all
    return Promise.all([api.accounts(!showAll, page), api.overview()]).then(([result, { periods }]) => ({ result, periods, showAll }))
  })
</script>

{#if loaded.error}
  <Status error={loaded.error} />
{:else if !loaded.data}
  <Status />
{:else}
  {const { result, periods, showAll } = $derived(loaded.data)}
  <header>
    <h1>
      {#if showAll}{plural(result.total, 'account')}
      {:else if result.total === 0}No accounts are declining
      {:else}{plural(result.total, 'account')} {result.total === 1 ? 'is' : 'are'} losing end users{/if}
    </h1>
    <p class="muted">
      Active end users from {formatDate(periods.currentFrom)} to {formatDate(periods.currentTo)}, compared with the 28
      days before. An account is declining if it lost 30% or more, starting from at least 3.
    </p>
    <SegmentedControl aria-label="Accounts shown" bind:value={() => (all ? 'all' : 'declining'), (value) => go(link(value === 'all'))}>
      <SegmentedControlIndicator />
      <SegmentedControlItem value="declining">Declining</SegmentedControlItem>
      <SegmentedControlItem value="all">All accounts</SegmentedControlItem>
    </SegmentedControl>
  </header>

  {#if result.accounts.length === 0}
    <p class="muted">
      {#if result.page > 1}This page is empty. <a href={link(all)}>Go to the first page</a>
      {:else if showAll}Accounts appear here with their first event.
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
    {#if result.total > result.size}
      <Pagination class="pages" aria-label="Pages of accounts" total={result.total} pageSize={result.size} {page} getHref={(to) => link(all, to)}>
        <PaginationList>
          {#snippet children({ items })}
            <PaginationItem><PaginationPrevious aria-label="Previous page" /></PaginationItem>
            {#each items as item (item)}
              <PaginationItem>
                {#if typeof item === 'number'}<PaginationLink page={item} />{:else}<PaginationEllipsis />{/if}
              </PaginationItem>
            {/each}
            <PaginationItem><PaginationNext aria-label="Next page" /></PaginationItem>
          {/snippet}
        </PaginationList>
      </Pagination>
    {/if}
  {/if}
{/if}

<style>
  header { display: grid; gap: 0.75rem; justify-items: start; margin-bottom: 1.5rem; }
  header p { max-width: 42rem; }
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
  @media (hover: hover) and (pointer: fine) {
    li:hover a { text-decoration: underline; }
  }
  li { transition: transform 160ms var(--ease-out); }
  li:has(a:active) { transform: scale(0.99); }
  @media (prefers-reduced-motion: reduce) { li:has(a:active) { transform: none; } }
  .count { display: grid; text-align: right; grid-column: 3; }
  .count .muted { font-size: 0.875rem; }
  .alert { color: var(--alert); }
  :global(.pages) { margin-top: 1rem; }
  @media (max-width: 40rem) {
    li { grid-template-columns: 1fr; gap: 0.375rem; }
    .count { grid-column: 1; text-align: left; }
  }
</style>
