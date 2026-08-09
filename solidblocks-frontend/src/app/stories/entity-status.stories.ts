import { Meta, StoryObj } from '@storybook/angular';

import { EntityStatusStories } from './entity-status-stories';

// CSF wrapper exposing the Playwright-driven /stories/entity-status route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<EntityStatusStories> = {
  title: 'story-pages/EntityStatus',
  component: EntityStatusStories,
};

export default meta;

export const Page: StoryObj<EntityStatusStories> = {};
