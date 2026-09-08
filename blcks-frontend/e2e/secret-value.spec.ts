import { expect, test } from '@playwright/test';

/** Story for the shared secret value: hidden by default, shown on request, copied either way. */
test.describe('Secret value story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/secret-value');
  });

  test('hides the secret and offers to show it', async ({ page }) => {
    const story = page.locator('[data-story="secret-value"]');

    await expect(story).not.toContainText('hunter2');
    await expect(story.locator('.secret-value__button')).toContainText('Show');
    await expect(story.locator('.copy-button')).toContainText('Copy');

    await story.screenshot({ path: 'e2e/__screenshots__/secret-value.png' });

    await story.locator('.secret-value__button').click();

    await expect(story).toContainText('hunter2-hunter2');
    await expect(story.locator('.secret-value__button')).toContainText('Hide');

    await story.screenshot({ path: 'e2e/__screenshots__/secret-value-shown.png' });
  });

  test('copies the secret while it is hidden', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    const story = page.locator('[data-story="secret-value"]');

    await story.locator('.copy-button').click();

    await expect(story.locator('.copy-button')).toContainText('Copied');
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe('hunter2-hunter2');
    await expect(story).not.toContainText('hunter2-hunter2');
  });
});
