import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import { User } from './user';

const URL = '/v1/users/admin/accounts';

/** Shows the users of the cluster, adds and deletes them. */
@Component({
  selector: 'blcks-users-panel',
  templateUrl: './users-panel.html',
  styleUrl: './users-panel.css',
})
export class UsersPanel {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  /** Undefined until they are loaded. Changed here, because the node can lag behind after a change. */
  protected readonly users = signal<User[] | undefined>(undefined);
  /** The ID of the user whose deletion has to be confirmed. */
  protected readonly deleting = signal<string | undefined>(undefined);
  protected readonly busy = signal(false);
  protected readonly problem = signal('');
  /** What the last change did, if the list does not show it. */
  protected readonly done = signal('');

  constructor() {
    this.load();
  }

  protected load(): void {
    this.request(this.http.get<User[]>(URL), (users) => this.users.set(users));
  }

  protected add(event: Event, email: HTMLInputElement, name: HTMLInputElement): void {
    event.preventDefault();
    if (this.busy()) {
      return;
    }
    const user = { email: email.value, name: name.value };
    this.request(this.http.post<User>(URL, user), (added) => {
      email.value = '';
      name.value = '';
      this.users.update((users = []) =>
        [...users.filter((user) => user.id !== added.id), added].sort((first, second) =>
          first.email < second.email ? -1 : 1,
        ),
      );
    });
  }

  protected delete(user: User): void {
    this.request(this.http.delete(`${URL}/${encodeURIComponent(user.id)}`), () => {
      this.deleting.set(undefined);
      this.users.update((users) => users?.filter((other) => other.id !== user.id));
    });
  }

  /** Ends the sessions of the user on all nodes. */
  protected signOut(user: User): void {
    const url = `${URL}/${encodeURIComponent(user.id)}/sign-out`;
    this.request(this.http.post(url, null), () => this.done.set(`${user.email} is signed out.`));
  }

  protected day(user: User): string {
    const added = new Date(user.added);
    return isNaN(added.getTime()) ? '' : added.toLocaleDateString();
  }

  private request<T>(request: Observable<T>, done: (result: T) => void): void {
    this.busy.set(true);
    this.problem.set('');
    this.done.set('');
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (result) => {
        this.busy.set(false);
        done(result);
      },
      error: (error: HttpErrorResponse) => {
        this.busy.set(false);
        this.problem.set(problem(error));
      },
    });
  }
}

function problem(error: HttpErrorResponse): string {
  switch (error.status) {
    case 404:
    case 409:
    case 422:
      return String(error.error);
    case 503:
      return 'Nothing was changed, because the cluster has no reachable leader.';
    case 504:
      return 'The change was not confirmed. It can still be applied later.';
    case 0:
      return 'This node does not answer.';
    default:
      return 'This did not work because of an unexpected error.';
  }
}
