import { Meta, StoryObj } from '@storybook/angular';
import { decorators, KcPageStory } from '../KcPageStory';

const meta: Meta<KcPageStory> = {
    title: 'login/login-update-password.ftl',
    component: KcPageStory,
    decorators: decorators,
    globals: {
        pageId: 'login-update-password.ftl'
    }
};

export default meta;
type Story = StoryObj<KcPageStory>;
export const Default: Story = {};

/** The variant rendered when the user changes the password from within the app. */
export const AppInitiatedAction: Story = {
    globals: {
        kcContext: {
            isAppInitiatedAction: true
        }
    }
};
