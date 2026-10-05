export const WELCOME_VERSION = 1;

export const WELCOME_COOKIE = 'blcks_welcome_dismissed';

export const WELCOME_CLOSED_KEY = 'blcks.welcome.closedLogin';

const NO_AUTH_TIME = 'session';

export function isWelcomeClosedForLogin(authTime: number | undefined): boolean {
  try {
    return authTime === undefined
      ? sessionStorage.getItem(WELCOME_CLOSED_KEY) === NO_AUTH_TIME
      : localStorage.getItem(WELCOME_CLOSED_KEY) === String(authTime);
  } catch {
    return false;
  }
}

export function closeWelcomeForLogin(authTime: number | undefined): void {
  try {
    if (authTime === undefined) {
      sessionStorage.setItem(WELCOME_CLOSED_KEY, NO_AUTH_TIME);
    } else {
      localStorage.setItem(WELCOME_CLOSED_KEY, String(authTime));
    }
  } catch {}
}

const ONE_YEAR_SECONDS = 365 * 24 * 60 * 60;

export function isWelcomeDismissed(cookies: string = readCookies()): boolean {
  const value = cookies
    .split(';')
    .map((cookie) => cookie.trim())
    .find((cookie) => cookie.startsWith(`${WELCOME_COOKIE}=`))
    ?.slice(WELCOME_COOKIE.length + 1);
  return Number(value) >= WELCOME_VERSION;
}

export function dismissWelcome(): void {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  try {
    document.cookie = `${WELCOME_COOKIE}=${WELCOME_VERSION}; Path=/; Max-Age=${ONE_YEAR_SECONDS}; SameSite=Lax${secure}`;
  } catch {}
}

function readCookies(): string {
  try {
    return document.cookie;
  } catch {
    return '';
  }
}
