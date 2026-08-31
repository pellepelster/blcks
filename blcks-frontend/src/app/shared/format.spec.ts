import { describe, expect, it } from 'vitest';

import { formatBytes, formatCount, formatMemory, formatPercent } from './format';

/**
 * Every reading a chart renders goes through one of these. Past one decimal a number says nothing
 * a reader can act on, and the digits are what makes a legend unreadable - a throughput of
 * `510.48333333333335 B/s` is the shape of the bug these guard against.
 */
describe('format', () => {
  describe('formatBytes', () => {
    it('scales into decimal SI units with one decimal', () => {
      expect(formatBytes(3579139)).toBe('3.6 MB');
      expect(formatBytes(1000)).toBe('1.0 kB');
    });

    // a count of bytes is whole and wants no decimal at all
    it('leaves a whole byte count whole', () => {
      expect(formatBytes(512)).toBe('512 B');
      expect(formatBytes(0)).toBe('0 B');
    });

    // but a rate is not whole, and the full float is what a reader cannot use
    it('caps an unscaled rate at one decimal', () => {
      expect(formatBytes(510.48333333333335)).toBe('510.5 B');
      expect(formatBytes(343.275)).toBe('343.3 B');
    });
  });

  describe('formatCount', () => {
    it('groups a whole count and shows no decimal', () => {
      expect(formatCount(12756)).toBe((12756).toLocaleString());
    });

    it('caps a count that is not whole at one decimal', () => {
      expect(formatCount(1.23456)).toBe('1.2');
    });
  });

  describe('formatPercent', () => {
    it('renders a fraction as a percentage with one decimal', () => {
      expect(formatPercent(0.23456)).toBe('23.5%');
    });
  });

  describe('formatMemory', () => {
    it('renders whole gigabytes without a decimal, and the rest with one', () => {
      expect(formatMemory(4096)).toBe('4 GB');
      expect(formatMemory(1536)).toBe('1.5 GB');
      expect(formatMemory(3000)).toBe('2.9 GB');
    });
  });
});
