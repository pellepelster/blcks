import { Meta, StoryObj } from '@storybook/angular';

import { SecretValueStories } from './secret-value-stories';

const meta: Meta<SecretValueStories> = {
  title: 'story-pages/SecretValue',
  component: SecretValueStories,
};

export default meta;

export const Page: StoryObj<SecretValueStories> = {};
