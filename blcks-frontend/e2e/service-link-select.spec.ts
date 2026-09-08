import { expect, test } from '@playwright/test';

/** Story for the service link control: a stored link, and adding one through the dialog. */
test.describe('Service link select story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/service-link-select');
  });

  test('renders a stored link with the variables of its ticked groups', async ({ page }) => {
    const story = page.locator('[data-story="service-link-select"]');

    await expect(story.locator('[data-testid="link-service"]')).toHaveText('database-1');
    await expect(story).toContainText('BLCKS_DATABASE_1_HOST');
    await expect(story).toContainText('BLCKS_DATABASE_1_ORDERS_PASSWORD');
    await expect(story).not.toContainText('BLCKS_DATABASE_1_ADMIN_USER');

    await story.screenshot({ path: 'e2e/__screenshots__/service-link-select.png' });
  });

  test('adds a link by picking a service and ticking its groups', async ({ page }) => {
    const story = page.locator('[data-story="service-link-select-empty"]');

    await story.getByRole('button', { name: /Add link/ }).click();
    // only the linkable types, without the edited service: the two instances
    await expect(story.locator('select option')).toHaveCount(3);
    await story.locator('select').selectOption('db-2');
    await expect(story).toContainText('BLCKS_DATABASE_2_ADMIN_PASSWORD');
    await expect(story.locator('.badge')).toHaveCount(2);

    await story.getByLabel(/Superuser/).check();
    await story.screenshot({ path: 'e2e/__screenshots__/service-link-select-dialog.png' });
    await story.getByRole('button', { name: 'Link', exact: true }).click();

    await expect(story.locator('[data-testid="link-service"]')).toHaveText('database-2');
    await expect(story).toContainText('BLCKS_DATABASE_2_ADMIN_USER');
  });
});
