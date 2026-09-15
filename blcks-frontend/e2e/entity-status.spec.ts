import { expect, test } from '@playwright/test';

/**
 * Story for the statusColor/healthColor text pipes: a status from each entity's
 * vocabulary with the tone it carries, every mapped health value and the unmapped
 * fallbacks. Each state is asserted and captured as a screenshot.
 */
test.describe('Entity status story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/entity-status');
  });

  test('renders statuses and healths as colored text via the pipes', async ({ page }) => {
    const story = page.locator('[data-story="text"]');

    await expect(story.locator('span.font-mono')).toHaveCount(12);
    // a quiet status is grey: `ok` says there is no work to do, not that the thing answers
    await expect(story.getByText('ok', { exact: true })).toHaveClass(/status-text-stopped/);
    // work outstanding is amber, work in flight carries the provisioning color
    await expect(story.getByText('pending', { exact: true })).toHaveClass(/status-text-degraded/);
    await expect(story.getByText('working', { exact: true })).toHaveClass(
      /status-text-provisioning/,
    );
    // a rollout that waits for the entity above it is work in flight too, not trouble of its own
    await expect(story.getByText('waiting', { exact: true })).toHaveClass(
      /status-text-provisioning/,
    );
    await expect(story.getByText('error', { exact: true })).toHaveClass(/status-text-failed/);
    // a domain value the frontend knows nothing about, colored by its error tone
    await expect(story.getByText('missing', { exact: true })).toHaveClass(/status-text-failed/);
    await expect(story.getByText('healthy', { exact: true })).toHaveClass(/status-text-running/);
    await expect(story.getByText('unhealthy', { exact: true })).toHaveClass(/status-text-failed/);
    // an unmapped tone and an unmapped health both fall back to the stopped color
    await expect(story.getByText('unexpected', { exact: true }).first()).toHaveClass(
      /status-text-stopped/,
    );

    await story.screenshot({ path: 'e2e/__screenshots__/entity-status-text.png' });
  });
});
