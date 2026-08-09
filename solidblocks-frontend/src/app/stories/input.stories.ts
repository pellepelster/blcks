import { Meta, StoryObj } from '@storybook/angular';

import { InputStories } from './input-stories';

// CSF wrapper exposing the Playwright-driven /stories/input route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<InputStories> = {
  title: 'story-pages/Input',
  component: InputStories,
};

export default meta;

export const Page: StoryObj<InputStories> = {};
