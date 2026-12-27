import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import {
  afterRenderEffect,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { Session } from '../session/session';

/** A way to log in, see `crates/security/authentication/src/authenticator.rs`. */
interface LoginInfo {
  id: string;
  /** Where its endpoints are, below `/v1/`. */
  path: string;
  name: string;
}

/** What is needed to log in, see `crates/security/authentication/src/module.rs`. */
interface LoginStep {
  type: 'form';
  fields: LoginField[];
}

interface LoginField {
  name: string;
  label: string;
  secret: boolean;
}

@Component({
  selector: 'blcks-login',
  templateUrl: './login.html',
  styleUrl: './login.css',
})
export class Login {
  private readonly http = inject(HttpClient);
  private readonly session = inject(Session);
  private readonly destroyRef = inject(DestroyRef);
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  protected readonly logins = signal<LoginInfo[]>([]);
  protected readonly selected = signal<LoginInfo | undefined>(undefined);
  /** Undefined until the node told what is needed. */
  protected readonly fields = signal<LoginField[] | undefined>(undefined);
  protected readonly busy = signal(false);
  protected readonly error = signal(
    this.session.rejected() ? 'The session has ended, log in again.' : '',
  );

  constructor() {
    afterRenderEffect(() => {
      this.fields();
      this.form()?.nativeElement.querySelector('input')?.focus();
    });
    this.load();
  }

  protected retry(): void {
    this.error.set('');
    const selected = this.selected();
    if (selected) {
      this.select(selected);
    } else {
      this.load();
    }
  }

  protected select(login: LoginInfo): void {
    this.selected.set(login);
    this.fields.set(undefined);
    this.request<LoginStep>('POST', `/v1/${login.path}/begin`, null, (step) =>
      this.fields.set(step.fields),
    );
  }

  protected logIn(event: Event): void {
    event.preventDefault();
    const login = this.selected();
    if (!login || this.busy()) {
      return;
    }
    const answer = Object.fromEntries(new FormData(event.target as HTMLFormElement));
    this.error.set('');
    this.request<{ token: string }>('POST', `/v1/${login.path}/complete`, answer, (response) =>
      this.session.start(response.token),
    );
  }

  private load(): void {
    this.request<LoginInfo[]>('GET', '/v1/logins', null, (logins) => {
      this.logins.set(logins);
      if (logins.length > 0) {
        this.select(logins[0]);
      }
    });
  }

  private request<T>(method: string, url: string, body: unknown, done: (response: T) => void) {
    this.busy.set(true);
    this.http
      .request<T>(method, url, { body })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (response) => {
          this.busy.set(false);
          done(response);
        },
        error: (error: HttpErrorResponse) => {
          this.busy.set(false);
          this.error.set(message(error.status));
        },
      });
  }
}

function message(status: number): string {
  switch (status) {
    case 401:
      return 'The login is not correct.';
    case 429:
      return 'Too many logins failed, try again in a minute.';
    case 503:
      return 'This login is not available right now.';
    default:
      return 'This node does not answer.';
  }
}
