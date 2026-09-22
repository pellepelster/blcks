import { Component } from '@angular/core';

import { EntityOverviewPanel } from '../shared';

/**
 * Visual story page for the {@link EntityOverviewPanel} summary card, exercised
 * by the Playwright spec: the fully loaded panel, a never-updated entity, one
 * stored version of something, and the partial states while metadata or
 * status/health are still loading. The panel colors by the tone the backend
 * sends and labels with the status value itself.
 */
@Component({
  selector: 'blcks-entity-overview-panel-stories',
  imports: [EntityOverviewPanel],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="full" class="mb-5">
        <h2 class="h5 mb-1">Fully loaded</h2>
        <p class="text-muted small mb-3">
          Name, status and health on the first line, the created/updated metadata on the second.
        </p>
        <blcks-entity-overview-panel
          name="example.com"
          created="2026-08-07T12:04:31Z"
          updated="2026-08-08T09:15:00Z"
          status="idle"
          statusTone="ok"
          health="healthy"
        />
      </section>

      <section data-story="never-updated" class="mb-5">
        <h2 class="h5 mb-1">Never updated</h2>
        <p class="text-muted small mb-3">A missing updated timestamp renders as a dash.</p>
        <blcks-entity-overview-panel
          name="example.com"
          created="2026-08-07T12:04:31Z"
          status="error"
          statusTone="error"
          health="unhealthy"
        />
      </section>

      <section data-story="version" class="mb-5">
        <h2 class="h5 mb-1">One stored version</h2>
        <p class="text-muted small mb-3">
          A page showing one version of something puts it beside the name, and drops the updated
          cell: a stored version is written once and never rewritten.
        </p>
        <blcks-entity-overview-panel
          name="example.com"
          [version]="2"
          created="2026-08-07T12:04:31Z"
          [showUpdated]="false"
        />
      </section>

      <section data-story="partial">
        <h2 class="h5 mb-1">Partially loaded</h2>
        <p class="text-muted small mb-3">
          Status/health and metadata can load independently; missing parts stay hidden.
        </p>
        <blcks-entity-overview-panel
          name="example.com"
          status="pending"
          statusTone="working"
          health="unknown"
        />
      </section>
    </div>
  `,
})
export class EntityOverviewPanelStories {}
