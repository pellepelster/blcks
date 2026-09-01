import { Meta, StoryObj } from '@storybook/angular';

import { ResourceListStories } from './resource-list-stories';

// CSF wrapper exposing the Playwright-driven /stories/resource-list route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<ResourceListStories> = {
  title: 'story-pages/ResourceList',
  component: ResourceListStories,
};

export default meta;

export const Page: StoryObj<ResourceListStories> = {};
