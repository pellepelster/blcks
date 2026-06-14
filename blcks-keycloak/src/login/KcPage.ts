import { getDefaultPageComponent, type KcPage } from '@keycloakify/angular/login';
import { UserProfileFormFieldsComponent } from '@keycloakify/angular/login/components/user-profile-form-fields';
import type { ClassKey } from 'keycloakify/login';
import type { KcContext } from './KcContext';
import { LoginComponent } from './pages/login.component';
import { LoginResetPasswordComponent } from './pages/login-reset-password.component';
import { TemplateComponent } from './Template.component';

export const classes = {} satisfies Partial<Record<ClassKey, string>>;
// We ship our own Bootstrap styling and a custom template, so the built-in
// Keycloak/PatternFly stylesheets must not be loaded.
export const doUseDefaultCss = false;
export const doMakeUserConfirmPassword = true;

export async function getKcPage(pageId: KcContext['pageId']): Promise<KcPage> {
    switch (pageId) {
        case 'login.ftl':
            return {
                PageComponent: LoginComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
        case 'login-reset-password.ftl':
            return {
                PageComponent: LoginResetPasswordComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
        // Add `case '<pageId>.ftl':` branches here to override individual pages
        // with your own components. By default every page falls through to
        // Keycloakify's built-in component.
        default:
            return {
                PageComponent: await getDefaultPageComponent(pageId),
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
    }
}
