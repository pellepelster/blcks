/**
 * Cross-cutting UI shells and helpers shared across features. Consumers import from
 * here; files inside the folder import their siblings by relative path.
 */
export { SectionOutlet } from './section-outlet/section-outlet';
export { ResourceListPage } from './resource-list-page/resource-list-page';
export { Paginator } from './paginator/paginator';
export { EntityOverviewPanel } from './entity-overview-panel/entity-overview-panel';
export { EntityStatus } from './entity-status/entity-status';
export { CopyButton } from './copy-button/copy-button';
export { WizardShell } from './wizard-shell/wizard-shell';
export { HealthColorPipe, StatusColorPipe } from './entity-status/status-color.pipe';
export { HealthLabelPipe, StatusLabelPipe } from './entity-status/status-label.pipe';
export { healthTone, statusTone, type StatusTone } from './entity-status/status-tone';
export { LocalDateTimePipe } from './local-date-time.pipe';
export { load, poll, type LoadTarget } from './load';
export { formatMemory, formatDisk } from './format';
export { FailedImages } from './failed-images';
export { stepNav, type StepNav } from './step-nav';
