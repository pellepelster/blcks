import { getDefaultPageComponent, type KcPage } from '@keycloakify/angular/login';
import { UserProfileFormFieldsComponent } from '@keycloakify/angular/login/components/user-profile-form-fields';
import type { ClassKey } from 'keycloakify/login';
import type { KcContext } from './KcContext';
import { ErrorComponent } from './pages/error.component';
import { InfoComponent } from './pages/info.component';
import { LoginComponent } from './pages/login.component';
import { LoginOauth2DeviceVerifyUserCodeComponent } from './pages/login-oauth2-device-verify-user-code.component';
import { LoginOauthGrantComponent } from './pages/login-oauth-grant.component';
import { LoginResetPasswordComponent } from './pages/login-reset-password.component';
import { LoginUpdatePasswordComponent } from './pages/login-update-password.component';
import { LoginVerifyEmailComponent } from './pages/login-verify-email.component';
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
        case 'login-oauth2-device-verify-user-code.ftl':
            return {
                PageComponent: LoginOauth2DeviceVerifyUserCodeComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
        case 'login-oauth-grant.ftl':
            return {
                PageComponent: LoginOauthGrantComponent,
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
        case 'login-update-password.ftl':
            return {
                PageComponent: LoginUpdatePasswordComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
        case 'login-verify-email.ftl':
            return {
                PageComponent: LoginVerifyEmailComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
        case 'info.ftl':
            return {
                PageComponent: InfoComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
        case 'error.ftl':
            return {
                PageComponent: ErrorComponent,
                TemplateComponent,
                UserProfileFormFieldsComponent,
                doMakeUserConfirmPassword,
                doUseDefaultCss,
                classes
            };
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
