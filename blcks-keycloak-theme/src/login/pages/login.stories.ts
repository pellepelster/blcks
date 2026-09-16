import { Meta, StoryObj } from '@storybook/angular';
import { decorators, KcPageStory } from '../KcPageStory';
import { expectMarkupInjectionSanitized, markupInjectionPayload } from '../markupInjectionStory';

const meta: Meta<KcPageStory> = {
    title: 'login/login.ftl',
    component: KcPageStory,
    decorators: decorators,
    globals: {
        pageId: 'login.ftl'
    }
};

export default meta;
type Story = StoryObj<KcPageStory>;
export const Default: Story = {};

/** Attacker markup in the message, the realm name and an identity provider name is sanitized. */
export const MarkupInjection: Story = {
    globals: {
        kcContext: {
            realm: {
                password: true,
                displayNameHtml: markupInjectionPayload('Realm')
            },
            message: {
                type: 'error',
                summary: markupInjectionPayload('Message')
            },
            social: {
                providers: [
                    {
                        alias: 'evil',
                        providerId: 'oidc',
                        loginUrl: '#',
                        displayName: markupInjectionPayload('Provider'),
                        iconClasses: ''
                    }
                ]
            }
        }
    },
    play: expectMarkupInjectionSanitized
};
