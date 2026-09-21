import { i18nBuilder } from '@keycloakify/angular/login';
import type { ThemeName } from '../kc.gen';

/**
 * The texts of the login pages that differ from the Keycloak defaults, in English and German.
 * German is a built-in Keycloak language, so it needs no `withExtraLanguages`; the realm offers it
 * (`internationalization` in environments/modules/blcks-keycloak/main.tf), and the console asks for
 * the language of the reader when it opens the login (`Auth.login`).
 *
 * The words are the words of the console: "Log in" and not "Sign in", "Email" and not "Username"
 * (the username of each user is the email address), "Solidblocks" for the product, `blcks-cli` for
 * the tool. `oauthGrantAllow` and `oauthGrantCancel` are new keys, because `doYes` and `doNo` are
 * shared with other pages.
 */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
const { getI18n, ofTypeI18n } = i18nBuilder
    .withThemeName<ThemeName>()
    .withExtraLanguages({})
    .withCustomTranslations({
        en: {
            loginAccountTitle: 'Log in to Solidblocks',
            doLogIn: 'Log in',
            doForgotPassword: 'Forgot your password?',
            noAccount: 'No account yet?',
            username: 'Email',
            usernameOrEmail: 'Email',
            invalidUserMessage: 'Invalid email or password.',
            /** The one link of the page footer; the console's landing page says the same word. */
            imprint: 'Imprint',
            emailForgotTitle: 'Reset your password',
            emailInstruction: 'Enter your email address. We send you a link to set a new password.',
            // `doSubmit` is what every other page of the flow submits with, so the reset page
            // names what its own button does instead
            resetPasswordSubmit: 'Send the email',
            backToLogin: 'Back to log in',
            emailSentMessage: 'We sent you an email with a link.',
            updatePasswordTitle: 'Set your password',
            passwordNew: 'New password',
            passwordConfirm: 'Confirm password',
            logoutOtherSessions: 'Log out on other devices',
            emailVerifyTitle: 'Confirm your email address',
            emailVerifyInstruction1:
                'We sent an email with a link to {0}. Follow the link to confirm your address.',
            emailVerifyInstruction2: 'No email?',
            doClickHere: 'Send it again',
            emailVerifyInstruction3: '',
            errorTitle: 'Something went wrong',
            backToApplication: 'Back to Solidblocks',
            proceedWithAction: 'Continue',
            expiredActionMessage: 'This link is no longer valid. Log in to continue.',
            oauthGrantTitle: 'Allow {0} to use your account?',
            oauthGrantRequest: 'Do you allow this access?',
            oauthGrantAllow: 'Allow',
            oauthGrantCancel: 'Cancel',
            oauth2DeviceVerificationTitle: 'Log in to blcks-cli',
            verifyOAuth2DeviceUserCode: 'Enter the code that blcks-cli shows.',
            oauth2DeviceVerificationCompleteHeader: 'blcks-cli is logged in',
            oauth2DeviceVerificationCompleteMessage:
                'You can close this window and go back to the terminal.',
            oauth2DeviceInvalidUserCodeMessage:
                'This code is not valid. Enter the code that blcks-cli shows.',
            oauth2DeviceExpiredUserCodeMessage:
                'The code has expired. Run blcks-cli auth login again in the terminal.',
            oauth2DeviceVerificationFailedHeader: 'The login of blcks-cli failed',
            oauth2DeviceVerificationFailedMessage:
                'You can close this window. Go back to the terminal and run blcks-cli auth login again.',
            oauth2DeviceConsentDeniedMessage: 'You did not allow blcks-cli to use your account.'
        },
        de: {
            loginAccountTitle: 'Bei Solidblocks anmelden',
            doLogIn: 'Anmelden',
            doForgotPassword: 'Passwort vergessen?',
            noAccount: 'Noch kein Konto?',
            username: 'E-Mail',
            usernameOrEmail: 'E-Mail',
            invalidUserMessage: 'E-Mail-Adresse oder Passwort ist falsch.',
            imprint: 'Impressum',
            emailForgotTitle: 'Passwort zurücksetzen',
            emailInstruction:
                'Geben Sie Ihre E-Mail-Adresse ein. Wir senden Ihnen einen Link, mit dem Sie ein neues Passwort setzen.',
            resetPasswordSubmit: 'E-Mail senden',
            backToLogin: 'Zurück zur Anmeldung',
            emailSentMessage: 'Wir haben Ihnen eine E-Mail mit einem Link gesendet.',
            updatePasswordTitle: 'Passwort setzen',
            passwordNew: 'Neues Passwort',
            passwordConfirm: 'Passwort bestätigen',
            logoutOtherSessions: 'Auf anderen Geräten abmelden',
            emailVerifyTitle: 'E-Mail-Adresse bestätigen',
            emailVerifyInstruction1:
                'Wir haben eine E-Mail mit einem Link an {0} gesendet. Folgen Sie dem Link, um Ihre Adresse zu bestätigen.',
            emailVerifyInstruction2: 'Keine E-Mail bekommen?',
            doClickHere: 'Erneut senden',
            emailVerifyInstruction3: '',
            errorTitle: 'Etwas ist schiefgelaufen',
            backToApplication: 'Zurück zu Solidblocks',
            proceedWithAction: 'Weiter',
            expiredActionMessage:
                'Dieser Link ist nicht mehr gültig. Melden Sie sich an, um fortzufahren.',
            oauthGrantTitle: 'Darf {0} Ihr Konto verwenden?',
            oauthGrantRequest: 'Erlauben Sie diesen Zugriff?',
            oauthGrantAllow: 'Erlauben',
            oauthGrantCancel: 'Abbrechen',
            oauth2DeviceVerificationTitle: 'Bei blcks-cli anmelden',
            verifyOAuth2DeviceUserCode: 'Geben Sie den Code ein, den blcks-cli anzeigt.',
            oauth2DeviceVerificationCompleteHeader: 'blcks-cli ist angemeldet',
            oauth2DeviceVerificationCompleteMessage:
                'Sie können dieses Fenster schließen und zum Terminal zurückkehren.',
            oauth2DeviceInvalidUserCodeMessage:
                'Dieser Code ist ungültig. Geben Sie den Code ein, den blcks-cli anzeigt.',
            oauth2DeviceExpiredUserCodeMessage:
                'Der Code ist abgelaufen. Führen Sie blcks-cli auth login im Terminal erneut aus.',
            oauth2DeviceVerificationFailedHeader: 'Die Anmeldung von blcks-cli ist fehlgeschlagen',
            oauth2DeviceVerificationFailedMessage:
                'Sie können dieses Fenster schließen. Führen Sie im Terminal blcks-cli auth login erneut aus.',
            oauth2DeviceConsentDeniedMessage:
                'Sie haben blcks-cli den Zugriff auf Ihr Konto nicht erlaubt.'
        }
    })
    .build();
type I18n = typeof ofTypeI18n;
export { getI18n, type I18n };
