import { Component, OnInit, inject, input, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { DropdownChoice, ErrorMessageResponse, ServicesControllerService } from '../../../api';
import { TagSelect } from '../../../tag-select/tag-select';

/**
 * Renders a service-link option: a tag multi-select whose choices are the tenant's services,
 * fetched from the backend. The choice `label` is the service name and the stored value is the
 * service id, so the bound control holds the list of selected service ids. Rendering is delegated to
 * {@link TagSelect}; the form control is passed straight through.
 */
@Component({
  selector: 'app-service-link-select',
  imports: [ReactiveFormsModule, TagSelect],
  templateUrl: './service-link-select.html',
})
export class ServiceLinkSelect implements OnInit {
  private readonly serviceService = inject(ServicesControllerService);

  readonly control = input.required<FormControl<string[]>>();
  readonly label = input('');
  readonly field = input.required<string>();
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly choices = signal<DropdownChoice[]>([]);
  protected readonly loading = signal(true);

  ngOnInit(): void {
    this.serviceService.list().subscribe({
      next: (services) => {
        this.choices.set(services.map((service) => ({ label: service.name, name: service.id })));
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
  }
}
