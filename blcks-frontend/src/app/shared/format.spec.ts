import { describe, expect, it } from 'vitest';

import { formatBytes, formatCount, formatMemory, formatPercent } from './format';

describe('format', () => {
  describe('formatBytes', () => {
    it('scales into decimal SI units with one decimal', () => {
      expect(formatBytes(3579139)).toBe('3.6 MB');
      expect(formatBytes(1000)).toBe('1.0 kB');
    });

    it('leaves a whole byte count whole', () => {
      expect(formatBytes(512)).toBe('512 B');
      expect(formatBytes(0)).toBe('0 B');
    });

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
