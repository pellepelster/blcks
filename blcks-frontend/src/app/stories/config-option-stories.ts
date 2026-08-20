import { Component, inject } from '@angular/core';
import { FormBuilder, FormGroup } from '@angular/forms';

import { ConfigurationOptionContainerOptionsInner, DropdownChoice } from '../api';
import { buildForm, ConfigOption, populateForm, type ConfigSection } from '../dynamic-form';

/**
 * Visual story page for the {@link ConfigOption} renderer, exercised by the
 * Playwright spec. Shows every backend `ConfigurationOption` type with a
 * pre-populated value: text, secret, number, all four choice displays, list,
 * keyvalue and an (unregistered) custom option.
 */

const SIZE_CHOICES: DropdownChoice[] = [
  { label: 'Small', name: 'small' },
  { label: 'Medium', name: 'medium' },
  { label: 'Large', name: 'large' },
];

const FEATURE_CHOICES: DropdownChoice[] = [
  { label: 'Backups', name: 'backups' },
  { label: 'Metrics', name: 'metrics' },
  { label: 'Alerting', name: 'alerting' },
];

const REGION_CHOICES: DropdownChoice[] = [
  { label: 'EU Central', name: 'eu-central' },
  { label: 'US East', name: 'us-east' },
  { label: 'AP South', name: 'ap-south' },
];

interface Story {
  story: string;
  heading: string;
  option: ConfigurationOptionContainerOptionsInner;
}

const STORIES: Story[] = [
  {
    story: 'text',
    heading: 'Text',
    option: {
      type: 'text',
      attribute: 'hostname',
      title: 'Hostname',
      description: 'Plain single-line text input.',
      required: true,
      readonly: false,
    },
  },
  {
    story: 'secret',
    heading: 'Secret',
    option: {
      type: 'secret',
      attribute: 'password',
      title: 'Password',
      description: 'Masked text input.',
      required: true,
      readonly: false,
    },
  },
  {
    story: 'number',
    heading: 'Number',
    option: {
      type: 'number',
      attribute: 'port',
      title: 'Port',
      description: 'Full non-decimal numbers.',
      required: false,
      readonly: false,
    },
  },
  {
    story: 'choice-dropdown',
    heading: 'Choice — dropdown',
    option: {
      type: 'choice',
      display: 'dropdown',
      attribute: 'size',
      title: 'Size',
      description: 'Single-select dropdown.',
      choices: SIZE_CHOICES,
      required: true,
      readonly: false,
    },
  },
  {
    story: 'choice-card',
    heading: 'Choice — card',
    option: {
      type: 'choice',
      display: 'card',
      attribute: 'plan',
      title: 'Plan',
      description: 'Single-select card grid.',
      choices: SIZE_CHOICES,
      required: false,
      readonly: false,
    },
  },
  {
    story: 'choice-multi',
    heading: 'Choice — multi',
    option: {
      type: 'choice',
      display: 'multi',
      attribute: 'features',
      title: 'Features',
      description: 'Multi-select checkbox list.',
      choices: FEATURE_CHOICES,
      required: false,
      readonly: false,
    },
  },
  {
    story: 'choice-tag',
    heading: 'Choice — tag',
    option: {
      type: 'choice',
      display: 'tag',
      attribute: 'regions',
      title: 'Regions',
      description: 'Multi-select tag/chip selector.',
      choices: REGION_CHOICES,
      required: false,
      readonly: false,
    },
  },
  {
    story: 'list',
    heading: 'List',
    option: {
      type: 'list',
      attribute: 'volumes',
      title: 'Volumes',
      description: 'Object list; items are added via a modal dialog.',
      options: [
        { type: 'text', attribute: 'name', title: 'Name', required: true, readonly: false },
        { type: 'number', attribute: 'size', title: 'Size (GB)', required: true, readonly: false },
      ],
      required: false,
      readonly: false,
    },
  },
  {
    story: 'keyvalue',
    heading: 'Key/value',
    option: {
      type: 'keyvalue',
      attribute: 'environment',
      title: 'Environment variables',
      description: 'Open set of key/value pairs, edited as inline rows.',
      keyLabel: 'Variable',
      valueLabel: 'Value',
      required: false,
      readonly: false,
    },
  },
  {
    // Outside an editor there is no service to upload to, which is the state this renders;
    // the populated control is covered by its unit spec, where the endpoint can be stubbed.
    story: 'artifact',
    heading: 'Artifact (no service yet)',
    option: {
      type: 'artifact',
      attribute: 'artifact',
      artifactType: 'application-jar',
      title: 'Application archive',
      description: 'Uploads the file the edited service runs; saving writes it as a new version.',
      accept: '.jar,.zip',
      required: false,
      readonly: false,
    },
  },
  {
    story: 'custom',
    heading: 'Custom (unregistered)',
    option: {
      type: 'story-custom',
      attribute: 'custom',
      title: 'Custom',
      required: false,
      readonly: false,
    },
  },
];

const SECTION: ConfigSection = {
  id: 'stories',
  containers: [
    { id: 'options', type: 'vertical', options: STORIES.map((s) => s.option), children: [] },
  ],
};

/** Pre-populated values so every control renders in a filled state. */
const VALUES: Record<string, unknown> = {
  hostname: 'db-primary',
  password: 'hunter2',
  port: '5432',
  size: 'medium',
  plan: 'large',
  features: ['backups', 'metrics'],
  regions: ['eu-central', 'us-east'],
  volumes: [{ name: 'data', size: '10' }],
  environment: { JAVA_OPTS: '-Xmx512m', LOG_LEVEL: 'info' },
};

@Component({
  selector: 'blcks-config-option-stories',
  imports: [ConfigOption],
  template: `
    <div class="container py-4" style="max-width: 40rem">
      <h1 class="h4 mb-4">Configuration option controls</h1>
      @for (entry of stories; track entry.story) {
        <section [attr.data-story]="entry.story" class="mb-5">
          <h2 class="h6 text-muted mb-3">{{ entry.heading }}</h2>
          <blcks-config-option [option]="entry.option" [group]="group" />
        </section>
      }
    </div>
  `,
})
export class ConfigOptionStories {
  protected readonly stories = STORIES;
  protected readonly group: FormGroup;

  constructor() {
    const fb = inject(FormBuilder);
    const form = buildForm(fb, [SECTION]);
    populateForm(fb, [SECTION], form, VALUES);
    this.group = form.get('stories.options') as FormGroup;
  }
}
