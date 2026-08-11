import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

/**
 * Shell for a routed feature section: a padded container wrapping the section's
 * child routes. Shared by every feature's routes, replacing the per-feature outlet
 * components that were byte-identical bar their selector.
 */
@Component({
  selector: 'blcks-section-outlet',
  imports: [RouterOutlet],
  template: `<div class="container py-4"><router-outlet /></div>`,
})
export class SectionOutlet {}
