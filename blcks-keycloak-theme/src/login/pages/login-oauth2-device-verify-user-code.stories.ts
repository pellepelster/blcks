import { Meta, StoryObj } from '@storybook/angular';
import { decorators, KcPageStory } from '../KcPageStory';

const meta: Meta<KcPageStory> = {
    title: 'login/login-oauth2-device-verify-user-code.ftl',
    component: KcPageStory,
    decorators: decorators,
    globals: {
        pageId: 'login-oauth2-device-verify-user-code.ftl'
    }
};

export default meta;
type Story = StoryObj<KcPageStory>;
export const Default: Story = {};

/** What a code that keycloak does not know, or that has run out, comes back as. */
export const InvalidCode: Story = {
    globals: {
        kcContext: {
            message: {
                type: 'error',
                summary: 'Invalid code, please try again.'
            }
        }
    }
};
