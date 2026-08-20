import { expect, test } from '@playwright/test';

/**
 * Story for the config-option renderer, showing every backend
 * `ConfigurationOption` type with a pre-populated value. Each control is
 * asserted and captured as a screenshot.
 */
test.describe('ConfigurationOption controls story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/config-option');
  });

  test('renders a text option as a plain input', async ({ page }) => {
    const story = page.locator('[data-story="text"]');
    const input = story.locator('input');

    await expect(input).toHaveAttribute('type', 'text');
    await expect(input).toHaveValue('db-primary');

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-text.png' });
  });

  test('renders a secret option as a masked input', async ({ page }) => {
    const story = page.locator('[data-story="secret"]');
    const input = story.locator('input');

    await expect(input).toHaveAttribute('type', 'password');
    await expect(input).toHaveValue('hunter2');

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-secret.png' });
  });

  test('renders a number option as a number input', async ({ page }) => {
    const story = page.locator('[data-story="number"]');
    const input = story.locator('input');

    await expect(input).toHaveAttribute('type', 'number');
    await expect(input).toHaveValue('5432');

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-number.png' });
  });

  test('renders a dropdown choice option as a select', async ({ page }) => {
    const story = page.locator('[data-story="choice-dropdown"]');
    const select = story.locator('select');

    await expect(select).toHaveValue('medium');
    await expect(select.locator('option:not([hidden])')).toHaveText(['Small', 'Medium', 'Large']);

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-choice-dropdown.png' });
  });

  test('renders a card choice option as a radio card grid', async ({ page }) => {
    const story = page.locator('[data-story="choice-card"]');
    const cards = story.getByRole('radio');

    await expect(cards).toHaveCount(3);
    await expect(story.locator('[aria-checked="true"]')).toHaveText('Large');

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-choice-card.png' });
  });

  test('renders a multi choice option as a checkbox list', async ({ page }) => {
    const story = page.locator('[data-story="choice-multi"]');

    await expect(story.getByRole('checkbox')).toHaveCount(3);
    await expect(story.getByRole('checkbox', { checked: true })).toHaveCount(2);
    await expect(story.getByLabel('Backups')).toBeChecked();
    await expect(story.getByLabel('Metrics')).toBeChecked();
    await expect(story.getByLabel('Alerting')).not.toBeChecked();

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-choice-multi.png' });
  });

  test('renders a tag choice option with the selections as badges', async ({ page }) => {
    const story = page.locator('[data-story="choice-tag"]');
    const badges = story.locator('.badge');

    await expect(badges).toHaveCount(2);
    await expect(badges.nth(0)).toContainText('EU Central');
    await expect(badges.nth(1)).toContainText('US East');

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-choice-tag.png' });

    // opening the control reveals the checkbox menu with all choices
    await story.locator('.tag-control').click();
    await expect(story.locator('.tag-menu').getByRole('checkbox')).toHaveCount(3);
  });

  test('renders a list option as item cards with an add dialog', async ({ page }) => {
    const story = page.locator('[data-story="list"]');

    await expect(story.locator('.card .card-body')).toHaveText(/name: data, size: 10/);
    await story.screenshot({ path: 'e2e/__screenshots__/config-option-list.png' });

    await story.getByRole('button', { name: 'Add' }).click();
    const modal = story.locator('.modal');
    await expect(modal).toBeVisible();
    await expect(modal.locator('input')).toHaveCount(2);
    await page.screenshot({ path: 'e2e/__screenshots__/config-option-list-modal.png' });

    await modal.locator('input').nth(0).fill('logs');
    await modal.locator('input').nth(1).fill('20');
    await modal.getByRole('button', { name: 'Add' }).click();

    await expect(story.locator('.card .card-body')).toHaveCount(2);
    await expect(story.locator('.card .card-body').nth(1)).toHaveText(/name: logs, size: 20/);
  });

  test('renders a keyvalue option as inline key/value rows', async ({ page }) => {
    const story = page.locator('[data-story="keyvalue"]');
    const inputs = story.locator('input');

    await expect(inputs).toHaveCount(4);
    await expect(inputs.nth(0)).toHaveValue('JAVA_OPTS');
    await expect(inputs.nth(1)).toHaveValue('-Xmx512m');
    await expect(inputs.nth(2)).toHaveValue('LOG_LEVEL');
    await expect(inputs.nth(3)).toHaveValue('info');

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-keyvalue.png' });

    await story.getByRole('button', { name: 'Add' }).click();
    await expect(story.locator('input')).toHaveCount(6);
  });

  test('renders an artifact option outside an editor as unavailable rather than a dead upload', async ({
    page,
  }) => {
    const story = page.locator('[data-story="artifact"]');

    await expect(story.getByText('Available once the service has been created.')).toBeVisible();
    // no upload control, because there is nothing to upload to yet
    await expect(story.locator('input[type=file]')).toHaveCount(0);

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-artifact.png' });
  });

  test('renders an unregistered custom option as a placeholder', async ({ page }) => {
    const story = page.locator('[data-story="custom"]');

    await expect(story.locator('.text-danger')).toHaveText(
      'No control registered for "story-custom".',
    );

    await story.screenshot({ path: 'e2e/__screenshots__/config-option-custom.png' });
  });
});
