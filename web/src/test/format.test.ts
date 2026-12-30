import { describe, expect, it } from 'vitest';
import {
  addDaysIsoDate,
  bookingStatusMeta,
  directionsUrl,
  formatPaise,
  formatTimeHm,
  formatWaitRange,
  formatWeekday,
  openStateMeta,
} from '../lib/format';

describe('format helpers', () => {
  it('formats paise as INR', () => {
    expect(formatPaise(25000)).toBe('₹250');
    expect(formatPaise(0)).toBe('₹0');
    expect(formatPaise(12550)).toBe('₹125.50');
  });

  it('formats wait ranges and statuses cleanly', () => {
    expect(formatWaitRange(null)).toBe('Wait unavailable');
    expect(formatWaitRange({ min: 0, max: 10 })).toBe('Free now');
    expect(formatWaitRange({ min: 10, max: 20 })).toBe('About 10–20 min');
    expect(openStateMeta('BUSY').label).toMatch(/walk-ins only/i);
    expect(bookingStatusMeta('WASHING').label).toBe('Washing');
  });

  it('formats dates, weekdays, times, and directions URL', () => {
    expect(addDaysIsoDate('2026-12-30', 2)).toBe('2027-01-01');
    expect(formatWeekday(1)).toBe('Mon');
    expect(formatWeekday(7)).toBe('Sun');
    expect(formatTimeHm('09:30')).toBe('9:30 am');
    expect(formatTimeHm('18:00')).toBe('6:00 pm');
    expect(directionsUrl(18.52, 73.85)).toContain('destination=18.52%2C73.85');
  });
});
