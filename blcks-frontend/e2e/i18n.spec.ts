import { expect, test } from '@playwright/test';

/**
 * Story for the translation catalog: the page-header subtitles and plural forms in
 * both locales. The switch has to re-render in place - a full reload would mean the
 * catalog is not reactive - so the switching test plants a sentinel on `window` and
 * checks it survived.
 */
test.describe('I18n story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/i18n');
  });

  test('renders the page-header subtitles in English', async ({ page }) => {
    const story = page.locator('[data-story="subtitles"]');

    await expect(
      story.getByText('Pick a service and an environment, and blcks rolls it out for you.'),
    ).toBeVisible();
    await expect(
      story.getByText(/^This domain points at one service in one environment\./),
    ).toBeVisible();
    await expect(story.getByText(/^Pick which service type you want to create\./)).toBeVisible();

    await story.screenshot({ path: 'e2e/__screenshots__/i18n-subtitles-en.png' });
  });

  test('switches every subtitle to German without reloading the page', async ({ page }) => {
    await page.evaluate(() => ((window as { __alive?: boolean }).__alive = true));

    await page.locator('[data-locale="de"]').click();

    const story = page.locator('[data-story="subtitles"]');
    await expect(
      story.getByText(
        'Wählen Sie einen Service und eine Umgebung, und blcks rollt ihn für Sie aus.',
      ),
    ).toBeVisible();
    await expect(
      story.getByText(/^Diese Domain verweist auf einen Service in einer Umgebung\./),
    ).toBeVisible();
    await expect(
      story.getByText(/^Wählen Sie, welchen Service-Typ Sie erstellen wollen\./),
    ).toBeVisible();
    await expect(page.locator('[data-active-locale]')).toHaveText('de');

    // Survives only if the switch re-rendered in place instead of navigating.
    expect(await page.evaluate(() => (window as { __alive?: boolean }).__alive)).toBe(true);

    await story.screenshot({ path: 'e2e/__screenshots__/i18n-subtitles-de.png' });
  });

  test('renders the German plural forms for each count', async ({ page }) => {
    await page.locator('[data-locale="de"]').click();

    const story = page.locator('[data-story="plurals"]');
    const domains = story.locator('[data-plural="domains.listOverview.count"] td');
    await expect(domains.nth(1)).toHaveText('0 Domains');
    await expect(domains.nth(2)).toHaveText('1 Domain');
    await expect(domains.nth(5)).toHaveText('1.337 Domains');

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
