import { expect, test } from '@playwright/test';

/**
 * Story for the entity overview panel: the fully loaded card, the em-dash
 * fallback for a never-updated entity and the partial states while metadata
 * or status/health are still loading. Each state is asserted and captured as
 * a screenshot.
 */
test.describe('Entity overview panel story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/entity-overview-panel');
  });

  test('renders all fields with metadata on a second line', async ({ page }) => {
    const story = page.locator('[data-story="full"]');

    await expect(story.getByText('example.com')).toBeVisible();
    await expect(story.getByText('ok', { exact: true })).toHaveClass(/status-text-running/);
    await expect(story.getByText('healthy', { exact: true })).toHaveClass(/status-text-running/);
    const lines = story.locator('.card-body > div');
    await expect(lines).toHaveCount(2);
    await expect(lines.nth(0)).toContainText('Status');
    await expect(lines.nth(1)).toContainText('Created');
    await expect(lines.nth(1)).toContainText('Updated');

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-full.png' });
  });

  test('shows an em dash for a never-updated entity', async ({ page }) => {
    const story = page.locator('[data-story="never-updated"]');

    await expect(story.getByText('—')).toBeVisible();
    await expect(story.getByText('error', { exact: true })).toHaveClass(/status-text-failed/);

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-never-updated.png' });
  });

  test('hides missing metadata and keeps status/health independent', async ({ page }) => {
    const story = page.locator('[data-story="partial"]');

    await expect(story.getByText('applyRunning')).toHaveClass(/status-text-provisioning/);
    await expect(story.locator('.card-body')).not.toContainText('Created');

    await story.screenshot({ path: 'e2e/__screenshots__/entity-overview-panel-partial.png' });
  });
});
