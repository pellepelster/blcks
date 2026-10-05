import { Meta, StoryObj } from '@storybook/angular';
import { expect, waitFor } from 'storybook/test';
import { decorators, KcPageStory } from '../KcPageStory';
import { expectMarkupInjectionSanitized, markupInjectionPayload } from '../markupInjectionStory';

const meta: Meta<KcPageStory> = {
    title: 'login/error.ftl',
    component: KcPageStory,
    decorators: decorators,
    globals: {
        pageId: 'error.ftl'
    }
};

export default meta;
type Story = StoryObj<KcPageStory>;
export const Default: Story = {};

export const ExpiredActionLink: Story = {
    globals: {
        kcContext: {
            client: { clientId: 'blcks-frontend', baseUrl: undefined },
            message: {
                type: 'error',
                summary: 'Action expired. Please continue with login now.'
            }
        }
    },
    play: async ({ canvasElement }) => {
        await waitFor(() => expect(canvasElement.querySelector('#login')).not.toBeNull());
        expect(canvasElement.querySelector('#backToApplication')).toBeNull();
    }
};

export const WithClient: Story = {
    globals: {
        kcContext: {
            client: { clientId: 'blcks-frontend', baseUrl: 'https://console.example.com' },
            message: { type: 'error', summary: 'Invalid parameter: redirect_uri' }
        }
    },
    play: async ({ canvasElement }) => {
        await waitFor(() =>
            expect(canvasElement.querySelector('#backToApplication')?.getAttribute('href')).toBe(
                'https://console.example.com'
            )
        );
        expect(canvasElement.querySelector('#login')).toBeNull();
    }
};

export const MarkupInjection: Story = {
    globals: {
        kcContext: {
            message: {
                type: 'error',
                summary: markupInjectionPayload('Error')
            }
        }
    },
    play: expectMarkupInjectionSanitized
};
