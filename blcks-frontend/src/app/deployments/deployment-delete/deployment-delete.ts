import { Component, computed, inject, input, output, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { DeploymentResponse, DeploymentsControllerService, ErrorMessageResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { Modal } from '../../shared';

/**
 * The "Delete..." action of a deployment view, one button of the view's action bar. The ellipsis is
 * meant: the button opens a confirmation that says what is about to go, and asks for nothing until
 * the reader confirms.
 *
 * Confirming records the request, and the deployment's reconcile loop does the removal while the
 * view shows work in progress. The backend answers the row with the request recorded, and
 * [requested] hands it to the host, so the view reads what was written.
 */
@Component({
  selector: 'blcks-deployment-delete',
  imports: [Modal, FormErrors],
  templateUrl: './deployment-delete.html',
  // the dialog is `position: fixed` and leaves the action bar's flex box
  host: { class: 'btn-group' },
})
export class DeploymentDelete {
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
    this.translations.format(this.t().deployments.delete.title, {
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
        this.errors.set(toErrorMessages(error, this.t().deployments.delete.failed));
      },
    });
  }
}
