import { Component, computed, inject, input, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { SettingsPanel } from '@blcks/settings';
import { UsersPanel } from '@blcks/users';

import { Health } from '../health/health';
import { ModuleHealth } from '../module-health/module-health';
import { PageHeader } from '../page-header/page-header';

const CONFIGURATION = { id: 'configuration', label: 'Configuration' };
/** Only the module that has the users of the cluster. */
const USERS = { id: 'users', label: 'Users' };
const STATUS = { id: 'status', label: 'Status' };

/** The page of a module, made from what the module describes (MODULE-7). Only the users have an own part. */
@Component({
  selector: 'blcks-module',
  imports: [ModuleHealth, PageHeader, RouterLink, SettingsPanel, UsersPanel],
  templateUrl: './module.html',
  styleUrl: './module.css',
})
export class Module {
  protected readonly health = inject(Health);

  /** From the path of the page. */
  readonly type = input.required<string>();
  /** Undefined for the default one. */
  readonly id = input<string>();
  /** From the query of the page. */
  readonly tab = input<string>();

  private readonly configuration = viewChild(SettingsPanel);

  protected readonly key = computed(() => [this.type(), this.id()].filter(Boolean).join('.'));
  protected readonly module = computed(() =>
    this.health.modules().find((module) => module.key === this.key()),
  );
  /** While the module is off, there is only the switch to turn it on (MODULE-8). */
  protected readonly off = computed(() => {
    // The panel knows a change first. The health is known before it is loaded.
    const enabled = this.configuration()?.enabled();
    return enabled === undefined ? !!this.module()?.off : !enabled;
  });
  /** There is no tab for the configuration if the module has none. */
  protected readonly tabs = computed(() => [
    ...(this.hasUsers() ? [USERS] : []),
    ...(this.configuration()?.hasContent() ? [CONFIGURATION] : []),
    STATUS,
  ]);
  protected readonly hasUsers = computed(() => this.key() === 'users');
  /** The first one by default. Undefined until the tabs are known. */
  protected readonly shown = computed(() => {
    if (this.configuration()?.hasContent() === undefined) {
      return undefined;
    }
    const tabs = this.tabs();
    if (this.off() && tabs.includes(CONFIGURATION)) {
      return CONFIGURATION.id;
    }
    return (tabs.find((tab) => tab.id === this.tab()) ?? tabs[0]).id;
  });
  protected readonly nodes = computed(() =>
    this.health.nodes().flatMap((node) => {
      const module = node.modules.find((module) => module.id === this.key());
      return module ? [{ ...node, module }] : [];
    }),
  );
}
