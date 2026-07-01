/**
 * Builds a list page's count subtitle, e.g. `3 servers` / `1 server`. Callers keep
 * the loading/error fallback themselves, since that copy differs per page.
 */
export function countSubtitle(count: number, singular: string, plural: string): string {
  return `${count} ${count === 1 ? singular : plural}`;
}
