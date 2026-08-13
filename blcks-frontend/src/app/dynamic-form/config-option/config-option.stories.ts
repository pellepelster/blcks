import { FormBuilder, FormGroup } from '@angular/forms';
import { componentWrapperDecorator, Meta, StoryObj } from '@storybook/angular';

import { ConfigurationOptionContainerOptionsInner, DropdownChoice } from '../../api';
import { buildForm, populateForm, type ConfigSection } from '../wizard-form';
import { ConfigOption } from './config-option';

/**
 * One story per backend `ConfigurationOption` type, each rendered through the
 * real {@link ConfigOption} renderer with a pre-populated value: text, secret,
 * number, all four choice displays, list, keyvalue and an (unregistered)
 * custom option.
 */
const meta: Meta<ConfigOption> = {
  title: 'dynamic-form/ConfigOption',
  component: ConfigOption,
  decorators: [
    componentWrapperDecorator(
      (story) => `<div class="container py-4" style="max-width: 40rem">${story}</div>`,
    ),
  ],
};

export default meta;
type Story = StoryObj<ConfigOption>;

/**
 * Builds a story whose form group is created and populated by the same
 * `buildForm`/`populateForm` helpers the wizard and editor use, so each
 * control renders exactly as it would in the app.
 */
function optionStory(option: ConfigurationOptionContainerOptionsInner, value?: unknown): Story {
  const fb = new FormBuilder();
  const section: ConfigSection = {
    id: 'story',
    containers: [{ id: 'container', type: 'vertical', options: [option], children: [] }],
  };
  const form = buildForm(fb, [section]);
  populateForm(fb, [section], form, value === undefined ? {} : { [option.attribute]: value });
  return { args: { option, group: form.get('story.container') as FormGroup } };
}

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

export const Text: Story = optionStory(
  {
    type: 'text',
    attribute: 'hostname',
    title: 'Hostname',
    description: 'Plain single-line text input.',
    required: true,
    readonly: false,
  },
  'db-primary',
);

export const Secret: Story = optionStory(
  {
    type: 'secret',
    attribute: 'password',
    title: 'Password',
    description: 'Masked text input.',
    required: true,
    readonly: false,
  },
  'hunter2',
);

export const Number: Story = optionStory(
  {
    type: 'number',
    attribute: 'port',
    title: 'Port',
    description: 'Full non-decimal numbers.',
    required: false,
    readonly: false,
  },
  '5432',
);

export const ChoiceDropdown: Story = optionStory(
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
  'medium',
);

export const ChoiceCard: Story = optionStory(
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
  'large',
);

export const ChoiceMulti: Story = optionStory(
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
  ['backups', 'metrics'],
);

export const ChoiceTag: Story = optionStory(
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
  ['eu-central', 'us-east'],
);

export const List: Story = optionStory(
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
  [{ name: 'data', size: '10' }],
);

export const Boolean: Story = optionStory(
  {
    type: 'boolean',
    attribute: 'tlsEnabled',
    title: 'TLS enabled',
    description: 'On/off switch storing a real boolean.',
    required: false,
    readonly: false,
  },
  true,
);

export const KeyValue: Story = optionStory(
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
  { JAVA_OPTS: '-Xmx512m', LOG_LEVEL: 'info' },
);

export const TypedKeyValue: Story = optionStory(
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
      // no title: the raw key is shown in the dropdown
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
  { debug: true, logLevel: 'info' },
);

export const CustomUnregistered: Story = optionStory({
  type: 'story-custom',
  attribute: 'custom',
  title: 'Custom',
  required: false,
  readonly: false,
});
