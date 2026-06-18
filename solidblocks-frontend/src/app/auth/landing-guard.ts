import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Auth } from './auth';

/**
 * Guards the anonymous landing at `/`: authenticated users are redirected to
 * their home view at `/home`, so `/` only ever shows the register/login page to
 * signed-out visitors. The mirror image of {@link authGuard}.
 */
export const landingGuard: CanActivateFn = () => {
  const auth = inject(Auth);
  const router = inject(Router);

  return auth.authenticated() ? router.parseUrl('/home') : true;
};
