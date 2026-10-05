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

  protected readonly open = signal(false);
  protected readonly panelId = 'blcks-side-bar-panel';

  private readonly panel = viewChild.required<ElementRef<HTMLElement>>('panel');
  private readonly toggle = viewChild.required<ElementRef<HTMLElement>>('toggle');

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
