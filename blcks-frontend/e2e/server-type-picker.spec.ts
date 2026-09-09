import { expect, test } from '@playwright/test';

/** Story for the shared server type picker: provider grouping and selection state. */
test.describe('Server type picker story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/server-type-picker');
  });

  // grouped by provider name, so the two hetzner-cloud providers are two cards, and sorted
  // by that name
  test('groups the server types by provider', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');
    const headers = story.locator('.card-header');

    await expect(story.locator('.card')).toHaveCount(3);
    await expect(headers.nth(0)).toContainText('hetzner-cloud-nbg');
    await expect(headers.nth(1)).toContainText('hetzner-cloud-shared');
    await expect(headers.nth(2)).toContainText('libvirt-local');
    await expect(story.locator('.server-type-option')).toHaveCount(4);
    await expect(story.locator('.server-type-option').first()).toContainText(
      '1 vCPU · 2 GB · 20 GB NVME',
    );

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker.png' });
  });

  // the description is optional: a provider that has one shows it next to its name, and one
  // that has none is labelled by the name alone
  test('shows the provider description where there is one', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');
    const headers = story.locator('.card-header');

    await expect(headers.nth(0)).toContainText('Hetzner Cloud, Nuremberg');
    await expect(headers.nth(1)).toContainText('Hetzner Cloud, Falkenstein');
    await expect(headers.nth(2)).toHaveText('libvirt-local');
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
