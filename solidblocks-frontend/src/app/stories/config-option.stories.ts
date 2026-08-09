import { Meta, StoryObj } from '@storybook/angular';

import { ConfigOptionStories } from './config-option-stories';

// CSF wrapper exposing the Playwright-driven /stories/config-option route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<ConfigOptionStories> = {
  title: 'story-pages/ConfigOption',
  component: ConfigOptionStories,
};

export default meta;

export const Page: StoryObj<ConfigOptionStories> = {};
