import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Auth } from './auth';

/**
 * Blocks routes that require a signed-in user. The {@link Auth.authenticated}
 * signal is populated by the check-sso run in the app initializer, so it is
 * settled by the time guarded routes activate; unauthenticated callers are sent
 * back to the home page.
 */
export const authGuard: CanActivateFn = () => {
  const auth = inject(Auth);
  const router = inject(Router);

  return auth.authenticated() ? true : router.parseUrl('/');
};
