import { Component, OnInit, inject, input, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import {
  ConfigurationOption,
  DropdownChoice,
  ErrorMessageResponse,
  ServicesControllerService,
} from '../../api';
import { optionTitle, TagSelect } from '../../dynamic-form';

/**
 * Custom control for the `service-link` option: a tag multi-select whose choices are the services
 * the configured service may link to, fetched from `/services/types/<type>/links`. The choice
 * `label` is the service name and the stored value is the service id, so the bound control holds the
 * list of selected service ids. Registered via {@link provideCustomControl}; rendering is delegated
 * to {@link TagSelect}.
 */
@Component({
  selector: 'app-service-link-control',
  imports: [ReactiveFormsModule, TagSelect],
  templateUrl: './service-link-control.html',
})
export class ServiceLinkControl implements OnInit {
  private readonly serviceService = inject(ServicesControllerService);

  readonly option = input.required<ConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);
  /** Part of the custom-control contract; unused by this control. */
  readonly model = input<Record<string, unknown>>({});
  /** The configured service's type, used to fetch its linkable services. */
  readonly serviceType = input.required<string>();

  protected readonly choices = signal<DropdownChoice[]>([]);
  protected readonly loading = signal(true);
  protected readonly optionTitle = optionTitle;

  ngOnInit(): void {
    this.serviceService.linkableServices(this.serviceType()).subscribe({
      next: (choices) => {
        this.choices.set(choices);
        this.loading.set(false);
      },
      error: () => this.loading.set(false),
    });
  }
}
