import { expect, test } from '@playwright/test';

/**
 * Story for the generic input component, shown both without and with a backend
 * validation error. Each state is asserted and captured as a screenshot.
 */
test.describe('Input component story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/input');
  });

  test('renders without an error', async ({ page }) => {
    const story = page.locator('[data-story="default"]');
    const input = story.locator('input');

    await expect(input).toBeVisible();
    await expect(input).not.toHaveClass(/is-invalid/);
    await expect(story.locator('.invalid-feedback')).toHaveCount(0);

    await story.screenshot({ path: 'e2e/__screenshots__/input-without-error.png' });
  });

  test('renders with an error next to the field', async ({ page }) => {
    const story = page.locator('[data-story="error"]');
    const input = story.locator('input');
    const feedback = story.locator('.invalid-feedback');

    await expect(input).toHaveClass(/is-invalid/);
    await expect(feedback).toBeVisible();
    await expect(feedback).toHaveText("name must be 'foo-bar'");

    await story.screenshot({ path: 'e2e/__screenshots__/input-with-error.png' });
  });
});
