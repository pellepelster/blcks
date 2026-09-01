import { expect, test } from '@playwright/test';

/** Story for the shared paginator: the window it shows, its edges, and what it reports. */
test.describe('Paginator story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/paginator');
  });

  test('numbers the pages around the current one', async ({ page }) => {
    const story = page.locator('[data-story="paginator"]');

    await expect(story.locator('.page-item.active')).toHaveCount(1);
    await expect(story.locator('.page-item.active')).toContainText('13');

    await story.screenshot({ path: 'e2e/__screenshots__/paginator.png' });
  });

  test('reports the page that was clicked', async ({ page }) => {
    const story = page.locator('[data-story="paginator"]');

    await story.locator('.page-link', { hasText: 'Next' }).click();

    await expect(story.locator('.page-item.active')).toContainText('14');
    await expect(story).toContainText('Page 14 of 25');
  });

  // the ends are where a paginator can walk off its own list
  test('offers no way back from the first page and none forward from the last', async ({
    page,
  }) => {
    const first = page.locator('[data-story="paginator-first"]');
    const last = page.locator('[data-story="paginator-last"]');

    await expect(first.locator('.page-item', { hasText: 'Previous' })).toHaveClass(/disabled/);
    await expect(first.locator('.page-item', { hasText: 'Next' })).not.toHaveClass(/disabled/);
    await expect(last.locator('.page-item', { hasText: 'Next' })).toHaveClass(/disabled/);

    await first.screenshot({ path: 'e2e/__screenshots__/paginator-first.png' });
  });

  test('shows the single page a short list fits on', async ({ page }) => {
    const story = page.locator('[data-story="paginator-single"]');

    await expect(story.locator('.page-item.active')).toContainText('1');
    await expect(story.locator('.page-item', { hasText: 'Previous' })).toHaveClass(/disabled/);
    await expect(story.locator('.page-item', { hasText: 'Next' })).toHaveClass(/disabled/);
  });
});
