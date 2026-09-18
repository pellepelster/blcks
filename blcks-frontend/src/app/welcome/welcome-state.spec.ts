import {
  closeWelcomeForSession,
  dismissWelcome,
  isWelcomeClosedThisSession,
  isWelcomeDismissed,
  WELCOME_CLOSED_KEY,
  WELCOME_COOKIE,
  WELCOME_VERSION,
} from './welcome-state';

describe('welcome state', () => {
  beforeEach(() => {
    document.cookie = `${WELCOME_COOKIE}=; Path=/; Max-Age=0`;
    sessionStorage.removeItem(WELCOME_CLOSED_KEY);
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

  it('remembers a close for the session only', () => {
    expect(isWelcomeClosedThisSession()).toBe(false);
    closeWelcomeForSession();
    expect(isWelcomeClosedThisSession()).toBe(true);
    expect(isWelcomeDismissed()).toBe(false);
  });
});
