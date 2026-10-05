import { Meta, StoryObj } from '@storybook/angular';

import { PaginatorStories } from './paginator-stories';

const meta: Meta<PaginatorStories> = {
  title: 'story-pages/Paginator',
  component: PaginatorStories,
};

export default meta;

export const Page: StoryObj<PaginatorStories> = {};
