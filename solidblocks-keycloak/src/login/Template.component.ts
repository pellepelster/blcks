import { AsyncPipe, NgTemplateOutlet } from '@angular/common';
import {
    ChangeDetectionStrategy,
    ChangeDetectorRef,
    Component,
    computed,
    effect,
    type EffectRef,
    forwardRef,
    inject,
    input,
    Renderer2,
    type Signal,
    type TemplateRef,
    type Type,
    viewChild,
    ViewContainerRef
} from '@angular/core';
import { Title } from '@angular/platform-browser';
import { KcSanitizePipe } from '@keycloakify/angular/lib/pipes/kc-sanitize';
import { USE_DEFAULT_CSS } from '@keycloakify/angular/lib/tokens/use-default-css';
import { ComponentReference } from '@keycloakify/angular/login/classes/component-reference';
import type { I18n } from '@keycloakify/angular/login/i18n';
import { type KcContext } from '@keycloakify/angular/login/KcContext';
import { LoginResourceInjectorService } from '@keycloakify/angular/login/services/login-resource-injector';
import { LOGIN_CLASSES } from '@keycloakify/angular/login/tokens/classes';
import { LOGIN_I18N } from '@keycloakify/angular/login/tokens/i18n';
import { KC_LOGIN_CONTEXT } from '@keycloakify/angular/login/tokens/kc-context';
import { type ClassKey } from 'keycloakify/login/lib/kcClsx';
import type { Observable } from 'rxjs';
import logoUrl from './blcks-logo.png';

/**
 * Bootstrap-based replacement for the default Keycloakify template. Renders the
 * page inside a centered Bootstrap card with the realm title as header, the
 * Keycloak message banner as a Bootstrap alert, and the page's optional
 * info/social-providers nodes below the form.
 */
@Component({
    selector: 'kc-root',
    templateUrl: 'Template.component.html',
    imports: [AsyncPipe, KcSanitizePipe, NgTemplateOutlet],
    changeDetection: ChangeDetectionStrategy.OnPush,
    providers: [
        {
            provide: ComponentReference,
            useExisting: forwardRef(() => TemplateComponent)
        }
    ]
})
export class TemplateComponent extends ComponentReference {
    i18n = inject<I18n>(LOGIN_I18N);
    renderer = inject(Renderer2);
    #cdr = inject(ChangeDetectorRef);
    #effectRef: EffectRef;
    title = inject(Title);
    kcContext = inject<KcContext>(KC_LOGIN_CONTEXT);
    override doUseDefaultCss = inject<boolean>(USE_DEFAULT_CSS);
    override classes = inject<Partial<Record<ClassKey, string>>>(LOGIN_CLASSES);
    loginResourceInjectorService = inject(LoginResourceInjectorService);

    logoUrl = logoUrl;

    displayInfo = false;
    displayMessage = true;
    displayRequiredFields = false;
    documentTitle: string | undefined;
    bodyClassName: string | undefined;

    isReadyToRender$: Observable<boolean>;

    page = input<Type<unknown>>();
    pageRef = viewChild('pageRef', { read: ViewContainerRef });

    userProfileFormFields = input<Type<unknown>>();
    headerNode: Signal<TemplateRef<HTMLElement>> | undefined;
    infoNode: Signal<TemplateRef<HTMLElement>> | undefined;
    socialProvidersNode: Signal<TemplateRef<HTMLElement>> | undefined;

    constructor() {
        super();

        this.isReadyToRender$ = this.loginResourceInjectorService.injectResource(
            this.doUseDefaultCss
        );
        this.#effectRef = effect(
            () => {
                const page = this.page();
                const pageRef = this.pageRef();
                if (!page || !pageRef) return;

                const userProfileFormFields = this.userProfileFormFields();

                const compRef = pageRef.createComponent(page);
                if (
                    'userProfileFormFields' in (compRef.instance as object) &&
                    userProfileFormFields
                ) {
                    compRef.setInput('userProfileFormFields', userProfileFormFields);
                }
                this.onComponentCreated(compRef.instance as object);
            },
            { manualCleanup: true }
        );
    }

    alertClass(type: string): string {
        switch (type) {
            case 'error':
                return 'alert-danger';
            case 'warning':
                return 'alert-warning';
            case 'success':
                return 'alert-success';
            default:
                return 'alert-info';
        }
    }

    onComponentCreated(compRef: object) {
        if ('displayInfo' in compRef) {
            this.displayInfo = !!compRef.displayInfo as boolean;
        }
        if ('displayMessage' in compRef) {
            this.displayMessage = !!compRef.displayMessage as boolean;
        }
        if ('displayRequiredFields' in compRef) {
            this.displayRequiredFields = !!compRef.displayRequiredFields as boolean;
        }
        if ('documentTitle' in compRef && compRef.documentTitle) {
            this.documentTitle = compRef.documentTitle as string;
        }
        if ('bodyClassName' in compRef && compRef.bodyClassName) {
            this.bodyClassName = compRef.bodyClassName as string;
        }
        if ('headerNode' in compRef && compRef.headerNode) {
            this.headerNode = computed(() =>
                (compRef.headerNode as Signal<TemplateRef<HTMLElement>>)()
            );
        }
        if ('infoNode' in compRef && compRef.infoNode) {
            this.infoNode = computed(() =>
                (compRef.infoNode as Signal<TemplateRef<HTMLElement>>)()
            );
        }
        if ('socialProvidersNode' in compRef && compRef.socialProvidersNode) {
            this.socialProvidersNode = computed(() =>
                (compRef.socialProvidersNode as Signal<TemplateRef<HTMLElement>>)()
            );
        }
        this.title.setTitle(
            this.documentTitle ?? this.i18n.msgStr('loginTitle', this.kcContext.realm.displayName)
        );
        this.#cdr.markForCheck();
        this.#effectRef.destroy();
    }
}
