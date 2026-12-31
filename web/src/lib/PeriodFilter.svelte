<script lang="ts">
  import {
    Select, SelectContent, SelectItem, SelectItemIndicator, SelectLabel, SelectTrigger, SelectValue,
  } from '@ui-sdk/svelte/select'
  import DateRange from './DateRange.svelte'
  import { addDays } from './format'
  import { MAX_DAYS } from './period.svelte'
  import { setParams } from './router.svelte'

  let { period, today }: { period: { from: string; to: string; yesterday: string }; today: string } = $props()

  const PRESETS = ['28', '90', '180']
  const PERIODS = [...PRESETS.map((days) => ({ value: days, label: `Last ${days} days` })), { value: 'custom', label: 'Custom dates' }]
  let custom = $state(false)
  const preset = $derived(period.to === period.yesterday ? (PRESETS.find((days) => addDays(period.to, 1 - Number(days)) === period.from) ?? null) : null)
  const chosen = $derived(custom ? 'custom' : (preset ?? 'custom'))

  function choose(value: string | null) {
    custom = value === 'custom'
    if (value && !custom) setParams({ from: addDays(period.yesterday, 1 - Number(value)), to: period.yesterday })
  }
</script>

<Select items={PERIODS} presentation="auto" bind:value={() => chosen, choose}>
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
{#if chosen === 'custom'}
  <div class="field">
    <span class="label" aria-hidden="true">Days (UTC)</span>
    <DateRange from={period.from} to={period.to} {today} maxDays={MAX_DAYS} onChange={(from, to) => setParams({ from, to })} />
  </div>
{/if}
