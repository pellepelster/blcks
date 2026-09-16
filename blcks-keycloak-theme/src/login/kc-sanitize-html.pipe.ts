import { inject, Pipe, type PipeTransform } from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { kcSanitize } from 'keycloakify/lib/kcSanitize';

/**
 * Sanitizes a Keycloak message for `[innerHTML]`.
 *
 * Use this pipe, not `kcSanitize: 'html'` from `@keycloakify/angular`: that pipe only calls
 * `bypassSecurityTrustHtml`. Keycloakify's FTL gives `kcContext` values raw, without the
 * server-side `kcSanitize()` of stock Keycloak templates. This pipe applies the same policy
 * (Keycloakify's port of `KeycloakSanitizerMethod`) in the browser, before it marks the result
 * as trusted. The policy keeps the markup Keycloak permits (for example `<a href>`, `<b>`,
 * `<br>`) and removes scripts, event handlers and `javascript:` URLs.
 */
@Pipe({ name: 'kcSanitizeHtml' })
export class KcSanitizeHtmlPipe implements PipeTransform {
    readonly #sanitizer = inject(DomSanitizer);

    transform(value: string | null | undefined): SafeHtml {
        return this.#sanitizer.bypassSecurityTrustHtml(kcSanitize(value ?? ''));
    }
}
