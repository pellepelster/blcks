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

@Directive()
export abstract class EnvironmentActionMenu<C extends { environmentId: string }> {
  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly environmentsService = inject(EnvironmentsControllerService);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly menuOpen = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  protected readonly finished = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly choices = signal<C[]>([]);
  protected readonly chosen = signal<C | null>(null);

  protected readonly canSubmit = computed(() => this.chosen() !== null && !this.submitting());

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

  protected onDocumentClick(event: Event): void {
    if (this.menuOpen() && !this.host.nativeElement.contains(event.target as Node)) {
      this.closeMenu();
    }
  }

  protected choose(choice: C): void {
    this.closeMenu();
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

  private read(): void {
    this.loading.set(true);
    this.loadError.set(false);

    forkJoin({
      environments: this.environmentsService.listEnvironments(),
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

  protected abstract nameOf(choice: C): string;

  protected abstract serviceId(): string;

  protected readonly activeDeploymentsOnly: boolean = true;
}
