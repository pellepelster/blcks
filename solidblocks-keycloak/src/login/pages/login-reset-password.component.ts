import {
    ChangeDetectionStrategy,
    Component,
    forwardRef,
    inject,
    signal,
    type TemplateRef,
    viewChild
} from '@angular/core';
import { KcSanitizePipe } from '@keycloakify/angular/lib/pipes/kc-sanitize';
import { USE_DEFAULT_CSS } from '@keycloakify/angular/lib/tokens/use-default-css';
import { ComponentReference } from '@keycloakify/angular/login/classes/component-reference';
import type { I18n } from '@keycloakify/angular/login/i18n';
import type { KcContext } from '@keycloakify/angular/login/KcContext';
import { LOGIN_CLASSES } from '@keycloakify/angular/login/tokens/classes';
import { LOGIN_I18N } from '@keycloakify/angular/login/tokens/i18n';
import { KC_LOGIN_CONTEXT } from '@keycloakify/angular/login/tokens/kc-context';
import type { ClassKey } from 'keycloakify/login/lib/kcClsx';

/**
 * Bootstrap-styled override of the `login-reset-password.ftl` page. Mirrors the
 * data flow of Keycloakify's default reset-password component (header/info
 * `ng-template`s consumed by the template, posting the username/email to
 * `url.loginAction`) but renders the form with Bootstrap markup.
 */
@Component({
    selector: 'kc-login-reset-password',
    templateUrl: 'login-reset-password.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [KcSanitizePipe],
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => LoginResetPasswordComponent)
        }
    ]
})
export class LoginResetPasswordComponent extends ComponentReference {
    kcContext =
        inject<Extract<KcContext, { pageId: 'login-reset-password.ftl' }>>(KC_LOGIN_CONTEXT);
    i18n = inject<I18n>(LOGIN_I18N);

    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);

    displayInfo = false;
    displayMessage = this.kcContext?.messagesPerField?.existsError('username');

    headerNode = viewChild<TemplateRef<HTMLElement>>('headerNode');
    infoNode = viewChild<TemplateRef<HTMLElement>>('infoNode');
    socialProvidersNode = viewChild<TemplateRef<HTMLElement>>('socialProvidersNode');

    isSubmitButtonDisabled = signal(false);
}
