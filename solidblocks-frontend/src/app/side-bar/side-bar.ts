import { Component, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { Auth } from '../auth/auth';

const COLLAPSED_KEY = 'blcks.sidebar.collapsed';

/**
 * App-level navigation rail. Collapses to icons-only or expands to icon + label;
 * the choice is remembered across reloads. Navigation targets that hit the
 * authenticated API (Services) are only shown to signed-in users.
 */
@Component({
  selector: 'app-side-bar',
  imports: [RouterLink, RouterLinkActive],
  templateUrl: './side-bar.html',
  styleUrl: './side-bar.css',
  host: { '[class.collapsed]': 'collapsed()' },
})
export class SideBar {
  protected readonly auth = inject(Auth);
  protected readonly collapsed = signal(localStorage.getItem(COLLAPSED_KEY) === 'true');

  protected toggle(): void {
    this.collapsed.update((collapsed) => {
      const next = !collapsed;
      localStorage.setItem(COLLAPSED_KEY, String(next));
      return next;
    });
  }
}
