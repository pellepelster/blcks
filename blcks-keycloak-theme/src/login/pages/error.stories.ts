import { Meta, StoryObj } from '@storybook/angular';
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

/** The page an expired activation or reset link lands on. */
export const ExpiredActionLink: Story = {
    globals: {
        kcContext: {
            message: {
                type: 'error',
                summary: 'Action expired. Please continue with login now.'
            }
        }
    }
};

/** Attacker markup in the error message is sanitized. */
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
