import {
  closeWelcomeForLogin,
  dismissWelcome,
  isWelcomeClosedForLogin,
  isWelcomeDismissed,
  WELCOME_CLOSED_KEY,
  WELCOME_COOKIE,
  WELCOME_VERSION,
} from './welcome-state';

describe('welcome state', () => {
  beforeEach(() => {
    document.cookie = `${WELCOME_COOKIE}=; Path=/; Max-Age=0`;
    sessionStorage.removeItem(WELCOME_CLOSED_KEY);
    localStorage.removeItem(WELCOME_CLOSED_KEY);
  });

  it('is not dismissed without a cookie', () => {
    expect(isWelcomeDismissed()).toBe(false);
  });

  it('is dismissed after "do not show again"', () => {
    dismissWelcome();
    expect(document.cookie).toContain(`${WELCOME_COOKIE}=${WELCOME_VERSION}`);
    expect(isWelcomeDismissed()).toBe(true);
  });

  it('shows a newer text to a reader who dismissed an older one', () => {
    expect(isWelcomeDismissed(`other=1; ${WELCOME_COOKIE}=${WELCOME_VERSION - 1}`)).toBe(false);
    expect(isWelcomeDismissed(`other=1; ${WELCOME_COOKIE}=${WELCOME_VERSION}`)).toBe(true);
  });

  it('reads a malformed cookie as not dismissed', () => {
    expect(isWelcomeDismissed(`${WELCOME_COOKIE}=yes`)).toBe(false);
  });

  it('keeps a close for the login it was made in', () => {
    closeWelcomeForLogin(1000);

    expect(isWelcomeClosedForLogin(1000)).toBe(true);
    expect(isWelcomeDismissed()).toBe(false);
  });

  it('opens again after the next login', () => {
    closeWelcomeForLogin(1000);

    expect(isWelcomeClosedForLogin(2000)).toBe(false);
  });

  it('keeps a close for the browser session when the token has no auth_time', () => {
    expect(isWelcomeClosedForLogin(undefined)).toBe(false);
    closeWelcomeForLogin(undefined);

    expect(isWelcomeClosedForLogin(undefined)).toBe(true);
    expect(sessionStorage.getItem(WELCOME_CLOSED_KEY)).not.toBeNull();
    expect(localStorage.getItem(WELCOME_CLOSED_KEY)).toBeNull();
  });
});
