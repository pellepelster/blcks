import { Component, computed, inject, input, output, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { DeploymentResponse, DeploymentsControllerService, ErrorMessageResponse } from '../../api';
import { toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { Modal } from '../../shared';

/**
 * The "Undeploy…" action of a deployment view, one button of the view's action bar. The ellipsis
 * is meant: the button opens a confirmation that says what is about to go - the service in this
 * environment, and the data it holds there - and asks for nothing until the reader confirms it.
 *
 * Confirming records the request; the deployment's own reconcile loop does the removal and the
 * view shows it as work in progress (ADR 0001). The backend answers the row with the request
 * recorded, and [requested] hands it to the host so the view reads what was written rather than
 * asking again.
 */
@Component({
  selector: 'blcks-deployment-undeploy',
  imports: [Modal],
  templateUrl: './deployment-undeploy.html',
  // the dialog is `position: fixed` and leaves the action bar's flex box
  host: { class: 'btn-group' },
})
export class DeploymentUndeploy {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly deployment = input.required<DeploymentResponse>();

  /** The deployment as the backend answered it, with the request recorded. */
  readonly requested = output<DeploymentResponse>();

  private readonly deployments = inject(DeploymentsControllerService);

  protected readonly open = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly title = computed(() =>
    this.translations.format(this.t().deployments.undeploy.title, {
      service: this.deployment().service.name,
      environment: this.deployment().environment.name,
    }),
  );

  protected show(): void {
    this.errors.set([]);
    this.open.set(true);
  }

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.open.set(false);
  }

  protected submit(): void {
    if (this.submitting()) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.deployments.requestDeploymentDeletion(this.deployment().id).subscribe({
      next: (deployment) => {
        this.submitting.set(false);
        this.open.set(false);
        this.requested.emit(deployment);
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.errors.set(toErrorMessages(error, this.t().deployments.undeploy.failed));
      },
    });
  }
}
