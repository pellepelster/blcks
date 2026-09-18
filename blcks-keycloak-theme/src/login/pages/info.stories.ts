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

/** The finish-registration page from the email link: pending actions as a list. */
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

/** The confirmation shown after the registration email's actions are completed. */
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

/** Where `blcks-cli auth login` ends: keycloak reports the device sign-in through this page. */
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

/** Attacker markup in the message header and the message is sanitized. */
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
