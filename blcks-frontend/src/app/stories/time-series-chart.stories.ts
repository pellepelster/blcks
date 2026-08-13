import { Meta, StoryObj } from '@storybook/angular';

import { TimeSeriesChartStories } from './time-series-chart-stories';

// CSF wrapper exposing the Playwright-driven /stories/time-series-chart route page in
// Storybook, so the visual catalog is browsable in one place.
const meta: Meta<TimeSeriesChartStories> = {
  title: 'story-pages/TimeSeriesChart',
  component: TimeSeriesChartStories,
};

export default meta;

export const Page: StoryObj<TimeSeriesChartStories> = {};
