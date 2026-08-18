# blcks-theme

The infra::provision "terminal" design system (palette derived from the rack-LED icon: green /
yellow / amber on black), shared by everything that needs blcks styling - the console frontend, the
Keycloak login theme, and later static pages (e.g. Caddy error pages).

- `scss/_tokens.scss` - pure design tokens (palette, fonts, radii), no Bootstrap dependency.
- `scss/theme.scss` - Bootstrap 5.3+ forwarded with the tokens as its configuration, so loading
  it pulls in the themed Bootstrap itself.
- `scss/components.scss` - custom components (`.status`, `.terminal`, `.label-mono`, …); load
  **after** `theme`.

Angular apps depend on it via `"blcks-theme": "file:../blcks-theme"` and load it in their
global stylesheet:

```scss
@use 'blcks-theme/scss/theme';
@use 'blcks-theme/scss/components';
```

Bootstrap is a dependency of this package, not of the consumers - `theme.scss` configures it
through `@forward … with (…)`, which only works if the same copy is loaded. Every consumer
therefore renders the same Bootstrap build, and the version is bumped here.

Fonts (IBM Plex Sans/Mono) are not loaded by the theme - consumers self-host them via
`@fontsource/ibm-plex-{sans,mono}` in their `angular.json` styles array.

Consumers without a Sass pipeline use the compiled bundle: `npm install && npm run build` produces
`dist/blcks-theme.css` (themed Bootstrap + components).
