import { Meta, StoryObj } from '@storybook/angular';

import { CopyButtonStories } from './copy-button-stories';

// CSF wrapper exposing the Playwright-driven /stories/copy-button route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<CopyButtonStories> = {
  title: 'story-pages/CopyButton',
  component: CopyButtonStories,
};

export default meta;

export const Page: StoryObj<CopyButtonStories> = {};
