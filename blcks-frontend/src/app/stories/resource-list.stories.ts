import { Meta, StoryObj } from '@storybook/angular';

import { ResourceListStories } from './resource-list-stories';

const meta: Meta<ResourceListStories> = {
  title: 'story-pages/ResourceList',
  component: ResourceListStories,
};

export default meta;

export const Page: StoryObj<ResourceListStories> = {};
