import { loadCatalog } from './app/i18n/translations';

// The catalogs load on demand, and a spec that renders a translated template reads
// one synchronously. Warming both up front keeps `setLocale` synchronous for the
// specs (it only awaits when a catalog is still missing), the way the app initializer
// has the startup catalog in before the first render.
await loadCatalog('en');
await loadCatalog('de');
