import { Meta, StoryObj } from '@storybook/angular';

import { WizardShellStories } from './wizard-shell-stories';

// CSF wrapper exposing the Playwright-driven /stories/wizard-shell route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<WizardShellStories> = {
  title: 'story-pages/WizardShell',
  component: WizardShellStories,
};

export default meta;

export const Page: StoryObj<WizardShellStories> = {};
