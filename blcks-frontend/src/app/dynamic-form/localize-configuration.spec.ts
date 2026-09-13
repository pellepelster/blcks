import {
  ChoiceConfigurationOption,
  ConfigurationOptionContainer,
  ListConfigurationOption,
  ServiceFrontendConfiguration,
} from '../api';
import type { ConfigurationTexts } from '../i18n';
import { localizeConfiguration } from './localize-configuration';

const CONFIG: ServiceFrontendConfiguration = {
  type: 'postgresql-standalone',
  create: {
    title: 'PostgreSQL',
    description: 'Managed PostgreSQL databases',
    steps: [
      {
        id: 'general',
        title: 'General',
        children: [
          {
            id: 'general',
            type: 'vertical',
            options: [{ type: 'text', attribute: 'name', required: false, readonly: false }],
            children: [],
          },
        ],
      },
    ],
  },
  editor: {
    title: 'PostgreSQL',
    sections: [
      {
        id: 'contents',
        type: 'vertical',
        title: 'Databases',
        description: 'What the instance holds.',
        options: [
          {
            type: 'choice',
            attribute: 'version',
            title: 'Version',
            display: 'dropdown',
            choices: [{ name: '17', label: 'PostgreSQL 17' }],
          } as ChoiceConfigurationOption,
          {
            type: 'list',
            attribute: 'databases',
            required: false,
            readonly: false,
            title: 'Databases',
            options: [
              { type: 'text', attribute: 'name', required: false, readonly: false, title: 'Name' },
            ],
            lists: [
              {
                type: 'list',
                attribute: 'users',
                required: false,
                readonly: false,
                title: 'Users',
                options: [
                  {
                    type: 'boolean',
                    attribute: 'admin',
                    required: false,
                    readonly: false,
                    title: 'Admin',
                  },
                ],
                lists: [],
              },
            ],
          } as ListConfigurationOption,
        ],
        children: [
          {
            id: 'nested',
            type: 'horizontal',
            title: 'Nested',
            options: [
              {
                type: 'keyvalue',
                attribute: 'labels',
                required: false,
                readonly: false,
                keyLabel: 'Key',
                valueLabel: 'Value',
              },
            ],
            children: [],
          },
        ],
      },
    ],
  },
};

const TEXTS: ConfigurationTexts = {
  'postgresql-standalone': {
    create: { description: 'Verwaltete PostgreSQL-Datenbanken' },
    editor: { title: 'PostgreSQL bearbeiten' },
    steps: { general: { title: 'Allgemein' } },
    containers: {
      contents: { title: 'Datenbanken' },
      nested: { description: 'Verschachtelt' },
    },
    options: {
      version: { choices: { '17': 'PostgreSQL 17 (de)' } },
      databases: { title: 'Datenbanken' },
      'databases.users': { title: 'Benutzer' },
      'databases.users.admin': { description: 'Darf alles.' },
      labels: { keyLabel: 'Schlüssel' },
    },
  },
};

describe('localizeConfiguration', () => {
  const localized = localizeConfiguration(TEXTS, CONFIG);
  const section = localized.editor.sections[0];
  const [version, databases] = section.options as [
    ChoiceConfigurationOption,
    ListConfigurationOption,
  ];

  it('returns a type the catalog has not learned as it arrived', () => {
    const config = { ...CONFIG, type: 'surprise' };
    expect(localizeConfiguration(TEXTS, config)).toBe(config);
  });

  it('keeps the server text where the catalog states none', () => {
    expect(localized.create.title).toBe('PostgreSQL');
    expect(section.description).toBe('What the instance holds.');
    expect(version.title).toBe('Version');
    expect(databases.options[0].title).toBe('Name');
  });

  it('translates the wizard, the editor, steps and containers', () => {
    expect(localized.create.description).toBe('Verwaltete PostgreSQL-Datenbanken');
    expect(localized.editor.title).toBe('PostgreSQL bearbeiten');
    expect(localized.create.steps[0].title).toBe('Allgemein');
    expect(section.title).toBe('Datenbanken');
    expect(section.children[0].description).toBe('Verschachtelt');
  });

  it('translates options down through nested lists, by attribute path', () => {
    expect(databases.title).toBe('Datenbanken');
    expect(databases.lists[0].title).toBe('Benutzer');
    expect(databases.lists[0].options[0].description).toBe('Darf alles.');
  });

  it('translates choice labels by choice name and the labels of a key-value editor', () => {
    expect(version.choices[0].label).toBe('PostgreSQL 17 (de)');
    const nested: ConfigurationOptionContainer = section.children[0];
    expect(nested.options[0]).toEqual(
      expect.objectContaining({ keyLabel: 'Schlüssel', valueLabel: 'Value' }),
    );
  });

  it('leaves the configuration it was given untouched', () => {
    expect(CONFIG.editor.sections[0].title).toBe('Databases');
    expect(
      (CONFIG.editor.sections[0].options[0] as ChoiceConfigurationOption).choices[0].label,
    ).toBe('PostgreSQL 17');
  });
});
