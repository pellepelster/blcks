/**
 * Past one decimal a reading says nothing a reader can act on, and the digits are what makes a
 * legend unreadable. Every formatter a chart renders values through stops here.
 */
const MAX_FRACTION_DIGITS = 1;

/** Capped like the rest: a size that is not a whole number of gigabytes still reads as one. */
export function formatMemory(megabytes: number): string {
  return `${Number((megabytes / 1024).toFixed(MAX_FRACTION_DIGITS))} GB`;
}

export function formatDisk(disk: { diskSize: number; diskType: string }): string {
  return `${disk.diskSize} GB ${disk.diskType.toUpperCase()}`;
}

/**
 * A whole count with the locale's grouping. Capped at one fraction digit for the readings that
 * are not whole - an average over a window is a count of nothing in particular past the first
 * decimal, and the full float is unreadable in a legend.
 */
export function formatCount(value: number): string {
  return value.toLocaleString(undefined, { maximumFractionDigits: MAX_FRACTION_DIGITS });
}

export function formatPercent(fraction: number, digits = MAX_FRACTION_DIGITS): string {
  return `${(fraction * 100).toFixed(digits)}%`;
}

/**
 * Formats a byte count in decimal SI units, e.g. `3579139` → `3.4 MB`. Decimal rather
 * than binary because these are transfer volumes, which every bandwidth figure a user
 * compares them against is also quoted in.
 */
export function formatBytes(bytes: number): string {
  const units = ['B', 'kB', 'MB', 'GB', 'TB'];
  let value = bytes;
  let unit = 0;
  while (value >= 1000 && unit < units.length - 1) {
    value /= 1000;
    unit += 1;
  }
  // Anything scaled reads better with one decimal, whole or not. Unscaled it is usually a count
  // of bytes, which is whole and wants no decimal at all - but a rate is not whole, and 510.4
  // is what a reader can use where 510.48333333333335 is not.
  return unit === 0
    ? `${Number(value.toFixed(MAX_FRACTION_DIGITS))} ${units[unit]}`
    : `${value.toFixed(MAX_FRACTION_DIGITS)} ${units[unit]}`;
}
