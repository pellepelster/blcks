import { Meta, StoryObj } from '@storybook/angular';

import { EntityOverviewPanelStories } from './entity-overview-panel-stories';

// CSF wrapper exposing the Playwright-driven /stories/entity-overview-panel route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<EntityOverviewPanelStories> = {
  title: 'story-pages/EntityOverviewPanel',
  component: EntityOverviewPanelStories,
};

export default meta;

export const Page: StoryObj<EntityOverviewPanelStories> = {};
