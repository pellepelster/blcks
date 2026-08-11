import { Component } from '@angular/core';

interface Swatch {
  name: string;
  hex: string;
  usage: string;
}

interface SwatchGroup {
  id: string;
  title: string;
  description: string;
  swatches: Swatch[];
}

/**
 * Visual story page showcasing the full infra::provision color palette as
 * defined in the blcks-theme package (`solidblocks-theme/scss/_tokens.scss`),
 * grouped the same way: the
 * rack-LED brand colors, the light "paper" surface and the always-dark
 * "terminal" surface. The hex values are intentionally duplicated here — the
 * story documents the palette, it does not drive it.
 */
@Component({
  selector: 'blcks-color-stories',
  template: `
    <div class="container py-4" style="max-width: 64rem">
      <h1 class="h4 mb-1">infra::provision palette</h1>
      <p class="text-muted mb-4">
        Defined in <span class="font-mono">solidblocks-theme/scss/_tokens.scss</span> — derived from
        the rack-LED icon (green / yellow / amber on black).
      </p>

      @for (group of groups; track group.id) {
        <section [attr.data-story]="group.id" class="mb-5">
          <h2 class="h5 mb-1">{{ group.title }}</h2>
          <p class="text-muted small mb-3">{{ group.description }}</p>
          <div class="swatch-grid">
            @for (swatch of group.swatches; track swatch.name) {
              <div class="swatch">
                <div class="swatch-color" [style.background]="swatch.hex"></div>
                <div class="label-mono mt-2">{{ swatch.name }}</div>
                <div class="font-mono small">{{ swatch.hex }}</div>
                <div class="text-muted small">{{ swatch.usage }}</div>
              </div>
            }
          </div>
        </section>
      }
    </div>
  `,
  styles: `
    .swatch-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(9.5rem, 1fr));
      gap: 1rem;
    }

    .swatch-color {
      height: 4rem;
      border: 1px solid var(--bs-border-color);
      border-radius: var(--bs-border-radius);
    }
  `,
})
export class ColorStories {
  protected readonly groups: SwatchGroup[] = [
    {
      id: 'brand',
      title: 'Brand / status LEDs',
      description:
        'The rack-LED colors; also mapped onto the Bootstrap roles primary, success, warning, info, danger and secondary.',
      swatches: [
        { name: '$term-green', hex: '#30c070', usage: 'running · primary · success' },
        { name: '$term-yellow', hex: '#f0d030', usage: 'degraded · warning' },
        { name: '$term-amber', hex: '#e09050', usage: 'provisioning · info' },
        { name: '$term-red', hex: '#e0604f', usage: 'failed · danger' },
        { name: '$term-gray', hex: '#7c857f', usage: 'stopped · neutral · secondary' },
      ],
    },
    {
      id: 'paper',
      title: 'Paper surface',
      description: 'The light working surface every screen renders on.',
      swatches: [
        { name: '$paper-bg', hex: '#f4f2ec', usage: 'main canvas' },
        { name: '$paper-surface', hex: '#faf8f2', usage: 'cards · panels' },
        { name: '$paper-raised', hex: '#f1ece0', usage: 'inputs · table head · secondary fills' },
        { name: '$paper-sidebar', hex: '#e9e6db', usage: 'navigation rail' },
        { name: '$paper-line', hex: '#ddd5c3', usage: 'hairline borders' },
        { name: '$paper-ink', hex: '#1a1710', usage: 'body text' },
        { name: '$paper-muted', hex: '#736b58', usage: 'secondary text' },
      ],
    },
    {
      id: 'terminal',
      title: 'Terminal surface',
      description: 'The always-dark neutrals used by the terminal / log panel.',
      swatches: [
        { name: '$term-bg', hex: '#0b0d0c', usage: 'panel background' },
        { name: '$term-surface', hex: '#121514', usage: 'panel surface' },
        { name: '$term-raised', hex: '#191d1b', usage: 'raised fills' },
        { name: '$term-line', hex: '#222826', usage: 'panel borders' },
        { name: '$term-ink', hex: '#e3e8e4', usage: 'panel text' },
        { name: '$term-muted', hex: '#8a938d', usage: 'panel secondary text' },
      ],
    },
  ];
}
