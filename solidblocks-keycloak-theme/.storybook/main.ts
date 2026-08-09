import type { StorybookConfig } from '@storybook/angular';

const config: StorybookConfig = {
    stories: ['../src/**/*.mdx', '../src/**/*.stories.@(js|jsx|mjs|ts|tsx)'],
    addons: [],
    framework: {
        name: '@analogjs/storybook-angular',
        options: {}
    },
    // Keycloakify's mock kcContext points the default theme stylesheets at
    // `/keycloakify-dev-resources/...`. Serve Keycloak's bundled default
    // resources from there so stories render with the real login styles.
    staticDirs: [{ from: '../node_modules/keycloakify/res/public', to: '/' }]
};
export default config;
