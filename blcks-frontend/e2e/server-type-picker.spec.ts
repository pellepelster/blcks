import { expect, test } from '@playwright/test';

/** Story for the shared server type picker: provider grouping and selection state. */
test.describe('Server type picker story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/server-type-picker');
  });

  // grouped by provider name, so the two hetzner-cloud providers are two groups, and sorted
  // by that name
  test('groups the server types by provider', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');
    const groups = story.locator('optgroup');

    await expect(groups).toHaveCount(3);
    await expect(groups.nth(0)).toHaveAttribute('label', 'Hetzner Cloud, Nuremberg');
    await expect(groups.nth(1)).toHaveAttribute('label', 'Hetzner Cloud, Falkenstein');
    // the provider with no description is labelled by its name alone
    await expect(groups.nth(2)).toHaveAttribute('label', 'libvirt-local');

    // the placeholder, and one option per server type
    await expect(story.locator('option')).toHaveCount(5);
    await expect(groups.nth(0).locator('option').first()).toHaveText(
      'small · 1 vCPU · 2 GB · 20 GB NVME',
    );

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker.png' });
  });

  // a server type belongs to a provider, so two providers can both offer a "small"; the picker
  // has to tell them apart by id, or choosing one would be choosing either
  test('tells two server types sharing a name apart', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');
    const select = story.locator('select');

    await expect(story.getByRole('option', { name: /^small · / })).toHaveCount(2);
    await select.selectOption({ label: 'small · 2 vCPUs · 2 GB · 20 GB SSD' });

    await expect(select).toHaveValue('44444444-4444-4444-4444-444444444444');

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker-same-name.png' });
  });

  test('keeps the chosen server type, and clears it again', async ({ page }) => {
    const story = page.locator('[data-story="server-type-picker"]');
    const select = story.locator('select');

    await select.selectOption({ label: 'cx33 · 4 vCPUs · 8 GB · 80 GB NVME' });
    await expect(select).toHaveValue('22222222-2222-2222-2222-222222222222');

    await story.screenshot({ path: 'e2e/__screenshots__/server-type-picker-selected.png' });

    // the placeholder is a choice of its own: it reports no server type
    await select.selectOption('');
    await expect(select).toHaveValue('');
  });
});
