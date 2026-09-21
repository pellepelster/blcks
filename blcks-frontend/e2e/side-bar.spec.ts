import { expect, test } from '@playwright/test';

/**
 * Story for the side bar at the reference phone width of FRONTEND.md: it is closed behind a top
 * bar, opens over the content, and a link, the backdrop and Escape close it. The logout is on the
 * screen, and a wide table scrolls in its card and not with the page.
 */
test.describe('Side bar story, phone width', () => {
  test.use({ viewport: { width: 360, height: 740 } });

  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/side-bar');
  });

  test('is closed behind the top bar, and opens over the content', async ({ page }) => {
    const toggle = page.getByRole('button', { name: 'Open the navigation' });
    const panel = page.locator('.sidebar');

    await expect(toggle).toBeVisible();
    await expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await expect(panel).toBeHidden();
    await page.screenshot({ path: 'e2e/__screenshots__/side-bar-phone-closed.png' });

    await toggle.click();
    await expect(panel).toBeVisible();
    await expect(panel).toBeFocused();
    await expect(page.getByRole('button', { name: 'Close the navigation' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
    // the only logout of the console is in the side bar, thus it must be on the screen
    await expect(page.getByRole('button', { name: 'Log out' })).toBeInViewport();

    // settled, not sliding: the screenshot below is of the state a reader stops at
    await expect.poll(async () => (await panel.boundingBox())?.x).toBe(0);
    await page.screenshot({ path: 'e2e/__screenshots__/side-bar-phone-open.png' });
  });

  test('closes with Escape, with the backdrop and with a link', async ({ page }) => {
    const toggle = page.locator('.topbar-toggle');
    const panel = page.locator('.sidebar');

    await toggle.click();
    await expect(panel).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(panel).toBeHidden();
    await expect(toggle).toBeFocused();

    await toggle.click();
    await expect(panel).toBeVisible();
    // the side bar is at most 85 % wide, thus the right edge is the backdrop
    await page.mouse.click(350, 400);
    await expect(panel).toBeHidden();

    await toggle.click();
    await panel.getByRole('link', { name: 'Domains' }).click();
    await expect(panel).toBeHidden();
  });

  test('a wide table scrolls in its card, and the page does not scroll sideways', async ({
    page,
  }) => {
    const card = page.locator('[data-story="wide-table"]');
    await expect(card).toBeVisible();

    const widths = await card.evaluate((element) => ({
      scroll: element.scrollWidth,
      client: element.clientWidth,
      page: document.documentElement.scrollWidth,
      viewport: window.innerWidth,
    }));
    expect(widths.scroll).toBeGreaterThan(widths.client);
    expect(widths.page).toBeLessThanOrEqual(widths.viewport);
  });
});

test.describe('Side bar story, desktop width', () => {
  test.use({ viewport: { width: 1280, height: 800 } });

  test('is docked, with no top bar', async ({ page }) => {
    await page.goto('/stories/side-bar');

    await expect(page.locator('.sidebar')).toBeVisible();
    await expect(page.locator('.topbar')).toBeHidden();
    await expect(page.getByRole('link', { name: 'Domains' })).toBeVisible();
  });
});
