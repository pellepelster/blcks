import type { StorybookConfig } from '@storybook/angular';

const config: StorybookConfig = {
  stories: ['../src/**/*.mdx', '../src/**/*.stories.@(js|jsx|mjs|ts|tsx)'],
  addons: [],
  framework: {
    name: '@analogjs/storybook-angular',
    options: {},
  },
  // Vite has no quietDeps default, unlike the Angular builder: without this the
  // Bootstrap layers blcks-theme pulls in report their @import rules on every run.
  viteFinal: async (config) => ({
    ...config,
    css: {
      ...config.css,
      preprocessorOptions: {
        ...config.css?.preprocessorOptions,
        scss: { ...config.css?.preprocessorOptions?.scss, quietDeps: true },
      },
    },
  }),
};
export default config;
