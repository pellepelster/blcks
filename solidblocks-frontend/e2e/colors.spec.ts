import { expect, test } from '@playwright/test';

/**
 * Story for the infra::provision color palette: every palette group renders its
 * swatches, each captured as a screenshot.
 */
test.describe('Color palette story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/colors');
  });

  for (const [group, count] of [
    ['brand', 5],
    ['paper', 7],
    ['terminal', 6],
  ] as const) {
    test(`renders the ${group} swatches`, async ({ page }) => {
      const story = page.locator(`[data-story="${group}"]`);

      await expect(story.locator('.swatch')).toHaveCount(count);

      await story.screenshot({ path: `e2e/__screenshots__/colors-${group}.png` });
    });
  }
});
