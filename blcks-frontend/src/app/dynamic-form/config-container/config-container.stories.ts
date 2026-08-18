import { Injectable } from '@angular/core';
import { FormBuilder, FormGroup } from '@angular/forms';
import { applicationConfig, componentWrapperDecorator, Meta, StoryObj } from '@storybook/angular';
import { Observable, of } from 'rxjs';

import {
  ConfigurationOptionContainer,
  ConfigurationOptionContainerOptionsInner,
  DropdownChoice,
  ErrorMessageResponse,
} from '../../api';
import { EntitySource, provideEntitySource } from '../entity-source/entity-source';
import { buildForm, populateForm, type ConfigSection } from '../wizard-form';
import { ConfigContainer } from './config-container';

/** Stubbed entity source so the entitylist control renders without a backend. */
@Injectable()
class StoryDomainsSource implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([
      { label: 'example.com', name: 'domain-1' },
      { label: 'other.example.org', name: 'domain-2' },
      { label: 'blog.example.net', name: 'domain-3' },
    ]);
  }
}

/**
 * The generic editor's kitchen sink: one section holding every input element,
 * rendered through the real {@link ConfigContainer} with a form built and
 * populated by the same `buildForm`/`populateForm` helpers the service editor
 * uses - so every control renders exactly as it would in the app. Variants
 * show the populated editor, the readonly rendering and backend validation
 * errors.
 */
const meta: Meta<ConfigContainer> = {
  title: 'dynamic-form/GenericEditor',
  component: ConfigContainer,
  decorators: [
    applicationConfig({
      providers: [StoryDomainsSource, provideEntitySource('domains', StoryDomainsSource)],
    }),
    componentWrapperDecorator(
      (story) => `<div class="container py-4" style="max-width: 40rem">${story}</div>`,
    ),
  ],
};

export default meta;
type Story = StoryObj<ConfigContainer>;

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

/** Every input element the generic editor can render, one option each. */
const ALL_OPTIONS: ConfigurationOptionContainerOptionsInner[] = [
  {
    type: 'text',
    attribute: 'hostname',
    title: 'Hostname',
    description: 'Plain single-line text input.',
    required: true,
    readonly: false,
  },
  {
    type: 'secret',
    attribute: 'password',
    title: 'Password',
    description: 'Masked text input.',
    required: true,
    readonly: false,
  },
  {
    type: 'number',
    attribute: 'port',
    title: 'Port',
    description: 'Full non-decimal numbers.',
    required: false,
    readonly: false,
  },
  {
    type: 'choice',
    display: 'dropdown',
    attribute: 'size',
    title: 'Size',
    description: 'Single-select dropdown.',
    choices: SIZE_CHOICES,
    required: true,
    readonly: false,
  },
  {
    type: 'choice',
    display: 'card',
    attribute: 'plan',
    title: 'Plan',
    description: 'Single-select card grid.',
    choices: SIZE_CHOICES,
    required: false,
    readonly: false,
  },
  {
    type: 'choice',
    display: 'multi',
    attribute: 'features',
    title: 'Features',
    description: 'Multi-select checkbox list.',
    choices: FEATURE_CHOICES,
    required: false,
    readonly: false,
  },
  {
    type: 'choice',
    display: 'tag',
    attribute: 'regions',
    title: 'Regions',
    description: 'Multi-select tag/chip selector.',
    choices: REGION_CHOICES,
    required: false,
    readonly: false,
  },
  {
    type: 'boolean',
    attribute: 'tlsEnabled',
    title: 'TLS enabled',
    description: 'On/off switch storing a real boolean.',
    required: false,
    readonly: false,
  },
  {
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
  {
    type: 'entitylist',
    attribute: 'domains',
    entity: 'domains',
    title: 'Domains',
    description: 'Multi-select over another entity kind, choices from a registered entity source.',
    required: false,
    readonly: false,
  },
  {
    type: 'keyvalue',
    attribute: 'environment',
    title: 'Environment variables',
    description: 'Open set of key/value pairs, edited as inline rows.',
    keyLabel: 'Variable',
    valueLabel: 'Value',
    required: false,
    readonly: false,
  },
  {
    type: 'typedkeyvalue',
    attribute: 'settings',
    title: 'Settings',
    description: 'Key/value pairs over a predefined key set with typed values.',
    keyLabel: 'Setting',
    valueLabel: 'Value',
    keys: [
      {
        type: 'boolean',
        attribute: 'debug',
        title: 'Debug output',
        description: 'Verbose logging.',
        required: false,
        readonly: false,
      },
      { type: 'text', attribute: 'prefix', required: false, readonly: false },
      {
        type: 'choice',
        display: 'dropdown',
        attribute: 'logLevel',
        title: 'Log level',
        choices: [
          { label: 'Info', name: 'info' },
          { label: 'Debug', name: 'debug' },
        ],
        required: false,
        readonly: false,
      },
    ],
    required: false,
    readonly: false,
  },
];

/** The values the editor is populated with, one per option. */
const ALL_VALUES: Record<string, unknown> = {
  hostname: 'db-primary',
  password: 'hunter2',
  port: '5432',
  size: 'medium',
  plan: 'large',
  features: ['backups', 'metrics'],
  regions: ['eu-central', 'us-east'],
  tlsEnabled: true,
  domains: ['domain-1', 'domain-3'],
  volumes: [{ name: 'data', size: '10' }],
  environment: { JAVA_OPTS: '-Xmx512m', LOG_LEVEL: 'info' },
  settings: { debug: true, logLevel: 'info' },
};

/**
 * Builds a story rendering [options] as one editor section, populated with
 * [values], mirroring how the service editor builds its form.
 */
function editorStory(
  options: ConfigurationOptionContainerOptionsInner[],
  values: Record<string, unknown>,
  errors: ErrorMessageResponse[] = [],
): Story {
  const fb = new FormBuilder();
  const container: ConfigurationOptionContainer = {
    id: 'container',
    type: 'vertical',
    options,
    children: [],
  };
  const section: ConfigSection = { id: 'editor', containers: [container] };
  const form = buildForm(fb, [section]);
  populateForm(fb, [section], form, values);
  return { args: { container, stepGroup: form.get('editor') as FormGroup, errors } };
}

/** Every input element, populated as the editor would show a stored configuration. */
export const AllInputs: Story = editorStory(ALL_OPTIONS, ALL_VALUES);

/** The same section as the read-only configuration view renders it. */
export const AllInputsReadonly: Story = editorStory(
  ALL_OPTIONS.map((option) => ({ ...option, readonly: true })),
  ALL_VALUES,
);

/** Backend validation errors attached to their fields. */
export const ValidationErrors: Story = editorStory(ALL_OPTIONS, ALL_VALUES, [
  { code: 'NAME_TAKEN', field: 'hostname', message: 'this hostname is already in use' },
  { code: 'OUT_OF_RANGE', field: 'port', message: 'port must be between 1 and 65535' },
]);
