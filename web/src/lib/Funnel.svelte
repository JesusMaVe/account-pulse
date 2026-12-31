<script lang="ts">
  import { Button } from '@ui-sdk/svelte/button'
  import { SegmentedControl, SegmentedControlIndicator, SegmentedControlItem } from '@ui-sdk/svelte/segmented-control'
  import {
    Select, SelectContent, SelectItem, SelectItemIndicator, SelectLabel, SelectTrigger, SelectValue,
  } from '@ui-sdk/svelte/select'
  import { tick } from 'svelte'
  import { api, type Overview } from './api'
  import { addDays, formatDate, formatNumber, plural } from './format'
  import { periodUntil } from './period.svelte'
  import PeriodFilter from './PeriodFilter.svelte'
  import { resource } from './resource.svelte'
  import { route, setParams } from './router.svelte'
  import Status from './Status.svelte'

  let { overview }: { overview: Overview } = $props()

  const MAX_STEPS = 8
  const WINDOWS = ['1', '7', '14', '30', '90'].map((days) => ({ value: days, label: plural(Number(days), 'day') }))
  const period = periodUntil(() => overview.today)
  const by = $derived(route.param('by') === 'user' ? 'user' : 'account')
  const unit = $derived(by === 'user' ? 'end user' : 'account')
  const within = $derived(WINDOWS.some(({ value }) => value === route.param('window')) ? route.param('window') : '7')
  const events = $derived(overview.events.map((name) => ({ value: name, label: name })))
  /** Always two or more. The empty ones have not been chosen yet. */
  const steps = $derived.by(() => {
    const chosen = route.params('step').slice(0, MAX_STEPS)
    return [...chosen, ...Array(Math.max(0, 2 - chosen.length)).fill('')] as string[]
  })
  const complete = $derived(steps.every(Boolean))
  const stillOpen = $derived(addDays(period.to, Number(within)) >= overview.today)
  let list = $state<HTMLElement>()

  const setSteps = (next: string[]) => setParams({ step: next })
  function move(from: number, to: number) {
    const next = [...steps]
    next.splice(to, 0, ...next.splice(from, 1))
    setSteps(next)
    // The focus follows the step, and at either end goes to the button that still works.
    focus(to, to > from ? ['down', 'up'] : ['up', 'down'])
  }
  function remove(index: number) {
    setSteps(steps.filter((_, i) => i !== index))
    focus(Math.max(0, index - 1), ['event'])
  }
  async function focus(index: number, parts: string[]) {
    await tick()
    const step = list?.children[index]
    for (const part of parts) {
      const target = step?.querySelector<HTMLElement>(`.${part}:not([disabled], [data-disabled])`)
      if (target) return target.focus()
    }
  }

  const funnel = resource(async () => {
    const chosen = steps
    if (!complete || period.problem) return undefined
    const params = { steps: chosen, from: period.from, to: period.to, window: within, by }
    return { by, results: await api.funnel(params) }
  })
  const results = $derived(complete && !period.problem && funnel.data?.results.length === steps.length ? funnel.data.results : undefined)
  const percent = (part: number) => `${Math.round(part * 100)}%`
</script>

{#snippet icon(d: string)}
  <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path {d} /></svg>
{/snippet}

<h1>Funnel</h1>
<p class="muted period">{by === 'user' ? 'End users' : 'Accounts'} that did the first step from {formatDate(period.from)} to {formatDate(period.to)}</p>
<div class="filters" role="group" aria-label="Filters">
  <PeriodFilter {period} today={overview.today} />
  <Select items={WINDOWS} presentation="auto" bind:value={() => within, (value) => setParams({ window: value ?? '' })}>
    <div class="field">
      <SelectLabel>Time to finish</SelectLabel>
      <SelectTrigger class="narrow"><SelectValue /></SelectTrigger>
    </div>
    <SelectContent>
      {#each WINDOWS as { value, label } (value)}
        <SelectItem {value}>{label}<SelectItemIndicator /></SelectItem>
      {/each}
    </SelectContent>
  </Select>
  <SegmentedControl aria-label="Count by" bind:value={() => by, (value) => setParams({ by: value === 'user' ? 'user' : '' })}>
    <SegmentedControlIndicator />
    <SegmentedControlItem value="account">Accounts</SegmentedControlItem>
    <SegmentedControlItem value="user">End users</SegmentedControlItem>
  </SegmentedControl>
</div>

<div class="panel funnel" aria-busy={funnel.pending}>
  <ol bind:this={list}>
    {#each steps as step, i}
      {const result = $derived(results?.[i])}
      <li>
        <div class="step">
          <span class="number" aria-hidden="true">{i + 1}</span>
          <Select items={events} presentation="auto" bind:value={() => step || null, (value) => setSteps(steps.map((old, n) => (n === i ? (value ?? '') : old)))}>
            <SelectTrigger class="event" aria-label="Step {i + 1}"><SelectValue placeholder="Choose an event" /></SelectTrigger>
            <SelectContent>
              {#each events as { value, label } (value)}
                <SelectItem {value}>{label}<SelectItemIndicator /></SelectItem>
              {/each}
            </SelectContent>
          </Select>
          <span class="actions">
            <Button class="up" aria-label="Move step {i + 1} up" disabled={i === 0} onclick={() => move(i, i - 1)}>{@render icon('m6 15 6-6 6 6')}</Button>
            <Button class="down" aria-label="Move step {i + 1} down" disabled={i === steps.length - 1} onclick={() => move(i, i + 1)}>{@render icon('m6 9 6 6 6-6')}</Button>
            <Button class="remove" aria-label="Remove step {i + 1}" disabled={steps.length <= 2} onclick={() => remove(i)}>{@render icon('M6 6l12 12M18 6 6 18')}</Button>
          </span>
        </div>
        {#if result}
          <div class="result">
            <div class="track" aria-hidden="true"><div style:width={percent(result.conversion)}></div></div>
            <p>
              <strong>{percent(result.conversion)}</strong>
              <span class="muted">{plural(result.count, unit)}{#if i && result.droppedOff}, {formatNumber(result.droppedOff)} fewer than the step before{/if}</span>
            </p>
          </div>
        {/if}
      </li>
    {/each}
  </ol>
  {#if steps.length < MAX_STEPS}
    <Button onclick={async () => { setSteps([...steps, '']); focus(steps.length - 1, ['event']) }}>Add a step</Button>
  {/if}
</div>

{#if period.problem}
  <p role="alert" class="note">{period.problem}</p>
{:else if funnel.error}
  <Status error={funnel.error} />
{:else if !complete}
  <p class="muted note">Choose an event for each step to see how many get from one to the next.</p>
{:else if !results}
  <Status />
{:else if results[0].count === 0}
  <p class="muted note">Nobody did the first step in this period. Try a wider range or another event.</p>
{:else}
  <p class="muted note">
    {#if by === 'account'}Different end users of an account can do each step.{:else}Each end user must do every step in the same account.{/if}
    Other events can happen in between.
    {#if stillOpen}Those who started in the last {plural(Number(within), 'day')} still have time to finish, so these numbers can grow.{/if}
  </p>
{/if}

<style>
  .period { margin-top: 0.25rem; }
  ol { list-style: none; margin: 0 0 1.25rem; padding: 0; }
  li { display: grid; grid-template-columns: minmax(0, 22rem) minmax(0, 1fr); gap: 0.5rem 2rem; align-items: center; padding-block: 0.75rem; border-bottom: 1px solid var(--line); }
  li:first-child { padding-top: 0; }
  .step { display: flex; align-items: center; gap: 0.5rem; }
  .number { width: 1rem; color: var(--ink-2); }
  .step :global(.event) { flex: 1; min-width: 0; }
  .actions { display: flex; }
  .actions :global(button) { width: 2rem; padding: 0; border: 0; background: none; color: var(--ink-2); }
  @media (hover: hover) and (pointer: fine) { .actions :global(button:hover:not([disabled], [data-disabled])) { color: var(--ink); background: var(--track); } }
  .track { height: 1.25rem; border-radius: 4px; background: var(--track); overflow: hidden; }
  .track div { height: 100%; background: var(--ink); border-radius: 0 4px 4px 0; }
  .result p { margin-top: 0.25rem; font-size: 0.875rem; }
  .result strong { margin-right: 0.375rem; font-size: 1rem; }
  .note { margin-top: 0.75rem; font-size: 0.875rem; max-width: 70ch; }
  @media (max-width: 48rem) {
    li { grid-template-columns: minmax(0, 1fr); }
    .result { padding-left: 1.5rem; }
  }
</style>
