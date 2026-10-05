import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

@Component({
  selector: 'blcks-section-outlet',
  imports: [RouterOutlet],
  template: `<div class="container py-4"><router-outlet /></div>`,
})
export class SectionOutlet {}
