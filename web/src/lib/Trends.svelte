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
  import { formatDate } from './format'
  import { resource } from './resource.svelte'
  import { periodUntil } from './period.svelte'
  import PeriodFilter from './PeriodFilter.svelte'
  import { route, setParams } from './router.svelte'
  import Status from './Status.svelte'

  let { overview }: { overview: Overview } = $props()

  const period = periodUntil(() => overview.today)
  const event = $derived(route.param('event'))
  const account = $derived(route.param('account'))
  const events = $derived([{ value: '', label: 'Any event' }, ...overview.events.map((name) => ({ value: name, label: name }))])
  const accounts = $derived([{ value: '', label: 'All accounts' }, ...overview.accounts.map(({ id, name }) => ({ value: id, label: name }))])
  const trends = resource(async () => (period.problem ? [] : api.trends({ from: period.from, to: period.to, event, account })))
</script>

<h1>Trends</h1>
<p class="muted period">{formatDate(period.from)} to {formatDate(period.to)}</p>
<div class="filters" role="group" aria-label="Filters">
  <PeriodFilter {period} today={overview.today} />
  <Select items={events} presentation="auto" bind:value={() => event, (value) => setParams({ event: value ?? '' })}>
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
  <Combobox items={accounts} presentation="auto" bind:value={() => account, (value) => setParams({ account: value ?? '' })}>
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
  {#if event || account}<Button class="clear" onclick={() => setParams({ event: '', account: '' })}>Clear filters</Button>{/if}
</div>

{#if period.problem}
  <p role="alert">{period.problem}</p>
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
  .period { margin-top: 0.25rem; }
  .search { position: relative; width: 13rem; }
  .search :global(input) { width: 100%; padding-right: 2.25rem; }
  .search :global([data-slot='combobox-trigger']) { position: absolute; inset: 0 0 0 auto; border: 0; background: none; }
  .panel { margin-bottom: 1rem; }
  .empty { padding: 2rem 0; }
</style>
