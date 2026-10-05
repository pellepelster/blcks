import { Meta, StoryObj } from '@storybook/angular';

import { EntityStatusStories } from './entity-status-stories';

const meta: Meta<EntityStatusStories> = {
  title: 'story-pages/EntityStatus',
  component: EntityStatusStories,
};

export default meta;

export const Page: StoryObj<EntityStatusStories> = {};
