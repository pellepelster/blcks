import { InjectionToken, Provider, Type } from '@angular/core';
import { FormControl } from '@angular/forms';

import { ConfigurationOption, ErrorMessageResponse } from '../../api';

/**
 * Inputs a custom control component receives when it renders a
 * `CustomConfigurationOption`. The component should declare a matching `input()`
 * for each: it reads/writes its value through {@link control} and may consult
 * {@link model} — the full configuration json assembled so far.
 */
export interface CustomControlInputs {
  option: ConfigurationOption;
  control: FormControl;
  field: string;
  errors: ErrorMessageResponse[];
  model: Record<string, unknown>;
  /** The `type` of the service being configured (the consumer). */
  serviceType: string;
}

/** Maps a backend option `type` to the component that renders it. */
export interface CustomControlRegistration {
  type: string;
  component: Type<unknown>;
}

/** Multi-provider token collecting every registered custom control. */
export const CUSTOM_CONFIG_CONTROL = new InjectionToken<CustomControlRegistration[]>(
  'CUSTOM_CONFIG_CONTROL',
);

/**
 * Registers [component] as the custom control for `CustomConfigurationOption`s
 * whose `type` is [type]. Add the returned provider to the application providers
 * (it must be visible to the root {@link CustomControlRegistry}).
 */
export function provideCustomControl(type: string, component: Type<unknown>): Provider {
  return { provide: CUSTOM_CONFIG_CONTROL, multi: true, useValue: { type, component } };
}
