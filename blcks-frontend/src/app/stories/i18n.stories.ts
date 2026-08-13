import { Meta, StoryObj } from '@storybook/angular';

import { I18nStories } from './i18n-stories';

// CSF wrapper exposing the Playwright-driven /stories/i18n route page in
// Storybook, so the catalog is browsable in one place.
const meta: Meta<I18nStories> = {
  title: 'story-pages/I18n',
  component: I18nStories,
};

export default meta;

export const Page: StoryObj<I18nStories> = {};
