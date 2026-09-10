import { Directive, ElementRef, computed, inject, signal } from '@angular/core';
import { forkJoin, map } from 'rxjs';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  EnvironmentResponse,
  EnvironmentsControllerService,
  ErrorMessageResponse,
} from '../api';
import { WHOLE_LIST_PAGE_SIZE } from '../shared';

/**
 * What every action that asks for its environment in its own menu shares (FRONTEND.md, "An action
 * asks for its environment in its own menu"): the menu that opens on the toggle and closes on a
 * click outside, the environments read when it opens, the chosen entry and its dialog, and the
 * request that follows.
 *
 * What differs is [C], what the menu says about each environment, which the subclass builds in
 * {@link plan}, and the request itself. The host bindings stay on the component.
 */
@Directive()
export abstract class EnvironmentActionMenu<C extends { environmentId: string }> {
  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly environmentsService = inject(EnvironmentsControllerService);

  /**
   * The button group this component is, holding the toggle and the menu it opens. A click inside
   * it is the menu's own business - the toggle included, which would otherwise close the menu in
   * the same click that opened it.
   */
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly menuOpen = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  /** Set once the request was accepted; the dialog then reads as a result. */
  protected readonly finished = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly choices = signal<C[]>([]);
  /** The environment being confirmed; null while no dialog is open. */
  protected readonly chosen = signal<C | null>(null);

  protected readonly canSubmit = computed(() => this.chosen() !== null && !this.submitting());

  /** What the menu says about one environment, given what the tenant has and what runs where. */
  protected abstract plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): C[];

  protected toggleMenu(): void {
    if (this.menuOpen()) {
      this.closeMenu();
      return;
    }
    this.menuOpen.set(true);
    this.read();
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }

  /** A click outside the button group closes the menu. */
  protected onDocumentClick(event: Event): void {
    if (this.menuOpen() && !this.host.nativeElement.contains(event.target as Node)) {
      this.closeMenu();
    }
  }

  /**
   * Choosing an environment opens the confirmation rather than acting: what is about to happen
   * differs by environment, and that is what the reader is confirming.
   */
  protected choose(choice: C): void {
    this.closeMenu();
    // The dialog hands the focus back to whatever had it when it opened. That is the menu
    // entry, which is hidden with the menu by then and cannot take it - so the toggle takes it
    // first, and is what the reader lands on afterwards.
    this.host.nativeElement.querySelector<HTMLElement>('.dropdown-toggle')?.focus();
    this.errors.set([]);
    this.finished.set(false);
    this.chosen.set(choice);
  }

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.chosen.set(null);
  }

  /**
   * The environments the tenant has, each with what the action would do there. Read when the
   * menu opens rather than with the page: every reader of a service view would otherwise pay two
   * requests for a button most of them never press. Read again on every open, because what runs
   * where changes while the page stays.
   */
  private read(): void {
    this.loading.set(true);
    this.loadError.set(false);

    forkJoin({
      environments: this.environmentsService.listEnvironments(),
      // The service and the choice of history are both query parameters, so the reader below is
      // handed exactly the rollouts it plans against. Environments are capped by
      // `solidblocks.limits`, so one service's rollouts across them fit in one page.
      deployments: this.deploymentsService
        .listDeployments(0, WHOLE_LIST_PAGE_SIZE, this.activeDeploymentsOnly, this.serviceId())
        .pipe(map((page) => page.items)),
    }).subscribe({
      next: ({ environments, deployments }) => {
        this.choices.set(
          this.plan(environments, deployments).sort((a, b) =>
            this.nameOf(a).localeCompare(this.nameOf(b)),
          ),
        );
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  /** The menu is sorted by the name the reader sees, whatever the choice carries beside it. */
  protected abstract nameOf(choice: C): string;

  /** The service the menu acts on; its rollouts are the ones [plan] is given. */
  protected abstract serviceId(): string;

  /**
   * Whether [plan] is given only what runs now. True for a menu that offers an action against a
   * running rollout; false for one that has to see a service's whole history, such as the secrets
   * of an environment a service was taken down in.
   */
  protected readonly activeDeploymentsOnly: boolean = true;
}
