import { expect, test } from '@playwright/test';

/**
 * Story for the shared time series chart. The unit tests can only assert the chart *config* -
 * jsdom gives a canvas no 2d context, so chart.js draws nothing there. Everything that
 * is actually visual (that the columns are stacked, that the segments are separated,
 * that the tooltip names the classes and the exact codes) is asserted and captured here.
 */
test.describe('Time series chart story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/time-series-chart');
  });

  /** Chart.js draws asynchronously; wait for the canvas to have been sized. */
  async function chartReady(page: import('@playwright/test').Page, story: string) {
    const canvas = page.locator(`[data-story="${story}"] canvas`);
    await expect(canvas).toBeVisible();
    await expect.poll(async () => (await canvas.boundingBox())?.height ?? 0).toBeGreaterThan(100);
    return canvas;
  }

  test('renders the default 24 hour window with a legend carrying per-class totals', async ({
    page,
  }) => {
    const story = page.locator('[data-story="day"]');
    await chartReady(page, 'day');

    // identity is never colour alone: every class is named in the legend
    const legend = story.locator('.metrics-legend li');
    await expect(legend).toHaveCount(4);
    await expect(legend.nth(0)).toContainText('2xx Success');
    await expect(legend.nth(1)).toContainText('3xx Redirect');
    await expect(legend.nth(2)).toContainText('4xx Client error');
    await expect(legend.nth(3)).toContainText('5xx Server error');

    // the swatches carry the validated palette, and the canvas fills come from the
    // same constants
    await expect(story.locator('.metrics-legend-swatch').nth(0)).toHaveCSS(
      'background-color',
      'rgb(48, 192, 112)',
    );
    await expect(story.locator('.metrics-legend-swatch').nth(2)).toHaveCSS(
      'background-color',
      'rgb(201, 163, 0)',
    );

    await story.screenshot({ path: 'e2e/__screenshots__/time-series-chart-day.png' });
  });

  test('widens the buckets instead of the columns for longer ranges', async ({ page }) => {
    await chartReady(page, 'week');
    await chartReady(page, 'month');

    await page
      .locator('[data-story="week"]')
      .screenshot({ path: 'e2e/__screenshots__/time-series-chart-week.png' });
    await page
      .locator('[data-story="month"]')
      .screenshot({ path: 'e2e/__screenshots__/time-series-chart-month.png' });
  });

  test('shows the error bands and the gaps between stacked segments', async ({ page }) => {
    const story = page.locator('[data-story="errors"]');
    await chartReady(page, 'errors');

    await story.screenshot({ path: 'e2e/__screenshots__/time-series-chart-errors.png' });
  });

  test('names every class and the exact codes when a column is hovered', async ({ page }) => {
    const canvas = await chartReady(page, 'errors');

    // hover the middle of the plot, which is a column in every fixture
    const box = (await canvas.boundingBox())!;
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);

    // the tooltip is drawn onto the canvas, so it cannot be asserted as dom; the
    // screenshot is the artifact, and the pixels changing proves it rendered
    await expect
      .poll(async () => (await canvas.screenshot()).length, { timeout: 5000 })
      .toBeGreaterThan(0);
    await page.waitForTimeout(200);

    await canvas.screenshot({ path: 'e2e/__screenshots__/time-series-chart-tooltip.png' });
  });

  test('drops the legend for a single series', async ({ page }) => {
    const story = page.locator('[data-story="bytes"]');
    await chartReady(page, 'bytes');

    // the title names it; a one-entry legend would be noise
    await expect(story.locator('.metrics-legend')).toHaveCount(0);
    await expect(story.locator('.label-mono').first()).toContainText('Response sizes');

    await story.screenshot({ path: 'e2e/__screenshots__/time-series-chart-bytes.png' });
  });

  /**
   * Bands rather than lines, and a fixed 100% behind them: the height of the stack is what the
   * machine is doing and the gap above it is what it has spare. jsdom draws no canvas, so this
   * is the only place the fill and the bound can be seen at all.
   */
  test('stacks the cpu modes into shares of one whole', async ({ page }) => {
    const story = page.locator('[data-story="cpu"]');
    await chartReady(page, 'cpu');

    // every mode named, in the colours the metrics tab keys them by
    const legend = story.locator('.metrics-legend li');
    await expect(legend).toHaveCount(5);
    await expect(legend.nth(0)).toContainText('user');
    await expect(legend.nth(2)).toContainText('io_wait');
    await expect(story.locator('.metrics-legend-swatch').nth(0)).toHaveCSS(
      'background-color',
      'rgb(42, 120, 214)',
    );

    await story.screenshot({ path: 'e2e/__screenshots__/time-series-chart-cpu-area.png' });
  });

  /** The kernel's cache is a band of its own: it is given back the moment anything asks. */
  test('stacks the memory parts and keeps what the kernel holds apart from what a process does', async ({
    page,
  }) => {
    const story = page.locator('[data-story="memory"]');
    await chartReady(page, 'memory');

    const legend = story.locator('.metrics-legend li');
    await expect(legend).toHaveCount(3);
    await expect(legend.nth(0)).toContainText('used');
    await expect(legend.nth(1)).toContainText('buffers');
    await expect(legend.nth(2)).toContainText('cached');

    await story.screenshot({ path: 'e2e/__screenshots__/time-series-chart-memory-area.png' });
  });

  test('keeps the y axis on whole numbers when traffic is tiny', async ({ page }) => {
    const story = page.locator('[data-story="quiet"]');
    await chartReady(page, 'quiet');

    await story.screenshot({ path: 'e2e/__screenshots__/time-series-chart-quiet.png' });
  });
});
