import { Component } from '@angular/core';

import { ResourceListPage, ResourceListSection } from '../shared';

/**
 * Visual story for the two shared list shells, exercised by the Playwright spec. Both render
 * the same four states in the same order - loading, error, empty, table - so they are shown
 * side by side: the page shell owns a whole route, the section shell sits inside one.
 */
@Component({
  selector: 'blcks-resource-list-stories',
  imports: [ResourceListPage, ResourceListSection],
  template: `
    <div class="container py-4" style="max-width: 60rem">
      <section data-story="resource-list-page" class="mb-4">
        <blcks-resource-list-page title="Servers" subtitle="What runs the tenant's services.">
          <a pageAction class="btn btn-primary" href="#">+ Add server</a>
          <thead>
            <tr>
              <th scope="col" class="label-mono">Name</th>
              <th scope="col" class="label-mono">Provider</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td class="font-mono fw-semibold">web-1</td>
              <td class="font-mono text-secondary">libvirt</td>
            </tr>
            <tr>
              <td class="font-mono fw-semibold">web-2</td>
              <td class="font-mono text-secondary">hetzner-cloud</td>
            </tr>
          </tbody>
          <div footer class="mt-3 text-muted small">2 servers</div>
        </blcks-resource-list-page>
      </section>

      <section data-story="resource-list-page-loading" class="mb-4">
        <blcks-resource-list-page title="Servers" [loading]="true" />
      </section>

      <section data-story="resource-list-page-error" class="mb-4">
        <blcks-resource-list-page
          title="Servers"
          [error]="true"
          errorText="Could not load servers."
        />
      </section>

      <section data-story="resource-list-page-empty" class="mb-4">
        <blcks-resource-list-page
          title="Servers"
          [empty]="true"
          emptyText="No servers yet. Create your first one."
        />
      </section>

      <section data-story="resource-list-section" class="mb-4">
        <blcks-resource-list-section title="Domains" subtitle="3 total">
          <a sectionAction class="btn btn-sm btn-outline-primary" href="#">Add</a>
          <thead>
            <tr>
              <th scope="col" class="label-mono">Name</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td class="font-mono fw-semibold">example.com</td>
            </tr>
          </tbody>
        </blcks-resource-list-section>
      </section>

      <section data-story="resource-list-section-empty">
        <blcks-resource-list-section title="Domains" [empty]="true" emptyText="No domains yet." />
      </section>
    </div>
  `,
})
export class ResourceListStories {}
