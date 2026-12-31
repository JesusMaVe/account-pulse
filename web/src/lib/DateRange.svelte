<script lang="ts">
  import {
    CalendarDay, CalendarGrid, CalendarHeading, CalendarNext, CalendarPrevious, CalendarWeekday, CalendarWeekdays,
    CalendarWeeks, DatePicker, DatePickerContent, DatePickerInput, DatePickerTrigger,
  } from '@ui-sdk/svelte/date-picker'

  interface Props {
    from: string
    to: string
    today: string
    maxDays: number
    onChange: (from: string, to: string) => void
  }
  let { from, to, today, maxDays, onChange }: Props = $props()
  let field = $state<HTMLElement>()
</script>

{#snippet chevron(d: string)}
  <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path {d} /></svg>
{/snippet}

<DatePicker
  mode="range" {today} max={today} {maxDays} timeZone="UTC" locale="en-US" presentation="auto"
  bind:value={() => [from, to], (range) => { if (Array.isArray(range)) onChange(range[0], range[1]) }}
>
  <div class="range" bind:this={field}>
    <DatePickerInput aria-label="First day (UTC)" />
    <span class="muted" aria-hidden="true">to</span>
    <DatePickerInput end aria-label="Last day (UTC)" />
    <DatePickerTrigger aria-label="Open calendar" />
  </div>
  <DatePickerContent anchor={field} align="start">
    <CalendarPrevious aria-label="Previous month">{@render chevron('m15 6-6 6 6 6')}</CalendarPrevious>
    <CalendarHeading />
    <CalendarNext aria-label="Next month">{@render chevron('m9 6 6 6-6 6')}</CalendarNext>
    <CalendarGrid>
      <CalendarWeekdays>{#snippet children(index)}<CalendarWeekday {index} />{/snippet}</CalendarWeekdays>
      <CalendarWeeks>{#snippet children(cell)}<CalendarDay value={cell.date} />{/snippet}</CalendarWeeks>
    </CalendarGrid>
  </DatePickerContent>
</DatePicker>

<style>
  .range { display: flex; align-items: center; width: 17.25rem; }
  .range span { margin-inline: 0.5rem; }
  .range :global(input) { flex: none; width: 6.75rem; padding-inline: 0.625rem; font-variant-numeric: normal; }
  /* The calendar button sits inside the second input. */
  .range :global(input:last-of-type) { width: 8.25rem; padding-inline-end: 2rem; }
</style>
