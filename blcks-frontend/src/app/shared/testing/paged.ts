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
