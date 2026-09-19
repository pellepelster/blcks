import { expect, test } from '@playwright/test';

/**
 * Story for the help system: the `?` beside a title opens the drawer in the shell, the drawer
 * shows the view's text, the active tab's section and the terms, Escape and `?` close and open
 * it, a field's `?` opens its explanation under the label, and the locale switch re-renders
 * every text in place.
 */
test.describe('Help story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/help');
  });

  test('opens the drawer from the title and closes it with Escape', async ({ page }) => {
    const drawer = page.locator('[data-help-drawer]');
    await expect(drawer).toBeHidden();

    await page.locator('[data-story="header"] [data-help-toggle]').click();
    await expect(drawer).toBeVisible();
    await expect(
      drawer.getByText('A service is the workload you run.', { exact: false }),
    ).toBeVisible();
    await expect(drawer.getByText('Tab: Logs')).toBeVisible();
    // a glossary term is a definition entry; the same words also appear in a paragraph
    await expect(drawer.locator('dt', { hasText: 'Service type' })).toBeVisible();
    await drawer.screenshot({ path: 'e2e/__screenshots__/help-drawer-en.png' });

    await page.keyboard.press('Escape');
    await expect(drawer).toBeHidden();
  });

  test('toggles the drawer with the ? key outside a field', async ({ page }) => {
    const drawer = page.locator('[data-help-drawer]');
    // a key press does not wait for the app; the toggle being there means it listens
    await expect(page.locator('[data-story="header"] [data-help-toggle]')).toBeVisible();

    await page.keyboard.press('?');
    await expect(drawer).toBeVisible();
    await page.keyboard.press('?');
    await expect(drawer).toBeHidden();

    // typing into a field must not toggle it
    await page.locator('[data-story="field"] input').press('?');
    await expect(drawer).toBeHidden();
  });

  test('opens a field explanation under its label', async ({ page }) => {
    const field = page.locator('[data-story="field"]');
    await expect(field.locator('[data-field-help]')).toBeHidden();

    await field.locator('[data-field-help-toggle]').click();
    await expect(field.locator('[data-field-help]')).toBeVisible();
    await expect(
      field.getByText('The name identifies the environment', { exact: false }),
    ).toBeVisible();
    await field.screenshot({ path: 'e2e/__screenshots__/help-field-en.png' });
  });

  test('switches every help text to German without reloading the page', async ({ page }) => {
    await page.evaluate(() => ((window as { __alive?: boolean }).__alive = true));

    await page.locator('[data-locale="de"]').click();

    const texts = page.locator('[data-story="texts"]');
    await expect(
      texts
        .locator('[data-help-key="services.view.help"]')
        .getByText('Ein Service ist der Workload, den Sie betreiben.', { exact: false }),
    ).toBeVisible();
    await expect(page.locator('[data-active-locale]')).toHaveText('de');

    expect(await page.evaluate(() => (window as { __alive?: boolean }).__alive)).toBe(true);
  });
});
