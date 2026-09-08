import { Meta, StoryObj } from '@storybook/angular';

import { PaginatorStories } from './paginator-stories';

// CSF wrapper exposing the Playwright-driven /stories/paginator route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<PaginatorStories> = {
  title: 'story-pages/Paginator',
  component: PaginatorStories,
};

export default meta;

export const Page: StoryObj<PaginatorStories> = {};
