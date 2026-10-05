const MAX_FRACTION_DIGITS = 1;

export function formatMemory(megabytes: number): string {
  return `${Number((megabytes / 1024).toFixed(MAX_FRACTION_DIGITS))} GB`;
}

export function formatDisk(disk: { diskSize: number; diskType: string }): string {
  return `${disk.diskSize} GB ${disk.diskType.toUpperCase()}`;
}

export function formatCount(value: number): string {
  return value.toLocaleString(undefined, { maximumFractionDigits: MAX_FRACTION_DIGITS });
}

export function formatPercent(fraction: number, digits = MAX_FRACTION_DIGITS): string {
  return `${(fraction * 100).toFixed(digits)}%`;
}

export function formatBytes(bytes: number): string {
  const units = ['B', 'kB', 'MB', 'GB', 'TB'];
  let value = bytes;
  let unit = 0;
  while (value >= 1000 && unit < units.length - 1) {
    value /= 1000;
    unit += 1;
  }
  return unit === 0
    ? `${Number(value.toFixed(MAX_FRACTION_DIGITS))} ${units[unit]}`
    : `${value.toFixed(MAX_FRACTION_DIGITS)} ${units[unit]}`;
}
