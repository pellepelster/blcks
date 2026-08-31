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
 * Bootstrap-styled override of the `login-oauth-grant.ftl` page - what a person is asked when an
 * application wants access on their behalf.
 *
 * This is the page `blcks login` sends someone to: the CLI signs in with the device authorization
 * grant, and the grant is the step it waits on. Without an override it rendered through
 * keycloakify's fallback, which is both unstyled beside the rest of the login theme and carries
 * none of the ids the other pages here are addressed by.
 */
@Component({
    selector: 'kc-login-oauth-grant',
    templateUrl: 'login-oauth-grant.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => LoginOauthGrantComponent)
        }
    ]
})
export class LoginOauthGrantComponent extends ComponentReference {
    kcContext = inject<Extract<KcContext, { pageId: 'login-oauth-grant.ftl' }>>(KC_LOGIN_CONTEXT);
    i18n = inject<I18n>(LOGIN_I18N);

    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);

    displayInfo = false;
    displayMessage = true;

    headerNode = viewChild<TemplateRef<HTMLElement>>('headerNode');
    infoNode = viewChild<TemplateRef<HTMLElement>>('infoNode');
    socialProvidersNode = viewChild<TemplateRef<HTMLElement>>('socialProvidersNode');

    /** Both answers submit the same form, so neither is offered twice while the first is in flight. */
    isSubmitButtonDisabled = signal(false);

    /** The application asking, by the name it was registered under rather than its client id. */
    get clientName(): string {
        const client = this.kcContext.client;
        return this.i18n.advancedMsgStr(client.name ?? client.clientId ?? '');
    }
}
