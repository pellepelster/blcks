import { expect, test } from '@playwright/test';

/** Story for the shared wizard shell: the stepper, the footer, and what each reports. */
test.describe('Wizard shell story', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/stories/wizard-shell');
  });

  test('marks the current step and numbers the ones after it', async ({ page }) => {
    const story = page.locator('[data-story="wizard-shell"]');

    await expect(story.locator('.stepper-item')).toHaveCount(4);
    await expect(story.locator('.stepper-item.current')).toHaveCount(1);
    await expect(story.locator('.stepper-item.current')).toContainText('Service');
    await expect(story).toContainText('Step 1: Service');

    await story.screenshot({ path: 'e2e/__screenshots__/wizard-shell.png' });
  });

  test('walks forward and back, ticking off the steps behind it', async ({ page }) => {
    const story = page.locator('[data-story="wizard-shell"]');

    await story.getByRole('button', { name: 'Continue' }).click();
    await expect(story.locator('.stepper-item.current')).toContainText('Version');
    await expect(story.locator('.stepper-item.done')).toHaveCount(1);

    await story.getByRole('button', { name: '← Back' }).click();
    await expect(story.locator('.stepper-item.current')).toContainText('Service');
    await expect(story.locator('.stepper-item.done')).toHaveCount(0);
  });

  // the last step submits rather than continues, so the host projects its own button there
  test('hands the last step over to the projected submit action', async ({ page }) => {
    const story = page.locator('[data-story="wizard-shell"]');

    for (let step = 0; step < 3; step++) {
      await story.getByRole('button', { name: 'Continue' }).click();
    }

    await expect(story.locator('.stepper-item.current')).toContainText('Server');
    await expect(story.getByRole('button', { name: 'Deploy' })).toBeVisible();
    await expect(story.getByRole('button', { name: 'Continue' })).toHaveCount(0);

    await story.screenshot({ path: 'e2e/__screenshots__/wizard-shell-last.png' });
  });

  test('refuses to continue while the step is not answered', async ({ page }) => {
    const story = page.locator('[data-story="wizard-shell-blocked"]');

    await expect(story.getByRole('button', { name: 'Continue' })).toBeDisabled();
    await expect(story.getByRole('button', { name: '← Back' })).toBeEnabled();
  });
});
