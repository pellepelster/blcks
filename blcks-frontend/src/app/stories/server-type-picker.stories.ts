import { Meta, StoryObj } from '@storybook/angular';

import { ServerTypePickerStories } from './server-type-picker-stories';

// CSF wrapper exposing the Playwright-driven /stories/server-type-picker route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<ServerTypePickerStories> = {
  title: 'story-pages/ServerTypePicker',
  component: ServerTypePickerStories,
};

export default meta;

export const Page: StoryObj<ServerTypePickerStories> = {};
