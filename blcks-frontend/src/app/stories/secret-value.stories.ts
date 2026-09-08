import { Meta, StoryObj } from '@storybook/angular';

import { SecretValueStories } from './secret-value-stories';

// CSF wrapper exposing the Playwright-driven /stories/secret-value route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<SecretValueStories> = {
  title: 'story-pages/SecretValue',
  component: SecretValueStories,
};

export default meta;

export const Page: StoryObj<SecretValueStories> = {};
