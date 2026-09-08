import { loadCatalog } from './app/i18n/translations';

// The catalogs load on demand, and a spec that renders a translated template reads
// one synchronously. Warming both up front keeps `setLocale` synchronous for the
// specs (it only awaits when a catalog is still missing), the way the app initializer
// has the startup catalog in before the first render.
await loadCatalog('en');
await loadCatalog('de');

/**
 * Unit-test setup. jsdom has no canvas, so every chart the tests render made it print
 * "HTMLCanvasElement's getContext() method is not implemented" - around twenty lines per
 * run, between the results. Answering null is what jsdom does after the warning anyway, and
 * chart.js draws nothing either way, so the tests behave the same and say less.
 */
HTMLCanvasElement.prototype.getContext = () => null;
