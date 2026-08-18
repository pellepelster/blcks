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
 * Bootstrap-styled override of the `login-update-password.ftl` page - the set-password page
 * the registration email's login-actions link lands on (UPDATE_PASSWORD required action).
 * Mirrors the data flow of Keycloakify's default component: posts the new password to
 * `url.loginAction`, offers the logout-other-sessions choice and, for app-initiated
 * actions, a cancel button.
 */
@Component({
    selector: 'kc-login-update-password',
    templateUrl: 'login-update-password.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [KcSanitizePipe],
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => LoginUpdatePasswordComponent)
        }
    ]
})
export class LoginUpdatePasswordComponent extends ComponentReference {
    kcContext =
        inject<Extract<KcContext, { pageId: 'login-update-password.ftl' }>>(KC_LOGIN_CONTEXT);
    i18n = inject<I18n>(LOGIN_I18N);

    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);

    displayInfo = false;
    // Field errors already render inline, so the banner only shows non-field messages.
    displayMessage = !this.kcContext.messagesPerField.existsError('password', 'password-confirm');

    headerNode = viewChild<TemplateRef<HTMLElement>>('headerNode');
    infoNode = viewChild<TemplateRef<HTMLElement>>('infoNode');
    socialProvidersNode = viewChild<TemplateRef<HTMLElement>>('socialProvidersNode');

    isSubmitButtonDisabled = signal(false);
    isNewPasswordRevealed = signal(false);
    isConfirmPasswordRevealed = signal(false);
}
