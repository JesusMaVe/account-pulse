<script lang="ts">
  import { Button } from '@ui-sdk/svelte/button'
  import {
    Combobox, ComboboxContent, ComboboxEmpty, ComboboxInput, ComboboxItem, ComboboxItemIndicator, ComboboxLabel,
    ComboboxList, ComboboxTrigger,
  } from '@ui-sdk/svelte/combobox'
  import {
    Select, SelectContent, SelectItem, SelectItemIndicator, SelectLabel, SelectTrigger, SelectValue,
  } from '@ui-sdk/svelte/select'
  import { api, type Overview } from './api'
  import DailyChart from './DailyChart.svelte'
  import DateRange from './DateRange.svelte'
  import { addDays, formatDate } from './format'
  import { resource } from './resource.svelte'
  import { go, route } from './router.svelte'
  import Status from './Status.svelte'

  let { overview }: { overview: Overview } = $props()

  const MAX_DAYS = 400
  const PRESETS = ['28', '90', '180']
  const PERIODS = [...PRESETS.map((days) => ({ value: days, label: `Last ${days} days` })), { value: 'custom', label: 'Custom dates' }]
  let custom = $state(false)
  const valid = (day: string) => /^\d{4}-\d{2}-\d{2}$/.test(day) && !Number.isNaN(Date.parse(day))
  const yesterday = $derived(addDays(overview.today, -1))
  const to = $derived(valid(route.param('to')) ? route.param('to') : yesterday)
  const from = $derived(valid(route.param('from')) ? route.param('from') : addDays(to, -89))
  const event = $derived(route.param('event'))
  const account = $derived(route.param('account'))
  const events = $derived([{ value: '', label: 'Any event' }, ...overview.events.map((name) => ({ value: name, label: name }))])
  const accounts = $derived([{ value: '', label: 'All accounts' }, ...overview.accounts.map(({ id, name }) => ({ value: id, label: name }))])
  const preset = $derived(to === yesterday ? (PRESETS.find((days) => addDays(to, 1 - Number(days)) === from) ?? null) : null)
  const period = $derived(custom ? 'custom' : (preset ?? 'custom'))
  const problem = $derived(from > to ? 'The first day must come before the last one.'
    : addDays(from, MAX_DAYS - 1) < to ? `Choose a range of ${MAX_DAYS} days or less.` : '')

  function set(changes: Record<string, string>) {
    const params = new URLSearchParams(location.search)
    for (const [name, value] of Object.entries(changes)) {
      if (value) params.set(name, value)
      else params.delete(name)
    }
    go(`/trends${params.size ? `?${params}` : ''}`, { replace: true })
  }

  function choosePeriod(value: string | null) {
    custom = value === 'custom'
    if (value && !custom) set({ from: addDays(yesterday, 1 - Number(value)), to: yesterday })
  }

  const trends = resource(async () => (problem ? [] : api.trends({ from, to, event, account })))
</script>

<h1>Trends</h1>
<p class="muted period">{formatDate(from)} to {formatDate(to)}</p>
<div class="filters" role="group" aria-label="Filters">
  <Select items={PERIODS} presentation="auto" bind:value={() => period, choosePeriod}>
    <div class="field">
      <SelectLabel>Period</SelectLabel>
      <SelectTrigger class="narrow"><SelectValue /></SelectTrigger>
    </div>
    <SelectContent>
      {#each PERIODS as { value, label } (value)}
        <SelectItem {value}>{label}<SelectItemIndicator /></SelectItem>
      {/each}
    </SelectContent>
  </Select>
  {#if period === 'custom'}
    <div class="field">
      <span class="label" aria-hidden="true">Days (UTC)</span>
      <DateRange {from} {to} today={overview.today} maxDays={MAX_DAYS} onChange={(from, to) => set({ from, to })} />
    </div>
  {/if}
  <Select items={events} presentation="auto" bind:value={() => event, (value) => set({ event: value ?? '' })}>
    <div class="field">
      <SelectLabel>Event</SelectLabel>
      <SelectTrigger class="wide"><SelectValue /></SelectTrigger>
    </div>
    <SelectContent>
      {#each events as { value, label } (value)}
        <SelectItem {value}>{label}<SelectItemIndicator /></SelectItem>
      {/each}
    </SelectContent>
  </Select>
  <Combobox items={accounts} presentation="auto" bind:value={() => account, (value) => set({ account: value ?? '' })}>
    <div class="field">
      <ComboboxLabel>Account</ComboboxLabel>
      <div class="search">
        <ComboboxInput placeholder="Search accounts" />
        <ComboboxTrigger aria-label="Show accounts" />
      </div>
    </div>
    <ComboboxContent>
      <ComboboxEmpty>No accounts match.</ComboboxEmpty>
      <ComboboxList>
        {#each accounts as { value, label } (value)}
          <ComboboxItem {value} {label}>{label}<ComboboxItemIndicator /></ComboboxItem>
        {/each}
      </ComboboxList>
    </ComboboxContent>
  </Combobox>
  {#if event || account}<Button class="clear" onclick={() => set({ event: '', account: '' })}>Clear filters</Button>{/if}
</div>

{#if problem}
  <p role="alert">{problem}</p>
{:else if trends.error}
  <Status error={trends.error} />
{:else if !trends.data?.length}
  <Status />
{:else}
  <div aria-busy={trends.pending}>
    {#if trends.data.every((d) => d.events === 0)}
      <p class="muted empty">No events match these filters. Try a wider range or another event.</p>
    {:else}
      <div class="panel"><DailyChart title="Active end users per day" days={trends.data} measure="activeUsers" unit="active end user" /></div>
      <div class="panel"><DailyChart title="Events per day" days={trends.data} measure="events" unit="event" /></div>
    {/if}
  </div>
{/if}

<style>
  .filters { display: flex; flex-wrap: wrap; gap: 0.75rem 1rem; align-items: end; margin: 1.25rem 0; }
  .field { display: grid; gap: 0.25rem; }
  .label, .field :global(label), .field :global([data-slot='select-label']) { font-size: 0.875rem; font-weight: 400; color: var(--ink-2); }
  .field :global(.wide) { width: 13rem; }
  .field :global(.narrow) { width: 10rem; }
  .filters :global(.clear) { border: 0; background: none; color: var(--ink-2); text-decoration: underline; text-underline-offset: 0.2em; }
  .period { margin-top: 0.25rem; }
  .search { position: relative; width: 13rem; }
  .search :global(input) { width: 100%; padding-right: 2.25rem; }
  .search :global([data-slot='combobox-trigger']) { position: absolute; inset: 0 0 0 auto; border: 0; background: none; }
  .field :global([data-slot='date-picker']) { width: auto; max-width: none; }
  .panel { margin-bottom: 1rem; }
  .empty { padding: 2rem 0; }
</style>
