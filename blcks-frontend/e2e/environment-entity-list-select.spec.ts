import { expect, test } from '@playwright/test';

/** Story for the environment entity list control: stored rows, adding one, and removing one. */
test.describe('Environment entity list select story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/environment-entity-list-select');
  });

  test('renders a row per assignment, with its entity and its environment', async ({ page }) => {
    const story = page.locator('[data-story="environment-entity-list-select"]');

    const selects = story.locator('select');
    await expect(selects).toHaveCount(4);
    await expect(selects.nth(0)).toHaveValue('domain-1');
    await expect(selects.nth(1)).toHaveValue('environment-1');
    await expect(selects.nth(2)).toHaveValue('domain-3');
    await expect(selects.nth(3)).toHaveValue('environment-2');

    // a domain taken by the other row is not offered again: three domains, minus the one
    // the second row holds, plus the placeholder
    await expect(selects.nth(0).locator('option')).toHaveCount(3);

    await story.screenshot({ path: 'e2e/__screenshots__/environment-entity-list-select.png' });
  });

  test('adds and removes a row', async ({ page }) => {
    const story = page.locator('[data-story="environment-entity-list-select-empty"]');

    await expect(story).toContainText('No entries yet.');
    await story.screenshot({
      path: 'e2e/__screenshots__/environment-entity-list-select-empty.png',
    });

    await story.getByRole('button', { name: 'Add' }).click();
    const selects = story.locator('select');
    await expect(selects).toHaveCount(2);
    await selects.nth(0).selectOption('domain-2');
    await selects.nth(1).selectOption('environment-2');

    await story.getByRole('button', { name: 'Remove entry' }).click();
    await expect(story).toContainText('No entries yet.');
  });

  test('shows what the server refused under the control', async ({ page }) => {
    const story = page.locator('[data-story="environment-entity-list-select-errors"]');

    await expect(story).toContainText('is already connected to another service');

    await story.screenshot({
      path: 'e2e/__screenshots__/environment-entity-list-select-errors.png',
    });
  });
});
