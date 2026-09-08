import { expect, test } from '@playwright/test';

/** Story for the shared server type picker: provider grouping and selection state. */
test.describe('Server type picker story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/server-type-picker');
  });

  test('groups the server types by provider type', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');

    await expect(story.locator('.card')).toHaveCount(2);
    await expect(story.locator('.card-header').first()).toContainText('hetzner-cloud');
    await expect(story.locator('.card-header').last()).toContainText('libvirt');
    await expect(story.locator('.server-type-option')).toHaveCount(4);
    await expect(story.locator('.server-type-option').first()).toContainText(
      '2 vCPU · 4 GB · 40 GB NVME',
    );

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker.png' });
  });

  // a server type belongs to a provider, so two providers can both offer a "small"; the
  // picker has to tell them apart by id, or one click would light up both cards
  test('marks only the clicked one of two server types sharing a name', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');

    await expect(story.locator('.server-type-option', { hasText: 'small' })).toHaveCount(2);
    await story
      .locator('.card', { hasText: 'libvirt' })
      .locator('.server-type-option', { hasText: 'small' })
      .click();

    await expect(story.locator('.server-type-option.active')).toHaveCount(1);
    await expect(
      story.locator('.card', { hasText: 'libvirt' }).locator('.server-type-option.active'),
    ).toHaveCount(1);

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker-same-name.png' });
  });

  test('marks the clicked server type as selected', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');

    await story.locator('.server-type-option', { hasText: 'cx33' }).click();

    await expect(story.locator('.server-type-option.active')).toHaveCount(1);
    await expect(story.locator('.server-type-option.active')).toContainText('cx33');

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker-selected.png' });
  });
});
