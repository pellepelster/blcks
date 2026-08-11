import { expect, test } from '@playwright/test';

/** Story for the shared copy button: plain usage and inside a terminal bar. */
test.describe('Copy button story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/copy-button');
  });

  test('renders the copy action next to the value', async ({ page }) => {
    const story = page.locator('[data-story="copy-button"]');

    await expect(story.locator('.copy-button').first()).toContainText('Copy');
    await expect(story.locator('.terminal .copy-button')).toContainText('Copy');

    await story.screenshot({ path: 'e2e/__screenshots__/copy-button.png' });
  });

  test('copies the value to the clipboard', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    const story = page.locator('[data-story="copy-button"]');

    await story.locator('.copy-button').first().click();

    await expect(story.locator('.copy-button').first()).toContainText('Copied');
    const clipboard = await page.evaluate(() => navigator.clipboard.readText());
    expect(clipboard).toBe('192.0.2.1');
  });
});
