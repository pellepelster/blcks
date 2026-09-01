import { Component, computed, inject } from '@angular/core';

import { Messages, Translations } from '../../i18n';
import { DeploymentStore } from '../deployment-store';
import { DeploymentExports, ExportsSource } from './deployment-exports';

/**
 * What each service type says its archive holds. The sentence belongs to the type, not to the
 * deployment, so it is the type's own copy the service views already show - a deployment page
 * repeats it rather than inventing a second wording for the same archive. A type that is not
 * listed falls back to the generic sentence.
 */
const DESCRIPTIONS: Record<string, (messages: Messages) => string> = {
  'postgresql-standalone': (messages) => messages.postgresql.exports.description,
  pages: (messages) => messages.pages.exports.description,
};

/**
 * The "Exports" tab of a deployment's own view: the route names the deployment, so {@link
 * DeploymentExports} lists and takes exports of that one rollout without asking which
 * environment - this one, the deployment's.
 */
@Component({
  selector: 'blcks-deployment-exports-tab',
  imports: [DeploymentExports],
  template: `
    @if (source(); as source) {
      <blcks-deployment-exports [source]="source" [description]="description()" />
    }
  `,
})
export class DeploymentExportsTab {
  private readonly t = inject(Translations).messages;

  private readonly store = inject(DeploymentStore);

  /** Null until the shell's read lands: the service type comes from it, not a second read. */
  protected readonly source = computed<ExportsSource | null>(() =>
    this.store.deployment.value() ? { kind: 'deployment', deploymentId: this.store.id } : null,
  );

  protected readonly description = computed(() => {
    const type = this.store.deployment.value()?.service.type;
    const messages = this.t();
    return (
      (type ? DESCRIPTIONS[type] : undefined)?.(messages) ??
      messages.deployments.view.exports.description
    );
  });
}
