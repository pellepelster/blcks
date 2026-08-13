/** Formats a memory size given in megabytes as gigabytes, e.g. `4096` → `4 GB`. */
export function formatMemory(megabytes: number): string {
  return `${megabytes / 1024} GB`;
}

/** Formats a disk spec as `<size> GB <TYPE>`, e.g. `40 GB SSD`. */
export function formatDisk(disk: { diskSize: number; diskType: string }): string {
  return `${disk.diskSize} GB ${disk.diskType.toUpperCase()}`;
}

/** Formats a count in the browser's locale, e.g. `12847` → `12,847`. */
export function formatCount(value: number): string {
  return value.toLocaleString();
}

/** Formats a fraction between 0 and 1 as a percentage, e.g. `0.0342` → `3.4%`. */
export function formatPercent(fraction: number, digits = 1): string {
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
  // whole bytes never need a decimal; anything scaled reads better with one
  return `${unit === 0 ? value : value.toFixed(1)} ${units[unit]}`;
}
