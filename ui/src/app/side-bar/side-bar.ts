import {
  afterNextRender,
  Component,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { IsActiveMatchOptions, RouterLink, RouterLinkActive } from '@angular/router';

import { Health, NamedModule } from '../health/health';
import { Session } from '../session/session';

@Component({
  selector: 'blcks-side-bar',
  imports: [RouterLink, RouterLinkActive],
  templateUrl: './side-bar.html',
  styleUrl: './side-bar.css',
  host: { '(document:keydown.escape)': 'close()' },
})
export class SideBar {
  protected readonly health = inject(Health);
  protected readonly session = inject(Session);
  private readonly injector = inject(Injector);

  /** Only relevant on small screens, where the side bar covers the content. */
  protected readonly open = signal(false);
  /** An entry stays active for all tabs of its page. */
  protected readonly active: IsActiveMatchOptions = {
    paths: 'exact',
    queryParams: 'ignored',
    matrixParams: 'ignored',
    fragment: 'ignored',
  };
  protected readonly panelId = 'blcks-side-bar-panel';

  private readonly panel = viewChild.required<ElementRef<HTMLElement>>('panel');
  private readonly toggle = viewChild.required<ElementRef<HTMLElement>>('toggle');

  protected link(module: NamedModule): string[] {
    return ['/modules', ...module.key.split('.')];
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
    if (this.open()) {
      this.open.set(false);
      this.toggle().nativeElement.focus();
    }
  }
}
