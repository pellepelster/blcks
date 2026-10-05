import { ServiceVersionResponse } from '../api';

export function sortedVersions(versions: ServiceVersionResponse[]): ServiceVersionResponse[] {
  return [...versions].sort((a, b) => a.version - b.version);
}

export function newestVersion(versions: ServiceVersionResponse[]): number | null {
  const sorted = sortedVersions(versions);
  return sorted.length > 0 ? sorted[sorted.length - 1].version : null;
}
