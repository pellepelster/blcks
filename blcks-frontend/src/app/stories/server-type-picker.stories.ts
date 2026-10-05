import { Meta, StoryObj } from '@storybook/angular';

import { ServerTypePickerStories } from './server-type-picker-stories';

const meta: Meta<ServerTypePickerStories> = {
  title: 'story-pages/ServerTypePicker',
  component: ServerTypePickerStories,
};

export default meta;

export const Page: StoryObj<ServerTypePickerStories> = {};
