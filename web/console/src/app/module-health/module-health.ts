import { Component, input } from '@angular/core';

import { ModuleView } from '../health/node-views';

/** The health of a module on one node. */
@Component({
  selector: 'blcks-module-health',
  templateUrl: './module-health.html',
  styleUrl: './module-health.css',
})
export class ModuleHealth {
  readonly module = input.required<ModuleView>();
  /** What the module is shown as, e.g. its name or its node. */
  readonly title = input.required<string>();
}
