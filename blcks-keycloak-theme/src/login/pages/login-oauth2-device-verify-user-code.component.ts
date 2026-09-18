import {
    ChangeDetectionStrategy,
    Component,
    forwardRef,
    inject,
    signal,
    type TemplateRef,
    viewChild
} from '@angular/core';
import { USE_DEFAULT_CSS } from '@keycloakify/angular/lib/tokens/use-default-css';
import { ComponentReference } from '@keycloakify/angular/login/classes/component-reference';
import type { I18n } from '@keycloakify/angular/login/i18n';
import type { KcContext } from '@keycloakify/angular/login/KcContext';
import { LOGIN_CLASSES } from '@keycloakify/angular/login/tokens/classes';
import { LOGIN_I18N } from '@keycloakify/angular/login/tokens/i18n';
import { KC_LOGIN_CONTEXT } from '@keycloakify/angular/login/tokens/kc-context';
import type { ClassKey } from 'keycloakify/login/lib/kcClsx';

/**
 * A bootstrap-styled override of the `login-oauth2-device-verify-user-code.ftl` page, where a
 * person types the code their device shows.
 *
 * `blcks-cli auth login` prints a url with the code in it, which keycloak reads before going on to the login
 * form, so this page is the way in for someone who opened the plain verification url. Without an
 * override it rendered through keycloakify's unstyled fallback.
 */
@Component({
    selector: 'kc-login-oauth2-device-verify-user-code',
    templateUrl: 'login-oauth2-device-verify-user-code.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => LoginOauth2DeviceVerifyUserCodeComponent)
        }
    ]
})
export class LoginOauth2DeviceVerifyUserCodeComponent extends ComponentReference {
    kcContext =
        inject<Extract<KcContext, { pageId: 'login-oauth2-device-verify-user-code.ftl' }>>(
            KC_LOGIN_CONTEXT
        );
    i18n = inject<I18n>(LOGIN_I18N);

    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);

    displayInfo = false;
    /** A code that was rejected or has expired comes back as a message on this page. */
    displayMessage = true;

    headerNode = viewChild<TemplateRef<HTMLElement>>('headerNode');
    infoNode = viewChild<TemplateRef<HTMLElement>>('infoNode');
    socialProvidersNode = viewChild<TemplateRef<HTMLElement>>('socialProvidersNode');

    isSubmitButtonDisabled = signal(false);
}
