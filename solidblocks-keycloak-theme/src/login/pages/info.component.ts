import {
    ChangeDetectionStrategy,
    Component,
    forwardRef,
    inject,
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
 * Bootstrap-styled override of the `info.ftl` page — the generic confirmation shown after
 * completing login actions (e.g. "Your account has been updated"). Mirrors Keycloakify's
 * default component: the message (plus any pending required actions) with the follow-up
 * link as a Bootstrap button.
 */
@Component({
    selector: 'kc-info',
    templateUrl: 'info.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [KcSanitizePipe],
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => InfoComponent)
        }
    ]
})
export class InfoComponent extends ComponentReference {
    kcContext = inject<Extract<KcContext, { pageId: 'info.ftl' }>>(KC_LOGIN_CONTEXT);
    i18n = inject<I18n>(LOGIN_I18N);

    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);

    displayInfo = false;
    displayMessage = false;

    headerNode = viewChild<TemplateRef<HTMLElement>>('headerNode');
    infoNode = viewChild<TemplateRef<HTMLElement>>('infoNode');
    socialProvidersNode = viewChild<TemplateRef<HTMLElement>>('socialProvidersNode');

    /** The header already shows the summary when there is no messageHeader — don't repeat it. */
    get summaryMessage(): string | undefined {
        return this.kcContext.messageHeader ? this.kcContext.message.summary : undefined;
    }

    get requiredActionLabels(): string[] {
        return (this.kcContext.requiredActions ?? []).map((requiredAction) =>
            this.i18n.advancedMsgStr(`requiredAction.${requiredAction}`)
        );
    }
}
