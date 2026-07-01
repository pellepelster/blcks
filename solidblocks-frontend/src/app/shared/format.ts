/** Formats a memory size given in megabytes as gigabytes, e.g. `4096` → `4 GB`. */
export function formatMemory(megabytes: number): string {
  return `${megabytes / 1024} GB`;
}

/** Formats a disk spec as `<size> GB <TYPE>`, e.g. `40 GB SSD`. */
export function formatDisk(disk: { diskSize: number; diskType: string }): string {
  return `${disk.diskSize} GB ${disk.diskType.toUpperCase()}`;
}
