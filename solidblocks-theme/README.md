# blcks-theme

The infra::provision "terminal" design system (palette derived from the rack-LED icon: green /
yellow / amber on black), shared by everything that needs blcks styling — the console frontend, the
Keycloak login theme, and later static pages (e.g. Caddy error pages).

- `scss/_tokens.scss` — pure design tokens (palette, fonts, radii), no Bootstrap dependency.
- `scss/theme.scss` — Bootstrap 5.3+ variable overrides; import **before** Bootstrap.
- `scss/components.scss` — custom components (`.status`, `.terminal`, `.label-mono`, …); import
  **after** Bootstrap.

Angular apps depend on it via `"blcks-theme": "file:../solidblocks-theme"` and import in their
global stylesheet (Bootstrap itself stays a dependency of the consumer):

```scss
@import 'blcks-theme/scss/theme';
@import 'bootstrap/scss/bootstrap';
@import 'blcks-theme/scss/components';
```

Fonts (IBM Plex Sans/Mono) are not loaded by the theme — consumers self-host them via
`@fontsource/ibm-plex-{sans,mono}` in their `angular.json` styles array.

Consumers without a Sass pipeline use the compiled bundle: `npm install && npm run build` produces
`dist/blcks-theme.css` (themed Bootstrap + components).
