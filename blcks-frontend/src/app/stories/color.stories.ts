import { Meta, StoryObj } from '@storybook/angular';

import { ColorStories } from './color-stories';

const meta: Meta<ColorStories> = {
  title: 'story-pages/Colors',
  component: ColorStories,
};

export default meta;

export const Page: StoryObj<ColorStories> = {};
