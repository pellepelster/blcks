import { inject, Pipe, type PipeTransform } from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { kcSanitize } from 'keycloakify/lib/kcSanitize';

@Pipe({ name: 'kcSanitizeHtml' })
export class KcSanitizeHtmlPipe implements PipeTransform {
    readonly #sanitizer = inject(DomSanitizer);

    transform(value: string | null | undefined): SafeHtml {
        return this.#sanitizer.bypassSecurityTrustHtml(kcSanitize(value ?? ''));
    }
}
