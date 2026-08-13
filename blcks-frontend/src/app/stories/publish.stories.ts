import { Meta, StoryObj } from '@storybook/angular';

import { PublishStories } from './publish-stories';

// CSF wrapper exposing the Playwright-driven /stories/publish route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<PublishStories> = {
  title: 'story-pages/Publish',
  component: PublishStories,
};

export default meta;

export const Page: StoryObj<PublishStories> = {};
