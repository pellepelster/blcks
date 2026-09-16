import { expect, test } from '@playwright/test';

/**
 * Story for the two shared list shells. Both answer the same question - what is there, and
 * what is the reader looking at while there is nothing - so both are checked for it.
 */
test.describe('Resource list story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/resource-list');
  });

  test('renders the title, the action and the rows', async ({ page }) => {
    const story = page.locator('[data-story="resource-list-page"]');

    await expect(story).toContainText('Servers');
    await expect(story).toContainText("What runs the tenant's services.");
    await expect(story.getByRole('link', { name: '+ Add server' })).toBeVisible();
    await expect(story.locator('tbody tr')).toHaveCount(2);
    await expect(story).toContainText('2 servers');

    await story.screenshot({ path: 'e2e/__screenshots__/resource-list-page.png' });
  });

  // a failed load and an empty list are different facts, and neither is a table
  test('shows loading, error and empty in place of the table', async ({ page }) => {
    const loading = page.locator('[data-story="resource-list-page-loading"]');
    const error = page.locator('[data-story="resource-list-page-error"]');
    const empty = page.locator('[data-story="resource-list-page-empty"]');

    await expect(loading).toContainText('Loading');
    await expect(loading.locator('table')).toHaveCount(0);

    await expect(error.locator('.alert-danger')).toContainText('Could not load servers.');
    await expect(error.locator('table')).toHaveCount(0);

    await expect(empty).toContainText('No servers yet. Create your first one.');
    await expect(empty.locator('.alert-danger')).toHaveCount(0);

    await error.screenshot({ path: 'e2e/__screenshots__/resource-list-page-error.png' });
  });

  test('renders the section shell with its own head and action', async ({ page }) => {
    const story = page.locator('[data-story="resource-list-section"]');

    await expect(story.locator('.section-title')).toContainText('Domains');
    await expect(story).toContainText('3 total');
    await expect(story.getByRole('link', { name: 'Add' })).toBeVisible();
    await expect(story.locator('tbody tr')).toHaveCount(1);

    await story.screenshot({ path: 'e2e/__screenshots__/resource-list-section.png' });
  });

  test('says a section is empty in place of its table', async ({ page }) => {
    const story = page.locator('[data-story="resource-list-section-empty"]');

    await expect(story).toContainText('No domains yet.');
    await expect(story.locator('table')).toHaveCount(0);
  });
});
