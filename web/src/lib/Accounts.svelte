<script lang="ts">
  import { Input, InputClear, InputGroup } from '@ui-sdk/svelte/input'
  import {
    Pagination, PaginationEllipsis, PaginationItem, PaginationLink, PaginationList, PaginationNext, PaginationPrevious,
  } from '@ui-sdk/svelte/pagination'
  import { SegmentedControl, SegmentedControlIndicator, SegmentedControlItem } from '@ui-sdk/svelte/segmented-control'
  import { untrack } from 'svelte'
  import { api } from './api'
  import Change from './Change.svelte'
  import { ago, formatDay, formatNumber } from './format'
  import { resource } from './resource.svelte'
  import { go, route } from './router.svelte'
  import Sparkline from './Sparkline.svelte'
  import Stat from './Stat.svelte'
  import Status from './Status.svelte'

  // `first` is the most useful direction, the one a first click gives.
  const COLUMNS = [
    { key: 'name', label: 'Account', first: 'name', class: '' },
    { key: '', label: 'Last 8 weeks', first: '', class: 'wide' },
    { key: 'previous', label: 'Users before', first: '-previous', class: 'right wide' },
    { key: 'users', label: 'Users now', first: '-users', class: 'right' },
    { key: 'change', label: 'Change', first: 'change', class: 'right' },
    { key: 'last', label: 'Last active', first: '-last', class: 'right wide' },
  ]
  const declining = $derived(route.param('show') === 'declining')
  const search = $derived(route.param('q'))
  const sort = $derived(COLUMNS.some(({ key }) => key && key === route.param('sort').replace(/^-/, '')) ? route.param('sort') : 'change')
  const page = $derived(Math.max(1, Math.floor(Number(route.param('page'))) || 1))

  /** The first page of this list, with some changes. */
  function link(changes: { show?: string; q?: string; sort?: string }) {
    const params = new URLSearchParams()
    const all = { show: declining ? 'declining' : '', q: search, sort: sort === 'change' ? '' : sort, ...changes }
    for (const [name, value] of Object.entries(all)) if (value) params.set(name, value)
    return `/${params.size ? `?${params}` : ''}`
  }

  // Pagination only asks for its links again when it gets another function.
  const pageLink = $derived.by(() => {
    const base = link({})
    return (to: number) => (to === 1 ? base : `${base}${base.includes('?') ? '&' : '?'}page=${to}`)
  })

  let text = $state(untrack(() => search))
  let timer: ReturnType<typeof setTimeout> | undefined
  function type(value: string) {
    text = value
    clearTimeout(timer)
    timer = setTimeout(() => {
      timer = undefined
      go(link({ q: text.trim() }), { replace: true })
    }, 200)
  }
  $effect(() => {
    const current = search // Also changes with the back button
    if (timer === undefined && untrack(() => text.trim()) !== current) text = current
  })
  $effect(() => () => clearTimeout(timer))

  function sortBy({ key, first }: { key: string; first: string }) {
    const reversed = first.startsWith('-') ? key : `-${key}`
    const next = sort === first ? reversed : first
    go(link({ sort: next === 'change' ? '' : next }), { replace: true })
  }

  const loaded = resource(() =>
    Promise.all([api.accounts({ declining, search, sort, page }), api.overview()]).then(([result, overview]) => ({ result, overview })))
</script>

<h1>Accounts</h1>
{#if loaded.error}
  <Status error={loaded.error} />
{:else if !loaded.data}
  <Status />
{:else}
  {const { result, overview: { summary, periods, today } } = $derived(loaded.data)}
  <p class="muted period">
    {formatDay(periods.currentFrom)} to {formatDay(periods.currentTo)}, compared with the 28 days before
  </p>

  <dl class="panel stats">
    <Stat label="Active end users" value={formatNumber(summary.activeUsers)}>
      <Change now={summary.activeUsers} before={summary.previousActiveUsers} /> from {formatNumber(summary.previousActiveUsers)}
    </Stat>
    <Stat label="Declining accounts" value={formatNumber(summary.declining)}>
      of {formatNumber(summary.accounts)}.
      {#if summary.declining}<a href={link({ show: 'declining', q: '' })}>See which</a>{/if}
    </Stat>
    <Stat label="Events" value={formatNumber(summary.events)}>
      <Change now={summary.events} before={summary.previousEvents} /> from {formatNumber(summary.previousEvents)}
    </Stat>
  </dl>

  <div class="tools">
    <InputGroup class="search">
      <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><circle cx="11" cy="11" r="7" /><path d="m16 16 5 5" /></svg>
      <Input aria-label="Search accounts" placeholder="Search accounts" autocomplete="off" bind:value={() => text, type} />
      <InputClear aria-label="Clear search">
        <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18" /></svg>
      </InputClear>
    </InputGroup>
    <SegmentedControl aria-label="Accounts shown" bind:value={() => (declining ? 'declining' : 'all'), (value) => go(link({ show: value === 'declining' ? value : '' }))}>
      <SegmentedControlIndicator />
      <SegmentedControlItem value="all">All</SegmentedControlItem>
      <SegmentedControlItem value="declining">Declining</SegmentedControlItem>
    </SegmentedControl>
  </div>

  <div aria-busy={loaded.pending}>
    {#if result.accounts.length === 0}
      <p class="muted empty">
        {#if result.total}This page is empty. <a href={link({})}>Go to the first page</a>
        {:else if search}No {declining ? 'declining accounts' : 'accounts'} match “{search}”.
          {#if declining}<a href={link({ show: '' })}>Search all accounts</a>{/if}
        {:else if declining}Every account kept most of its end users. <a href={link({ show: '' })}>See all accounts</a>
        {:else}Accounts appear here with their first event.{/if}
      </p>
    {:else}
      <div class="panel list">
        <table aria-label="Accounts">
          <thead>
            <tr>
              {#each COLUMNS as column (column.label)}
                {const active = $derived(!!column.key && sort.replace(/^-/, '') === column.key)}
                <th class={column.class} aria-sort={active ? (sort.startsWith('-') ? 'descending' : 'ascending') : undefined}>
                  {#if column.key}
                    <button type="button" class={{ active }} onclick={() => sortBy(column)}>
                      {column.label}{#if active}<span aria-hidden="true">{sort.startsWith('-') ? '↓' : '↑'}</span>{/if}
                    </button>
                  {:else}{column.label}{/if}
                </th>
              {/each}
            </tr>
          </thead>
          <tbody>
            {#each result.accounts as account (account.id)}
              <tr>
                <td class="name"><a href="/account?id={encodeURIComponent(account.id)}">{account.name}</a></td>
                <td class="wide"><Sparkline values={account.weeks} declining={account.declining} /></td>
                <td class="num wide muted">{formatNumber(account.previousActiveUsers)}</td>
                <td class="num">{formatNumber(account.activeUsers)}</td>
                <td class="num"><Change now={account.activeUsers} before={account.previousActiveUsers} declining={account.declining} /></td>
                <td class="right wide muted">{ago(account.lastActiveAt, today)}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
      <div class="below">
        <p class="muted"><span class="mark">Highlighted</span> accounts are declining: they lost 30% or more of at least 3 active end users.</p>
        {#if result.total > result.size}
          <Pagination aria-label="Pages of accounts" total={result.total} pageSize={result.size} {page} getHref={pageLink}>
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
      </div>
    {/if}
  </div>
{/if}

<style>
  .period { margin-top: 0.25rem; }
  .stats { margin: 1.25rem 0 1.5rem; }
  .tools { display: flex; flex-wrap: wrap; gap: 0.75rem; align-items: center; justify-content: space-between; margin-bottom: 0.75rem; }
  .tools :global(.search) { flex: 0 1 20rem; }
  .empty { padding: 2rem 0; }
  .list { padding: 0; overflow: hidden; }
  th, td { padding: 0.625rem 1.25rem; }
  th { background: var(--wash); white-space: nowrap; padding-block: 0.375rem; }
  th:last-child, td:last-child { padding-right: 1.25rem; }
  tbody tr:last-child td { border-bottom: 0; }
  th button {
    display: inline-flex; gap: 0.25rem; margin: 0 -0.5rem; padding: 0.25rem 0.5rem; border: 0; border-radius: 6px;
    background: none; color: inherit; font: inherit; cursor: pointer;
  }
  th button.active { color: var(--ink); font-weight: 650; }
  tbody tr { position: relative; }
  .name { width: 34%; }
  .name a { font-weight: 600; text-decoration: none; }
  /* The whole row opens the account. */
  .name a::after { content: ''; position: absolute; inset: 0; }
  .name a:focus-visible { outline: none; }
  .name a:focus-visible::after { outline: 2px solid var(--ink); outline-offset: -2px; border-radius: 4px; }
  @media (hover: hover) and (pointer: fine) {
    th button:hover { color: var(--ink); background: var(--track); }
    tbody tr:hover { background: var(--wash); }
  }
  tbody tr:active { background: var(--track); }
  .below { display: flex; flex-wrap: wrap; gap: 0.75rem 2rem; justify-content: space-between; align-items: center; margin-top: 0.75rem; font-size: 0.875rem; }
  .mark { color: var(--alert); font-weight: 650; background: var(--alert-wash); padding: 0.125rem 0.5rem; border-radius: 6px; }
  @media (max-width: 48rem) {
    .wide { display: none; }
    .name { width: auto; }
    th, td { padding-inline: 0.75rem; }
    th:last-child, td:last-child { padding-right: 0.75rem; }
    td.num:nth-child(5), th:nth-child(5) { padding-right: 1.25rem; }
    .tools :global(.search) { flex: 1 1 100%; }
  }
</style>
