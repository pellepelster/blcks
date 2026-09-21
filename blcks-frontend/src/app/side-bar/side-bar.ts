import {
  afterNextRender,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter } from 'rxjs';

import { Auth } from '../auth/auth';
import { HelpContext } from '../help/help-context';
import { Whoami } from '../whoami';
import { LocaleSwitcher, Translations } from '../i18n';

/**
 * App navigation rail (infra::provision terminal theme). Holds the brand mark,
 * sectioned nav, and a footer with the user chip - the latter owns login/logout
 * (there is no top bar on a wide screen). Server-validated identity comes from whoami; the
 * bearer token is attached by the auth interceptor.
 *
 * Wide screens dock it as a column beside the content. Below bootstrap's lg breakpoint it lies
 * over the content with a backdrop, closed until the toggle in the top bar opens it, which is the
 * rule the help drawer follows too. The page stays usable, so there is no focus trap: the side bar
 * takes the focus when it opens and hands it back to the toggle when it closes.
 *
 * A navigation, a click on a link, the backdrop and Escape close it. So does the help drawer when
 * it opens, because only one of the two lies over the content. A modal that is open keeps Escape
 * to itself. On a wide screen `open` changes nothing that a reader sees.
 */
@Component({
  selector: 'blcks-side-bar',
  imports: [RouterLink, RouterLinkActive, LocaleSwitcher],
  templateUrl: './side-bar.html',
  styleUrl: './side-bar.css',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class SideBar {
  protected readonly t = inject(Translations).messages;
  protected readonly auth = inject(Auth);
  private readonly whoami = inject(Whoami);
  private readonly help = inject(HelpContext);
  private readonly injector = inject(Injector);

  /** Whether the side bar lies over the content. Only a narrow screen shows the difference. */
  protected readonly open = signal(false);
  protected readonly panelId = 'blcks-side-bar-panel';

  private readonly panel = viewChild.required<ElementRef<HTMLElement>>('panel');
  private readonly toggle = viewChild.required<ElementRef<HTMLElement>>('toggle');

  /**
   * The session the app itself believes in, not the last whoami answer: a whoami that fails
   * with anything but a 401 would otherwise leave the nav rendered and the logout button -
   * the only one there is - hidden.
   */
  protected readonly signedIn = this.auth.authenticated;
  protected readonly username = computed(() => this.whoami.username());
  protected readonly tenant = computed(() => this.whoami.tenant());
  protected readonly initials = computed(() => initialsOf(this.username()));

  constructor() {
    inject(Router)
      .events.pipe(
        filter((event) => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.close());

    effect(() => {
      if (this.help.open()) {
        this.open.set(false);
      }
    });
  }

  protected toggleOpen(): void {
    if (this.open()) {
      this.close();
    } else {
      this.open.set(true);
      // after the render, not now: a closed side bar is `visibility: hidden`, and a hidden
      // element takes no focus. The class that shows it is written by the render this waits for.
      afterNextRender(() => this.panel().nativeElement.focus(), { injector: this.injector });
    }
  }

  protected close(): void {
    if (!this.open()) {
      return;
    }
    this.open.set(false);
    this.toggle().nativeElement.focus();
  }

  protected onEscape(): void {
    if (!document.querySelector('[role="dialog"]')) {
      this.close();
    }
  }

  protected logout(): void {
    this.auth.logout();
  }
}

/**
 * The one or two letters that stand for [username] in the chip. A login name is an email address,
 * so the part before the `@` is the name, and the separators a name is written with part it:
 * "anna.meyer@..." is AM, "user1@..." is U.
 */
export function initialsOf(username: string | null | undefined): string {
  const parts = (username ?? '')
    .split('@')[0]
    .split(/[._-]+/)
    .filter((part) => part.length > 0);
  if (parts.length === 0) {
    return '?';
  }
  return (parts[0][0] + (parts.length > 1 ? parts[1][0] : '')).toUpperCase();
}
