import { expect, test } from '@playwright/test';

/**
 * Story for the publish panel: the deployment target rendered as a terminal
 * styled file with a copy action.
 */
test.describe('Publish panel story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/publish');
  });

  test('renders the deployment target as a terminal panel', async ({ page }) => {
    const story = page.locator('[data-story="publish"]');

    await expect(story.locator('.terminal__bar')).toContainText('hugo.toml');
    await expect(story.locator('.terminal__body pre')).toContainText('s3://tenant1-blog');
    await expect(story.locator('.copy-button').first()).toContainText('Copy');

    await story.screenshot({ path: 'e2e/__screenshots__/publish-panel.png' });
  });

  test('copies the snippet to the clipboard', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    const story = page.locator('[data-story="publish"]');

    await story.locator('.copy-button').first().click();

    await expect(story.locator('.copy-button').first()).toContainText('Copied');
    const clipboard = await page.evaluate(() => navigator.clipboard.readText());
    expect(clipboard).toContain('s3://tenant1-blog?endpoint=http://s3.blcks.local');
  });
});
