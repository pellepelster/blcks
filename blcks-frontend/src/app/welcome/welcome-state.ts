/**
 * The version of the welcome text. Raise it when the text changes so that readers who dismissed an
 * older text see the new one once.
 */
export const WELCOME_VERSION = 1;

/** Holds the {@link WELCOME_VERSION} a reader dismissed with "do not show again". */
export const WELCOME_COOKIE = 'blcks_welcome_dismissed';

/** Set for the browser session when a reader closes the dialog, so a reload does not open it again. */
export const WELCOME_CLOSED_KEY = 'blcks.welcome.closed';

const ONE_YEAR_SECONDS = 365 * 24 * 60 * 60;

/** Whether the reader dismissed the current welcome text or a newer one. */
export function isWelcomeDismissed(cookies: string = readCookies()): boolean {
  const value = cookies
    .split(';')
    .map((cookie) => cookie.trim())
    .find((cookie) => cookie.startsWith(`${WELCOME_COOKIE}=`))
    ?.slice(WELCOME_COOKIE.length + 1);
  return Number(value) >= WELCOME_VERSION;
}

/**
 * Stores the dismissal for one year. The cookie is per browser, not per account. When cookies are
 * blocked, the dialog opens again on the next login, which is no worse than before.
 */
export function dismissWelcome(): void {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  try {
    document.cookie = `${WELCOME_COOKIE}=${WELCOME_VERSION}; Path=/; Max-Age=${ONE_YEAR_SECONDS}; SameSite=Lax${secure}`;
  } catch {
    // Cookies blocked - the dismissal does not survive the session.
  }
}

/** Whether the reader closed the dialog in this browser session. */
export function isWelcomeClosedThisSession(): boolean {
  try {
    return sessionStorage.getItem(WELCOME_CLOSED_KEY) === 'true';
  } catch {
    return false;
  }
}

/** Keeps the dialog closed until the browser session ends. */
export function closeWelcomeForSession(): void {
  try {
    sessionStorage.setItem(WELCOME_CLOSED_KEY, 'true');
  } catch {
    // Private mode - the dialog opens again on the next reload.
  }
}

function readCookies(): string {
  try {
    return document.cookie;
  } catch {
    return '';
  }
}
