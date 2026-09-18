/**
 * The version of the welcome text. Raise it when the text changes so that readers who dismissed an
 * older text see the new one once.
 */
export const WELCOME_VERSION = 1;

/** Holds the {@link WELCOME_VERSION} a reader dismissed with "do not show again". */
export const WELCOME_COOKIE = 'blcks_welcome_dismissed';

/**
 * The `auth_time` of the login for which the reader closed the dialog, in local storage. A new
 * login has a new `auth_time`, so the dialog opens again after each login until "do not show
 * again"; a reload keeps the login and the dialog stays closed.
 */
export const WELCOME_CLOSED_KEY = 'blcks.welcome.closedLogin';

/** The value stored for a login without an `auth_time` claim; it is kept for the browser session. */
const NO_AUTH_TIME = 'session';

/** Whether the reader closed the dialog for the login that has [authTime]. */
export function isWelcomeClosedForLogin(authTime: number | undefined): boolean {
  try {
    return authTime === undefined
      ? sessionStorage.getItem(WELCOME_CLOSED_KEY) === NO_AUTH_TIME
      : localStorage.getItem(WELCOME_CLOSED_KEY) === String(authTime);
  } catch {
    return false;
  }
}

/** Keeps the dialog closed until the next login. */
export function closeWelcomeForLogin(authTime: number | undefined): void {
  try {
    if (authTime === undefined) {
      sessionStorage.setItem(WELCOME_CLOSED_KEY, NO_AUTH_TIME);
    } else {
      localStorage.setItem(WELCOME_CLOSED_KEY, String(authTime));
    }
  } catch {
    // Storage blocked - the dialog opens again on the next reload.
  }
}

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

function readCookies(): string {
  try {
    return document.cookie;
  } catch {
    return '';
  }
}
