import { ServiceVersionResponse } from '../api';

/** The stored versions oldest first, whatever order the endpoint answered them in. */
export function sortedVersions(versions: ServiceVersionResponse[]): ServiceVersionResponse[] {
  return [...versions].sort((a, b) => a.version - b.version);
}

/**
 * The newest stored configuration version, which is what the service currently is and what
 * deploying it rolls out. Null until the history is in - version 0 is a real version and a falsy
 * number, so callers test against null rather than truthiness.
 */
export function newestVersion(versions: ServiceVersionResponse[]): number | null {
  const sorted = sortedVersions(versions);
  return sorted.length > 0 ? sorted[sorted.length - 1].version : null;
}
