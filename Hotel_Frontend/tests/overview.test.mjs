import assert from 'node:assert/strict'
import { test } from 'node:test'
import { BOOKING_STATES, chartExtent, checkOverviewReport, display, hotelDate, metric, presetRange, rangeError } from '../src/lib/overview.ts'

test('overview uses the hotel date across the UTC midnight boundary', () => {
  assert.equal(hotelDate(new Date('2026-12-04T18:30:00Z')), '2026-12-05')
})
test('quick ranges include exactly 7 or 30 days across month boundaries', () => {
  assert.deepEqual(presetRange('week', '2026-12-05'), { from: '2026-11-29', to: '2026-12-05' })
  assert.deepEqual(presetRange('thirty', '2026-12-05'), { from: '2026-11-06', to: '2026-12-05' })
  assert.deepEqual(presetRange('month', '2026-12-05'), { from: '2026-12-01', to: '2026-12-05' })
})
test('invalid, reversed and overlong dates are rejected before an API request', () => {
  for (const pair of [['', '2026-12-05'], ['2026-02-30', '2026-03-03'], ['2026-12-05', '2026-12-01'], ['2024-02-29', '2025-03-01']]) assert.ok(rangeError(...pair))
  assert.equal(rangeError('2024-02-29', '2025-02-28'), '')
  assert.equal(rangeError('2026-12-05', '2026-12-05'), '')
})
test('zero, unavailable rates and invalid numbers remain distinct', () => {
  assert.equal(display(0, 'percent'), '0%')
  assert.equal(display(null, 'percent'), '—')
  assert.equal(display(Number.NaN), '—')
  assert.equal(metric(undefined, 'netRevenue'), null)
  assert.equal(metric({ summary: { netRevenue: 0 } }, 'netRevenue'), 0)
  assert.equal(metric({ summary: { netRevenue: Number.POSITIVE_INFINITY } }, 'netRevenue'), null)
  assert.match(display(0, 'money'), /0.*₫/)
})
test('chart scales preserve negative revenue and handle zero or missing data', () => {
  assert.deepEqual(chartExtent([-500, 0, null, 150]), { min: -500, max: 150 })
  assert.deepEqual(chartExtent([null, 0]), { min: 0, max: 1 })
  assert.deepEqual(chartExtent([0, 25], true), { min: 0, max: 100 })
})
test('report contract accepts real zero data and rejects incomplete API responses', () => {
  const summary = { totalReservations: 0, cancellationRate: null, ...Object.fromEntries(BOOKING_STATES.map(s => [s.key, 0])) }
  assert.doesNotThrow(() => checkOverviewReport({ hasData: false, summary, items: [{ periodStart: '2026-12-05', totalReservations: 0 }] }, 'reservations'))
  for (const invalid of [null, {}, { hasData: true, summary: null, items: [] }, { hasData: true, summary: { netRevenue: '1200' }, items: [] }, { hasData: true, summary: { netRevenue: 0 }, items: [{ netRevenue: 0 }] }]) assert.throws(() => checkOverviewReport(invalid, 'revenue'))
  assert.doesNotThrow(() => checkOverviewReport({ hasData: true, summary: { netRevenue: -9000 }, items: [{ periodStart: '2026-12-05', netRevenue: -9000 }] }, 'revenue'))
})

test('promotion reports validate code labels and money before building charts', () => {
  const valid = { hasData: true, summary: { usageCount: 2, reversedUsageCount: 1, discountTotal: 250000 }, items: [{ code: 'SUMMER', discountTotal: 250000 }] }
  assert.doesNotThrow(() => checkOverviewReport(valid, 'promotions'))
  assert.throws(() => checkOverviewReport({ ...valid, items: [{ code: 'SUMMER', discountTotal: '250000' }] }, 'promotions'))
})
