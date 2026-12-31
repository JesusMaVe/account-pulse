<script lang="ts">
  import { api, type Overview } from './api'
  import DailyChart from './DailyChart.svelte'
  import { addDays } from './format'
  import { go, route } from './router.svelte'
  import Status from './Status.svelte'

  let { overview }: { overview: Overview } = $props()

  const valid = (day: string) => /^\d{4}-\d{2}-\d{2}$/.test(day) && !Number.isNaN(Date.parse(day))
  const yesterday = $derived(addDays(overview.today, -1))
  const to = $derived(valid(route.param('to')) ? route.param('to') : yesterday)
  const from = $derived(valid(route.param('from')) ? route.param('from') : addDays(to, -89))
  const event = $derived(route.param('event'))
  const account = $derived(route.param('account'))
  const problem = $derived(from > to ? 'The first day must come before the last one.'
    : addDays(from, 399) < to ? 'Choose a range of 400 days or less.' : '')

  function set(changes: Record<string, string>) {
    const params = new URLSearchParams(location.search)
    for (const [name, value] of Object.entries(changes)) {
      if (value) params.set(name, value)
      else params.delete(name)
    }
    go(`/trends${params.size ? `?${params}` : ''}`, { replace: true })
  }
</script>

<h1>Trends</h1>
<form onsubmit={(e) => e.preventDefault()}>
  <label>Event
    <select value={event} onchange={(e) => set({ event: e.currentTarget.value })}>
      <option value="">Any event</option>
      {#each overview.events as name}<option>{name}</option>{/each}
    </select>
  </label>
  <label>Account
    <select value={account} onchange={(e) => set({ account: e.currentTarget.value })}>
      <option value="">All accounts</option>
      {#each overview.accounts as option}<option value={option.id}>{option.name}</option>{/each}
    </select>
  </label>
  <label>From (UTC)<input type="date" value={from} onchange={(e) => set({ from: e.currentTarget.value, to })} /></label>
  <label>To (UTC)<input type="date" value={to} onchange={(e) => set({ from, to: e.currentTarget.value })} /></label>
  <div class="presets">
    {#each [28, 90, 180] as days}
      {const start = $derived(addDays(yesterday, 1 - days))}
      <button type="button" aria-pressed={from === start && to === yesterday} onclick={() => set({ from: start, to: yesterday })}>{days} days</button>
    {/each}
  </div>
</form>

{#if problem}
  <p role="alert">{problem}</p>
{:else}
  {#await api.trends({ from, to, event, account })}
    <Status />
  {:then days}
    {#if days.every((d) => d.events === 0)}
      <p class="muted empty">No events match these filters. Try a wider range or another event.</p>
    {:else}
      <div class="panel"><DailyChart title="Active end users per day" {days} measure="activeUsers" unit="active end user" /></div>
      <div class="panel"><DailyChart title="Events per day" {days} measure="events" unit="event" /></div>
    {/if}
  {:catch error}
    <Status {error} />
  {/await}
{/if}

<style>
  form { display: flex; flex-wrap: wrap; gap: 0.75rem 1rem; align-items: end; margin: 1.25rem 0; }
  label { display: grid; gap: 0.25rem; font-size: 0.875rem; color: var(--ink-2); }
  select, input, button { font: inherit; font-size: 1rem; height: 2.5rem; color: var(--ink); background: var(--surface); border: 1px solid var(--axis); border-radius: 8px; padding: 0 0.625rem; }
  select { max-width: 14rem; }
  .presets { display: flex; gap: 0.25rem; }
  button { border-color: transparent; background: none; cursor: pointer; color: var(--ink-2); }
  button:hover { color: var(--ink); }
  button[aria-pressed='true'] { background: var(--wash); color: var(--ink); }
  .panel { margin-bottom: 1rem; }
  .empty { padding: 2rem 0; }
</style>
