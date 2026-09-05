import { expect, test } from '@playwright/test';

/**
 * Story for the publish panel: the deployment target and the deploy command, each
 * rendered as a terminal styled file with its own copy action. Assertions are scoped
 * to one panel at a time - the panels share every class, so an unscoped locator
 * matches both.
 */
test.describe('Publish panel story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/publish');
  });

  test('renders the deployment target as a terminal panel', async ({ page }) => {
    const story = page.locator('[data-story="publish"]');
    const target = story.locator('.terminal').first();

    await expect(target.locator('.terminal__bar')).toContainText('hugo.toml');
    await expect(target.locator('.terminal__body pre')).toContainText('s3://tenant1-default-blog');
    await expect(target.locator('.copy-button')).toContainText('Copy');

    await story.screenshot({ path: 'e2e/__screenshots__/publish-panel.png' });
  });

  test('renders the deploy command as a second terminal panel', async ({ page }) => {
    const deploy = page.locator('[data-story="publish"] .terminal').nth(1);

    await expect(deploy.locator('.terminal__bar')).toContainText('hugo deploy');
    await expect(deploy.locator('.terminal__body pre')).toContainText(
      'AWS_ACCESS_KEY_ID=blog-access-key',
    );
    await expect(deploy.locator('.terminal__body pre')).toContainText(
      'hugo deploy --target tenant1-default-blog',
    );
  });

  test('copies the deployment target to the clipboard', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    const button = page.getByRole('button', { name: 'Copy the deployment target' });

    await button.click();

    await expect(button).toContainText('Copied');
    const clipboard = await page.evaluate(() => navigator.clipboard.readText());
    expect(clipboard).toContain('s3://tenant1-default-blog?endpoint=http://s3.blcks.local');
  });

  test('copies the deploy command to the clipboard', async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    const button = page.getByRole('button', { name: 'Copy the deploy command' });

    await button.click();

    await expect(button).toContainText('Copied');
    const clipboard = await page.evaluate(() => navigator.clipboard.readText());
    expect(clipboard).toContain('AWS_SECRET_ACCESS_KEY=blog-secret-key');
    expect(clipboard).toContain('hugo deploy --target tenant1-default-blog');
  });
});
