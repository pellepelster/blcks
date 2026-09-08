import { expect, test } from '@playwright/test';

/**
 * Story for the entity overview panel: the fully loaded card, the dash
 * fallback for a never-updated entity, one stored version of something, and
 * the partial states while metadata or status/health are still loading. Each
 * state is asserted and captured as a screenshot.
 */
test.describe('Entity overview panel story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/entity-overview-panel');
  });

  test('renders all fields with metadata on a second line', async ({ page }) => {
    const story = page.locator('[data-story="full"]');

    await expect(story.getByText('example.com')).toBeVisible();
    // the status is grey when there is nothing to do; only the health beside it is green
    await expect(story.getByText('ok', { exact: true })).toHaveClass(/status-text-stopped/);
    await expect(story.getByText('healthy', { exact: true })).toHaveClass(/status-text-running/);
    const lines = story.locator('.card-body > div');
    await expect(lines).toHaveCount(2);
    await expect(lines.nth(0)).toContainText('Provisioner status');
    await expect(lines.nth(1)).toContainText('Created');
    await expect(lines.nth(1)).toContainText('Updated');

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-full.png' });
  });

  test('shows a dash for a never-updated entity', async ({ page }) => {
    const story = page.locator('[data-story="never-updated"]');

    await expect(story.getByText('-')).toBeVisible();
    await expect(story.getByText('error', { exact: true })).toHaveClass(/status-text-failed/);

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-never-updated.png' });
  });

  test('puts a stored version beside the name and drops the updated cell', async ({ page }) => {
    const story = page.locator('[data-story="version"]');

    const lines = story.locator('.card-body > div');
    await expect(lines.nth(0)).toContainText('Version');
    await expect(lines.nth(1)).toContainText('Created');
    await expect(lines.nth(1)).not.toContainText('Updated');

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-version.png' });
  });

  test('hides missing metadata and keeps status/health independent', async ({ page }) => {
    const story = page.locator('[data-story="partial"]');

    await expect(story.getByText('pending')).toHaveClass(/status-text-provisioning/);
    await expect(story.locator('.card-body')).not.toContainText('Created');

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-partial.png' });
  });
});
