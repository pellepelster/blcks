import { Meta, StoryObj } from '@storybook/angular';
import { decorators, KcPageStory } from '../KcPageStory';
import { expectMarkupInjectionSanitized, markupInjectionPayload } from '../markupInjectionStory';

const meta: Meta<KcPageStory> = {
    title: 'login/info.ftl',
    component: KcPageStory,
    decorators: decorators,
    globals: {
        pageId: 'info.ftl'
    }
};

export default meta;
type Story = StoryObj<KcPageStory>;
export const Default: Story = {};

export const RequiredActions: Story = {
    globals: {
        kcContext: {
            message: {
                type: 'info',
                summary: 'Perform the following action(s)'
            },
            requiredActions: ['UPDATE_PASSWORD', 'VERIFY_EMAIL'],
            actionUri: '#'
        }
    }
};

export const AccountUpdated: Story = {
    globals: {
        kcContext: {
            messageHeader: 'Your account has been updated',
            message: {
                type: 'success',
                summary: 'Your account has been updated.'
            }
        }
    }
};

export const DeviceLoginSuccessful: Story = {
    globals: {
        kcContext: {
            messageHeader: 'Device Login Successful',
            message: {
                type: 'success',
                summary: 'You may close this browser window and go back to your device.'
            },
            skipLink: true
        }
    }
};

export const MarkupInjection: Story = {
    globals: {
        kcContext: {
            messageHeader: markupInjectionPayload('Header'),
            message: {
                type: 'info',
                summary: markupInjectionPayload('Info')
            }
        }
    },
    play: expectMarkupInjectionSanitized
};
