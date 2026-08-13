import { Meta, StoryObj } from '@storybook/angular';

import { ColorStories } from './color-stories';

// CSF wrapper exposing the Playwright-driven /stories/color route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<ColorStories> = {
  title: 'story-pages/Colors',
  component: ColorStories,
};

export default meta;

export const Page: StoryObj<ColorStories> = {};
