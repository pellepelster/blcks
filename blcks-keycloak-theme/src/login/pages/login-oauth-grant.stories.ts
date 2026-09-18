import { Meta, StoryObj } from '@storybook/angular';
import { decorators, KcPageStory } from '../KcPageStory';

const meta: Meta<KcPageStory> = {
    title: 'login/login-oauth-grant.ftl',
    component: KcPageStory,
    decorators: decorators,
    globals: {
        pageId: 'login-oauth-grant.ftl'
    }
};

export default meta;
type Story = StoryObj<KcPageStory>;
export const Default: Story = {};

/** What `blcks-cli auth login` sends a person to, which is the reason this page has an override at all. */
export const CliSignIn: Story = {
    globals: {
        kcContext: {
            client: { clientId: 'blcks-cli', name: 'blcks cli' },
            oauth: {
                code: 'a-code',
                clientScopesRequested: [
                    { consentScreenText: 'Email address' },
                    { consentScreenText: 'User profile' }
                ]
            }
        }
    }
};
