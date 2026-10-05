import { expect, waitFor } from 'storybook/test';

const XSS_FLAG = '__blcksXss';

export const MARKUP_INJECTION_MARKER = 'blcks-markup-injection';

export const markupInjectionPayload = (label: string) =>
    `${label} <b>${MARKUP_INJECTION_MARKER}</b>` +
    `<img src="x" onerror="window.${XSS_FLAG}=true">` +
    `<a href="javascript:window.${XSS_FLAG}=true">link</a>` +
    `<script>window.${XSS_FLAG}=true</script>`;

export const expectMarkupInjectionSanitized = async ({
    canvasElement
}: {
    canvasElement: HTMLElement;
}) => {
    await waitFor(() =>
        expect(canvasElement.querySelector('b')?.textContent).toBe(MARKUP_INJECTION_MARKER)
    );

    const handlers = Array.from(canvasElement.querySelectorAll('*')).flatMap((element) =>
        element.getAttributeNames().filter((name) => name.startsWith('on'))
    );
    await expect(handlers).toEqual([]);
    await expect(canvasElement.querySelectorAll('script')).toHaveLength(0);
    await expect(canvasElement.querySelectorAll('a[href^="javascript:"]')).toHaveLength(0);
    await expect((window as unknown as Record<string, unknown>)[XSS_FLAG]).toBeUndefined();
};
