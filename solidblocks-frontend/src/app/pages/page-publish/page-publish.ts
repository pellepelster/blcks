import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ServicesControllerService } from '../../api';
import { PageDeploymentHint } from '../page-editor/page-deployment-hint';

/**
 * "Publish" tab of the pages view: everything about publishing the page,
 * currently the hugo deploy target.
 */
@Component({
  selector: 'app-page-publish',
  imports: [PageDeploymentHint],
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">Could not load the page.</div>
      } @else {
        <app-page-deployment-hint [name]="name()" />
      }
    </div>
  `,
})
export class PagePublish {
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly name = signal('');
  protected readonly loadError = signal(false);

  constructor() {
    this.serviceService.get(this.id).subscribe({
      next: (service) => this.name.set(service.name),
      error: () => this.loadError.set(true),
    });
  }
}
