import { loadCatalog } from './app/i18n/translations';

await loadCatalog('en');
await loadCatalog('de');

HTMLCanvasElement.prototype.getContext = () => null;
