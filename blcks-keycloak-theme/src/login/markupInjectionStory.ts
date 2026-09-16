import { expect, waitFor } from 'storybook/test';

/** Marks that injected script ran. The `play` check below fails when it is set. */
const XSS_FLAG = '__blcksXss';

/** Visible text next to the payload, so `play` can wait until the page rendered it. */
export const MARKUP_INJECTION_MARKER = 'blcks-markup-injection';

/**
 * Attacker text as it can arrive in a Keycloak message parameter (for example an identity
 * provider name). Keycloakify's FTL does not sanitize it, so the theme must.
 */
export const markupInjectionPayload = (label: string) =>
    `${label} <b>${MARKUP_INJECTION_MARKER}</b>` +
    `<img src="x" onerror="window.${XSS_FLAG}=true">` +
    `<a href="javascript:window.${XSS_FLAG}=true">link</a>` +
    `<script>window.${XSS_FLAG}=true</script>`;

/**
 * `play` function for stories that render `markupInjectionPayload`. It fails when the page
 * keeps an event handler, a `script` element or a `javascript:` URL from the payload, or when
 * the injected script ran. The permitted `<b>` markup must stay.
 */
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
