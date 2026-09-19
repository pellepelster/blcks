import {
    ChangeDetectionStrategy,
    Component,
    forwardRef,
    inject,
    type TemplateRef,
    viewChild
} from '@angular/core';
import { KcSanitizeHtmlPipe } from '../kc-sanitize-html.pipe';
import { USE_DEFAULT_CSS } from '@keycloakify/angular/lib/tokens/use-default-css';
import { ComponentReference } from '@keycloakify/angular/login/classes/component-reference';
import type { I18n } from '@keycloakify/angular/login/i18n';
import type { KcContext } from '@keycloakify/angular/login/KcContext';
import { LOGIN_CLASSES } from '@keycloakify/angular/login/tokens/classes';
import { LOGIN_I18N } from '@keycloakify/angular/login/tokens/i18n';
import { KC_LOGIN_CONTEXT } from '@keycloakify/angular/login/tokens/kc-context';
import type { ClassKey } from 'keycloakify/login/lib/kcClsx';

/**
 * Bootstrap-styled override of the `error.ftl` page - shown for expired or invalid
 * login-actions links: the error summary, and always a way forward - back to the client when
 * Keycloak knows one with a base URL, or else a link to the login.
 */
@Component({
    selector: 'kc-error',
    templateUrl: 'error.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [KcSanitizeHtmlPipe],
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => ErrorComponent)
        }
    ]
})
export class ErrorComponent extends ComponentReference {
    kcContext = inject<Extract<KcContext, { pageId: 'error.ftl' }>>(KC_LOGIN_CONTEXT);
    i18n = inject<I18n>(LOGIN_I18N);

    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);

    displayInfo = false;
    displayMessage = false;

    headerNode = viewChild<TemplateRef<HTMLElement>>('headerNode');
    infoNode = viewChild<TemplateRef<HTMLElement>>('infoNode');
    socialProvidersNode = viewChild<TemplateRef<HTMLElement>>('socialProvidersNode');
}
