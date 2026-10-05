import { InjectionToken, Provider, Type } from '@angular/core';
import { FormControl } from '@angular/forms';

import { ConfigurationOption, ErrorMessageResponse } from '../../api';

export interface CustomControlInputs {
  option: ConfigurationOption;
  control: FormControl;
  field: string;
  errors: ErrorMessageResponse[];
  model: Record<string, unknown>;
  serviceType: string;
}

export interface CustomControlRegistration {
  type: string;
  component: Type<unknown>;
}

export const CUSTOM_CONFIG_CONTROL = new InjectionToken<CustomControlRegistration[]>(
  'CUSTOM_CONFIG_CONTROL',
);

export function provideCustomControl(type: string, component: Type<unknown>): Provider {
  return { provide: CUSTOM_CONFIG_CONTROL, multi: true, useValue: { type, component } };
}
