import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import {
  afterNextRender,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { Session } from '../session/session';

const WRONG_TOKEN = 'The admin token is not correct.';

@Component({
  selector: 'blcks-login',
  templateUrl: './login.html',
  styleUrl: './login.css',
})
export class Login {
  private readonly http = inject(HttpClient);
  private readonly session = inject(Session);
  private readonly destroyRef = inject(DestroyRef);
  private readonly input = viewChild.required<ElementRef<HTMLInputElement>>('input');

  protected readonly checking = signal(false);
  protected readonly error = signal(
    this.session.rejected() ? 'The admin token is no longer accepted.' : '',
  );

  constructor() {
    afterNextRender(() => this.input().nativeElement.focus());
  }

  protected logIn(event: Event): void {
    event.preventDefault();
    const token = this.input().nativeElement.value.trim();
    if (!token || this.checking()) {
      return;
    }
    // Nodes only accept tokens like this, and others can not be sent in a header.
    if (!/^[\x21-\x7e]+$/.test(token)) {
      this.error.set(WRONG_TOKEN);
      return;
    }

    this.checking.set(true);
    this.error.set('');
    this.http
      .get('/v1/status', { headers: { Authorization: `Bearer ${token}` } })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.session.start(token),
        error: (error: HttpErrorResponse) => {
          this.checking.set(false);
          this.error.set(error.status === 401 ? WRONG_TOKEN : 'This node does not answer.');
        },
      });
  }
}
