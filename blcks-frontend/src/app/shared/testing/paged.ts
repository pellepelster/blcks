/**
 * The paged answer of a list endpoint, for a spec that flushes one.
 *
 * Every paginated endpoint answers `{ items, total, page, pageSize }`, so a spec builds its
 * answer here rather than writing the four fields out each time. `total` defaults to the number
 * of items, which is what a single-page answer says.
 */
export function pageOf<T>(
  items: T[],
  overrides: { total?: number; page?: number; pageSize?: number } = {},
): { items: T[]; total: number; page: number; pageSize: number } {
  return {
    items,
    total: overrides.total ?? items.length,
    page: overrides.page ?? 0,
    pageSize: overrides.pageSize ?? 25,
  };
}
