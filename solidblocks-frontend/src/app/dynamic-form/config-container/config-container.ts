import { Component, computed, input } from '@angular/core';
import { FormGroup } from '@angular/forms';

import { ConfigurationOptionContainer, ErrorMessageResponse } from '../../api';
import { ConfigOption } from '../config-option/config-option';
import { displayTitle } from '../wizard-form';

/**
 * Renders one configuration container: its options laid out horizontally or
 * vertically, then recurses into nested child containers. Each container binds
 * to its own group within the section (see {@link buildForm}).
 */
@Component({
  selector: 'app-config-container',
  imports: [ConfigOption],
  templateUrl: './config-container.html',
  styleUrl: './config-container.css',
})
export class ConfigContainer {
  readonly container = input.required<ConfigurationOptionContainer>();
  readonly stepGroup = input.required<FormGroup>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly group = computed(() => this.stepGroup().get(this.container().id) as FormGroup);
  protected readonly horizontal = computed(() => this.container().type === 'horizontal');

  protected readonly title = computed(() => displayTitle(this.container()));
  /** A container only shows a header when it carries an explicit title or description. */
  protected readonly showHeader = computed(
    () => !!(this.container().title || this.container().description),
  );
}
