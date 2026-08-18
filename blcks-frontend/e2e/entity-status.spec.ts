import { expect, test } from '@playwright/test';

/**
 * Story for the entity-status LED pills: a status from each entity's vocabulary with
 * the tone it carries, every mapped health value, the unmapped fallbacks and the
 * timestamp variants. Each state is asserted and captured as a screenshot.
 */
test.describe('Entity status story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/entity-status');
  });

  test('colors every status by its tone, whatever the value is called', async ({ page }) => {
    const story = page.locator('[data-story="status"]');

    await expect(story.locator('blcks-entity-status')).toHaveCount(6);
    await expect(story.getByText('status: ok')).toHaveClass(/status-running/);
    await expect(story.getByText('status: pending')).toHaveClass(/status-provisioning/);
    await expect(story.getByText('status: error')).toHaveClass(/status-failed/);
    // a domain value the frontend knows nothing about, colored by its error tone
    await expect(story.getByText('status: missing')).toHaveClass(/status-failed/);
    await expect(story.getByText('status: unknown')).toHaveClass(/status-stopped/);
    await expect(story.getByText('status: unexpected')).toHaveClass(/status-stopped/);

    await story.screenshot({ path: 'e2e/__screenshots__/entity-status-status.png' });
  });

  test('renders every health value with its pill class', async ({ page }) => {
    const story = page.locator('[data-story="health"]');

    await expect(story.locator('blcks-entity-status')).toHaveCount(4);
    await expect(story.getByText('health: healthy')).toHaveClass(/status-running/);
    await expect(story.getByText('health: unhealthy')).toHaveClass(/status-failed/);
    await expect(story.getByText('health: unknown')).toHaveClass(/status-stopped/);
    await expect(story.getByText('health: unexpected')).toHaveClass(/status-stopped/);

    await story.screenshot({ path: 'e2e/__screenshots__/entity-status-health.png' });
  });

  test('renders statuses and healths as colored text via the pipes', async ({ page }) => {
    const story = page.locator('[data-story="text"]');

    await expect(story.locator('span.font-mono')).toHaveCount(10);
    await expect(story.getByText('ok', { exact: true })).toHaveClass(/status-text-running/);
    await expect(story.getByText('error', { exact: true })).toHaveClass(/status-text-failed/);
    await expect(story.getByText('missing', { exact: true })).toHaveClass(/status-text-failed/);
    await expect(story.getByText('healthy', { exact: true })).toHaveClass(/status-text-running/);
    await expect(story.getByText('unhealthy', { exact: true })).toHaveClass(/status-text-failed/);
    // no pills in this section - plain text only
    await expect(story.locator('.status')).toHaveCount(0);

    await story.screenshot({ path: 'e2e/__screenshots__/entity-status-text.png' });
  });

  test('shows timestamps only when provided', async ({ page }) => {
    const story = page.locator('[data-story="timestamps"]');
    const rows = story.locator('blcks-entity-status');

    await expect(rows.nth(0).locator('small')).toHaveCount(2);
    await expect(rows.nth(1).locator('small')).toHaveCount(1);
    await expect(rows.nth(2).locator('small')).toHaveCount(0);

    await story.screenshot({ path: 'e2e/__screenshots__/entity-status-timestamps.png' });
  });
});
