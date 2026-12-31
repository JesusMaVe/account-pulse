<script lang="ts">
  import { Collapsible, CollapsiblePanel, CollapsibleTrigger } from '@ui-sdk/svelte/collapsible'
  import type { Day } from './api'
  import { formatDate, formatDay, formatNumber, plural } from './format'

  let { title, days, measure, unit, split = undefined }: {
    title: string
    days: Day[]
    measure: 'events' | 'activeUsers'
    unit: string
    /** First day of the current period, to separate it from the previous one. */
    split?: string
  } = $props()

  const HEIGHT = 200
  const TOP = 24
  const BOTTOM = 26
  const LEFT = 44
  const RIGHT = 10
  let width = $state(600)
  let hovered = $state<number | null>(null)

  const values = $derived(days.map((d) => d[measure]))
  const step = $derived(niceStep(Math.max(1, ...values)))
  const top = $derived(Math.max(step, Math.ceil(Math.max(...values) / step) * step))
  const ticks = $derived(Array.from({ length: Math.round(top / step) + 1 }, (_, i) => i * step))
  // Weekends drop close to zero, so long ranges need the average of each week to show where they are going.
  const averages = $derived(days.length < 21 ? [] : values.map((_, i) => (i < 6 ? null : values.slice(i - 6, i + 1).reduce((a, b) => a + b) / 7)))
  const averageLine = $derived(averages.slice(6).map((v, i) => `${i ? 'L' : 'M'}${x(i + 6).toFixed(1)},${y(v!).toFixed(1)}`).join(''))
  const x = (i: number) => LEFT + (days.length < 2 ? 0.5 : i / (days.length - 1)) * (width - LEFT - RIGHT)
  const y = (value: number) => TOP + (1 - value / top) * (HEIGHT - TOP - BOTTOM)
  const line = $derived(values.map((v, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)},${y(v).toFixed(1)}`).join(''))
  const splitAt = $derived(split ? days.findIndex((d) => d.day === split) : -1)
  const labels = $derived.by(() => {
    const count = Math.min(days.length, Math.max(2, Math.floor((width - LEFT) / 110)))
    return Array.from({ length: count }, (_, i) => (count < 2 ? 0 : Math.round((i * (days.length - 1)) / (count - 1))))
  })

  function niceStep(max: number) {
    const rough = max / 4
    const power = 10 ** Math.floor(Math.log10(rough))
    return Math.max(1, [1, 2, 5, 10].map((n) => n * power).find((n) => n >= rough)!)
  }

  function point(event: PointerEvent) {
    const { left } = (event.currentTarget as Element).getBoundingClientRect()
    const ratio = (event.clientX - left - LEFT) / (width - LEFT - RIGHT)
    hovered = Math.min(days.length - 1, Math.max(0, Math.round(ratio * (days.length - 1))))
  }

  function move(event: KeyboardEvent) {
    const last = days.length - 1
    const next = { ArrowLeft: (hovered ?? days.length) - 1, ArrowRight: (hovered ?? -1) + 1, Home: 0, End: last }[event.key]
    if (event.key === 'Escape') hovered = null
    if (next === undefined) return
    event.preventDefault()
    hovered = Math.min(last, Math.max(0, next))
  }
</script>

<figure>
  <figcaption>
    <h2>{title}</h2>
    {#if averages.length}<p class="key muted"><i></i>7-day average <i class="daily"></i>Daily</p>{/if}
  </figcaption>
  <div class="plot" bind:clientWidth={width}>
    <!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
    <svg {width} height={HEIGHT} role="img" tabindex="0"
      aria-label="{title}, {formatDate(days[0].day)} to {formatDate(days[days.length - 1].day)}. Use the arrow keys to read each day."
      onpointermove={point} onpointerdown={point} onpointerleave={() => (hovered = null)} onkeydown={move} onblur={() => (hovered = null)}>
      {#each ticks as tick}
        <line x1={LEFT} x2={width - RIGHT} y1={y(tick)} y2={y(tick)} class={tick === 0 ? 'axis' : 'grid'} />
        <text x={LEFT - 8} y={y(tick)} dy="0.32em" text-anchor="end">{formatNumber(tick)}</text>
      {/each}
      {#each labels as i, n}
        <text x={x(i)} y={HEIGHT - 6} text-anchor={days.length < 2 ? 'middle' : n === 0 ? 'start' : n === labels.length - 1 ? 'end' : 'middle'}>{formatDay(days[i].day)}</text>
      {/each}
      {#if splitAt > 0}
        {const at = $derived((x(splitAt - 1) + x(splitAt)) / 2)}
        <line x1={at} x2={at} y1={6} y2={y(0)} class="axis" />
        <text x={at - 8} y={14} text-anchor="end">Previous 28 days</text>
        <text x={at + 8} y={14}>Latest 28 days</text>
      {/if}
      <path d={line} class={['line', { daily: averages.length }]} />
      {#if averages.length}<path d={averageLine} class="line" />{/if}
      {#if days.length === 1}<circle cx={x(0)} cy={y(values[0])} r="4" />{/if}
      {#if hovered !== null && days[hovered]}
        <line x1={x(hovered)} x2={x(hovered)} y1={TOP} y2={y(0)} class="axis" />
        <circle cx={x(hovered)} cy={y(values[hovered])} r="5" />
      {/if}
    </svg>
    {#if hovered !== null && days[hovered]}
      <div class="tip" role="status" style:left="{Math.min(Math.max(x(hovered), 70), width - 70)}px">
        <strong>{plural(values[hovered], unit)}</strong>
        <span>{formatDate(days[hovered].day)}</span>
        {#if averages[hovered] != null}<span>7-day average: {formatNumber(Math.round(averages[hovered]! * 10) / 10)}</span>{/if}
      </div>
    {/if}
  </div>
  <Collapsible class="data">
    <CollapsibleTrigger>View as table<span class="visually-hidden">: {title}</span></CollapsibleTrigger>
    <CollapsiblePanel class="data-table">
      <table>
        <thead><tr><th>Day (UTC)</th><th class="num">{title}</th></tr></thead>
        <tbody>
          {#each days as day}
            <tr><td>{formatDate(day.day)}</td><td class="num">{formatNumber(day[measure])}</td></tr>
          {/each}
        </tbody>
      </table>
    </CollapsiblePanel>
  </Collapsible>
</figure>

<style>
  figure { margin: 0; min-width: 0; }
  figcaption { display: flex; flex-wrap: wrap; gap: 0.25rem 1rem; justify-content: space-between; align-items: baseline; }
  .key { font-size: 0.8125rem; }
  .key i { display: inline-block; width: 16px; height: 2px; margin-right: 0.375rem; vertical-align: 0.25em; background: var(--ink); }
  .key .daily { margin-left: 0.75rem; background: var(--axis); }
  .plot { position: relative; margin-top: 0.5rem; }
  svg { display: block; touch-action: pan-y; }
  text { fill: var(--ink-2); font-size: 12px; }
  .grid { stroke: var(--line); }
  .axis { stroke: var(--axis); }
  .line { fill: none; stroke: var(--ink); stroke-width: 2; stroke-linejoin: round; stroke-linecap: round; }
  .line.daily { stroke: var(--axis); stroke-width: 1.25; }
  circle { fill: var(--ink); stroke: var(--surface); stroke-width: 2; }
  .tip {
    position: absolute; top: 0; transform: translateX(-50%); pointer-events: none; white-space: nowrap;
    display: flex; flex-direction: column; padding: 0.35rem 0.7rem; border-radius: 8px;
    background: var(--ink); color: var(--surface); font-size: 0.8125rem; line-height: 1.35;
  }
  figure :global(.data) { margin-top: 0.5rem; border: 0; }
  figure :global(.data [data-slot='collapsible-trigger']) {
    width: fit-content; gap: 0.375rem; padding: 0.25rem 0; border: 0; background: none; color: var(--ink-2); font-weight: 400;
  }
  figure :global(.data-table) { max-height: 16rem; overflow-y: auto; padding: 0; border: 0; color: var(--ink); }
</style>
