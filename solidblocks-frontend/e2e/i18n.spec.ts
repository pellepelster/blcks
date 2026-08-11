import { expect, test } from '@playwright/test';

/**
 * Story for the translation catalog: the page-header subtitles and plural forms in
 * both locales. The switch has to re-render in place — a full reload would mean the
 * catalog is not reactive — so the switching test plants a sentinel on `window` and
 * checks it survived.
 */
test.describe('I18n story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/i18n');
  });

  test('renders the page-header subtitles in English', async ({ page }) => {
    const story = page.locator('[data-story="subtitles"]');

    await expect(story.getByText('choose a server type to provision')).toBeVisible();
    await expect(story.getByText('Deploy a service to an environment')).toBeVisible();
    await expect(story.getByText('domain', { exact: true })).toBeVisible();
    await expect(story.getByText('pages', { exact: true })).toBeVisible();
    await expect(story.getByText('Choose a service type')).toBeVisible();

    await story.screenshot({ path: 'e2e/__screenshots__/i18n-subtitles-en.png' });
  });

  test('switches every subtitle to German without reloading the page', async ({ page }) => {
    await page.evaluate(() => ((window as { __alive?: boolean }).__alive = true));

    await page.locator('[data-locale="de"]').click();

    const story = page.locator('[data-story="subtitles"]');
    await expect(story.getByText('Servertyp zum Bereitstellen wählen')).toBeVisible();
    await expect(story.getByText('Einen Service in einer Umgebung bereitstellen')).toBeVisible();
    await expect(story.getByText('Service-Typ wählen')).toBeVisible();
    await expect(page.locator('[data-active-locale]')).toHaveText('de');

    // Survives only if the switch re-rendered in place instead of navigating.
    expect(await page.evaluate(() => (window as { __alive?: boolean }).__alive)).toBe(true);

    await story.screenshot({ path: 'e2e/__screenshots__/i18n-subtitles-de.png' });
  });

  test('renders the German plural forms for each count', async ({ page }) => {
    await page.locator('[data-locale="de"]').click();

    const story = page.locator('[data-story="plurals"]');
    const entries = story.locator('[data-plural="activityLog.list.count"] td');
    await expect(entries.nth(1)).toHaveText('0 Einträge');
    await expect(entries.nth(2)).toHaveText('1 Eintrag');
    await expect(entries.nth(5)).toHaveText('1.337 Einträge');

    // German "Server" is invariant in the plural.
    const servers = story.locator('[data-plural="servers.list.count"] td');
    await expect(servers.nth(2)).toHaveText('1 Server');
    await expect(servers.nth(3)).toHaveText('2 Server');

    // The adjective declines with the noun.
    const services = story.locator('[data-plural="services.listOverview.count"] td');
    await expect(services.nth(2)).toHaveText('1 verwalteter Service');
    await expect(services.nth(3)).toHaveText('2 verwaltete Services');

    await story.screenshot({ path: 'e2e/__screenshots__/i18n-plurals-de.png' });
  });

  test('keeps the document language attribute in sync', async ({ page }) => {
    await page.locator('[data-locale="de"]').click();
    await expect(page.locator('html')).toHaveAttribute('lang', 'de');

    await page.locator('[data-locale="en"]').click();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
  });
});
