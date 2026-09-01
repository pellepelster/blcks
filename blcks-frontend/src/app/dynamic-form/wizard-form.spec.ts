import { FormArray, FormBuilder, FormGroup } from '@angular/forms';

import {
  ServiceFrontendConfigurationCreateWizard,
  ServiceFrontendConfigurationEditor,
} from '../api';
import {
  buildForm,
  buildKeyValuePairGroup,
  buildListItemGroup,
  buildTypedKeyValueRowGroup,
  displayTitle,
  optionTitle,
  editorSections,
  flattenContainers,
  formToJson,
  populateForm,
  wizardSections,
} from './wizard-form';

const wizard: ServiceFrontendConfigurationCreateWizard = {
  title: 'PostgreSQL',
  steps: [
    {
      id: 'page1',
      attribute: 'page1',
      children: [
        {
          id: 'basic',
          attribute: 'basic',
          type: 'vertical',
          options: [
            { attribute: 'name', type: 'text', required: false, readonly: false },
            { attribute: 'password', type: 'text', required: false, readonly: false },
          ],
          children: [
            {
              id: 'tuning',
              attribute: 'tuning',
              type: 'horizontal',
              options: [
                { attribute: 'connections', type: 'number', required: false, readonly: false },
              ],
              children: [],
            },
          ],
        },
        {
          id: 'extensions',
          type: 'vertical',
          options: [
            {
              attribute: 'extensions',
              type: 'list',
              options: [{ attribute: 'extension', type: 'text' }],
            } as never,
          ],
          children: [],
        },
      ],
    },
  ],
};

describe('displayTitle', () => {
  it('uses the explicit title when set', () => {
    expect(displayTitle({ id: 'step1', title: 'General' })).toBe('General');
  });

  it('defaults to the id with the first letter uppercased', () => {
    expect(displayTitle({ id: 'extensions' })).toBe('Extensions');
  });

  it('falls back to the id when the title is empty', () => {
    expect(displayTitle({ id: 'general', title: '' })).toBe('General');
  });
});

describe('optionTitle', () => {
  it('uses the explicit title when set', () => {
    expect(optionTitle({ attribute: 'preloadLibraries', title: 'Preloaded libraries' })).toBe(
      'Preloaded libraries',
    );
  });

  it('defaults to the attribute with the first letter uppercased', () => {
    expect(optionTitle({ attribute: 'version' })).toBe('Version');
  });
});

describe('wizard-form', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('flattens nested child containers depth-first', () => {
    const ids = flattenContainers(wizard.steps[0].children).map((container) => container.id);
    expect(ids).toEqual(['basic', 'tuning', 'extensions']);
  });

  it('builds a control per simple option and a form array per list option', () => {
    const form = buildForm(fb, wizardSections(wizard));

    expect(form.get(['page1', 'basic', 'name'])).toBeTruthy();
    expect(form.get(['page1', 'tuning', 'connections'])).toBeTruthy();
    expect(form.get(['page1', 'extensions', 'extensions'])).toBeInstanceOf(FormArray);
  });

  it('assembles the flattened result in the documented shape', () => {
    const form = buildForm(fb, wizardSections(wizard));
    form.get(['page1', 'basic', 'name'])!.setValue('db');
    form.get(['page1', 'basic', 'password'])!.setValue('secret');
    form.get(['page1', 'tuning', 'connections'])!.setValue('100');

    const list = form.get(['page1', 'extensions', 'extensions']) as FormArray;
    const item = buildListItemGroup(
      fb,
      wizard.steps[0].children[1].options[0] as never,
    ) as FormGroup;
    item.get('extension')!.setValue('pgcrypto');
    list.push(item);

    expect(formToJson(wizardSections(wizard), form)).toEqual({
      page1: {
        basic: {
          name: 'db',
          password: 'secret',
        },
        tuning: {
          connections: '100',
        },
        extensions: [{ extension: 'pgcrypto' }],
      },
    });
  });

  it('adds no nesting level for unnamed steps and containers', () => {
    const flat: ServiceFrontendConfigurationCreateWizard = {
      title: 'flat',
      steps: [
        {
          id: 'page1',
          children: [
            {
              id: 'layout',
              type: 'vertical',
              options: [{ attribute: 'name', type: 'text', required: false, readonly: false }],
              children: [],
            },
          ],
        },
      ],
    };

    const form = buildForm(fb, wizardSections(flat));
    form.get(['page1', 'layout', 'name'])!.setValue('db');

    expect(formToJson(wizardSections(flat), form)).toEqual({ name: 'db' });
  });
});

describe('custom options', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  const wizardWithCustomOption: ServiceFrontendConfigurationCreateWizard = {
    title: 'basics',
    steps: [
      {
        id: 'basics',
        children: [
          {
            id: 'basics',
            type: 'vertical',
            options: [
              { attribute: 'name', type: 'text', required: true, readonly: false },
              { attribute: 'custom', type: 'custom-widget', required: false, readonly: false },
            ],
            children: [],
          },
        ],
      },
    ],
  };

  it('round-trips a custom option value to the root', () => {
    const form = buildForm(fb, wizardSections(wizardWithCustomOption));
    const control = form.get(['basics', 'basics', 'custom'])!;

    // a custom option's control defaults to null; its registered control owns the value
    expect(control.value).toBeNull();

    form.get(['basics', 'basics', 'name'])!.setValue('db');
    control.setValue([{ key: 'value' }]);

    expect(formToJson(wizardSections(wizardWithCustomOption), form)).toEqual({
      name: 'db',
      custom: [{ key: 'value' }],
    });
  });

  it('omits an unset custom option from the assembled json instead of sending null', () => {
    const form = buildForm(fb, wizardSections(wizardWithCustomOption));
    form.get(['basics', 'basics', 'name'])!.setValue('db');

    // custom is left at its custom-control default (null); it must not appear in the payload
    expect(formToJson(wizardSections(wizardWithCustomOption), form)).toEqual({ name: 'db' });
  });
});

const editor: ServiceFrontendConfigurationEditor = {
  title: 'PostgreSQL',
  sections: [
    {
      id: 'general',
      attribute: 'general',
      type: 'vertical',
      options: [],
      children: [
        {
          id: 'basic',
          attribute: 'basic',
          type: 'vertical',
          options: [
            { attribute: 'name', type: 'text', required: false, readonly: false },
            { attribute: 'connections', type: 'number', required: false, readonly: false },
          ],
          children: [],
        },
        {
          id: 'extensions',
          type: 'vertical',
          options: [
            {
              attribute: 'extensions',
              type: 'list',
              options: [{ attribute: 'extension', type: 'text' }],
            } as never,
          ],
          children: [],
        },
      ],
    },
  ],
};

describe('editor-form', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('builds a group per tab keyed by tab attribute', () => {
    const form = buildForm(fb, editorSections(editor));

    expect(form.get(['general', 'basic', 'name'])).toBeTruthy();
    expect(form.get(['general', 'extensions', 'extensions'])).toBeInstanceOf(FormArray);
  });

  it('round-trips a stored configuration through populate and toJson', () => {
    const configuration = {
      general: {
        basic: {
          name: 'db',
          connections: '100',
        },
        extensions: [{ extension: 'pgcrypto' }],
      },
    };

    const form = buildForm(fb, editorSections(editor));
    populateForm(fb, editorSections(editor), form, configuration);

    expect(form.get(['general', 'basic', 'name'])!.value).toBe('db');
    expect((form.get(['general', 'extensions', 'extensions']) as FormArray).length).toBe(1);
    expect(formToJson(editorSections(editor), form)).toEqual(configuration);
  });
});

const choiceWizard: ServiceFrontendConfigurationCreateWizard = {
  title: 'choices',
  steps: [
    {
      id: 'step1',
      attribute: 'general',
      children: [
        {
          id: 'general',
          attribute: 'general',
          type: 'vertical',
          options: [
            {
              attribute: 'version',
              type: 'choice',
              display: 'dropdown',
              choices: [{ label: 'PostgreSQL 16', name: '16' }],
            },
            {
              attribute: 'libraries',
              type: 'choice',
              display: 'multi',
              choices: [
                { label: 'pg_stat_statements', name: 'pg_stat_statements' },
                { label: 'pgaudit', name: 'pgaudit' },
                { label: 'auto_explain', name: 'auto_explain' },
              ],
            },
            {
              attribute: 'labels',
              type: 'choice',
              display: 'tag',
              choices: [
                { label: 'production', name: 'production' },
                { label: 'staging', name: 'staging' },
              ],
            },
            {
              attribute: 'networkAccess',
              type: 'choice',
              display: 'card',
              choices: [
                { label: 'Mutual TLS', name: 'mtls' },
                { label: 'WireGuard', name: 'wireguard' },
              ],
            },
          ] as never,
          children: [],
        },
      ],
    },
  ],
};

describe('choice options', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('builds string controls for dropdown and card and array controls for multi and tag', () => {
    const form = buildForm(fb, wizardSections(choiceWizard));

    expect(form.get(['step1', 'general', 'version'])!.value).toBe('');
    expect(form.get(['step1', 'general', 'networkaccess'])!.value).toBe('');
    expect(form.get(['step1', 'general', 'libraries'])!.value).toEqual([]);
    expect(form.get(['step1', 'general', 'labels'])!.value).toEqual([]);
  });

  it('round-trips single- and multi-select choice values', () => {
    const configuration = {
      general: {
        general: {
          version: '16',
          libraries: ['pg_stat_statements', 'auto_explain'],
          labels: ['production'],
          networkAccess: 'mtls',
        },
      },
    };

    const form = buildForm(fb, wizardSections(choiceWizard));
    populateForm(fb, wizardSections(choiceWizard), form, configuration);

    expect(form.get(['step1', 'general', 'libraries'])!.value).toEqual([
      'pg_stat_statements',
      'auto_explain',
    ]);
    expect(form.get(['step1', 'general', 'networkaccess'])!.value).toBe('mtls');
    expect(formToJson(wizardSections(choiceWizard), form)).toEqual(configuration);
  });
});

const readonlyEditor: ServiceFrontendConfigurationEditor = {
  title: 'PostgreSQL',
  sections: [
    {
      id: 'general',
      type: 'vertical',
      options: [
        { attribute: 'name', type: 'text', required: false, readonly: true },
        {
          attribute: 'version',
          type: 'choice',
          display: 'dropdown',
          readonly: true,
          choices: [{ label: 'PostgreSQL 16', name: '16' }],
        },
      ] as never,
      children: [],
    },
  ],
};

describe('readonly options', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('builds disabled controls whose values still round-trip', () => {
    const sections = editorSections(readonlyEditor);
    const form = buildForm(fb, sections);

    const name = form.get(['general', 'general', 'name'])!;
    const version = form.get(['general', 'general', 'version'])!;
    expect(name.disabled).toBe(true);
    expect(version.disabled).toBe(true);

    populateForm(fb, sections, form, { name: 'db', version: '16' });
    expect(name.value).toBe('db');

    expect(formToJson(sections, form)).toEqual({ name: 'db', version: '16' });
  });

  // a FormArray is enabled as soon as one of its rows is, so populating a readonly key/value
  // or list option with stored rows would silently hand back an editable option
  it('keeps a readonly key/value and list option disabled once populated', () => {
    const editor: ServiceFrontendConfigurationEditor = {
      title: 'readonly rows',
      sections: [
        {
          id: 'general',
          type: 'vertical',
          options: [
            { attribute: 'labels', type: 'keyvalue', required: false, readonly: true },
            {
              attribute: 'ports',
              type: 'list',
              required: false,
              readonly: true,
              options: [{ attribute: 'port', type: 'number', required: true, readonly: false }],
            },
          ] as never,
          children: [],
        },
      ],
    };
    const sections = editorSections(editor);
    const form = buildForm(fb, sections);

    populateForm(fb, sections, form, { labels: { tier: 'db' }, ports: [{ port: 5432 }] });

    const labels = form.get(['general', 'general', 'labels']) as FormArray;
    const ports = form.get(['general', 'general', 'ports']) as FormArray;
    expect(labels.disabled).toBe(true);
    expect(labels.at(0).disabled).toBe(true);
    expect(ports.disabled).toBe(true);
    expect(ports.at(0).disabled).toBe(true);
    expect(formToJson(sections, form)).toEqual({ labels: { tier: 'db' }, ports: [{ port: 5432 }] });
  });
});

const keyValueWizard: ServiceFrontendConfigurationCreateWizard = {
  title: 'key/value',
  steps: [
    {
      id: 'step1',
      attribute: 'general',
      children: [
        {
          id: 'general',
          attribute: 'general',
          type: 'vertical',
          options: [
            {
              attribute: 'environment',
              type: 'keyvalue',
              keyLabel: 'Name',
              valueLabel: 'Value',
            } as never,
          ],
          children: [],
        },
      ],
    },
  ],
};

describe('key/value options', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('builds a form array for a key/value option', () => {
    const form = buildForm(fb, wizardSections(keyValueWizard));
    expect(form.get(['step1', 'general', 'environment'])).toBeInstanceOf(FormArray);
  });

  it('assembles the rows into a map and drops blank-key rows', () => {
    const form = buildForm(fb, wizardSections(keyValueWizard));
    const array = form.get(['step1', 'general', 'environment']) as FormArray;

    const foo = buildKeyValuePairGroup(fb);
    foo.get('key')!.setValue('FOO');
    foo.get('value')!.setValue('bar');
    array.push(foo);

    const blank = buildKeyValuePairGroup(fb);
    blank.get('key')!.setValue('  ');
    blank.get('value')!.setValue('ignored');
    array.push(blank);

    expect(formToJson(wizardSections(keyValueWizard), form)).toEqual({
      general: { general: { environment: { FOO: 'bar' } } },
    });
  });

  it('round-trips a stored map through populate and toJson', () => {
    const configuration = {
      general: { general: { environment: { FOO: 'bar', BAZ: 'qux' } } },
    };

    const form = buildForm(fb, wizardSections(keyValueWizard));
    populateForm(fb, wizardSections(keyValueWizard), form, configuration);

    expect((form.get(['step1', 'general', 'environment']) as FormArray).length).toBe(2);
    expect(formToJson(wizardSections(keyValueWizard), form)).toEqual(configuration);
  });
});

const typedKeyValueWizard: ServiceFrontendConfigurationCreateWizard = {
  title: 'typed key/value',
  steps: [
    {
      id: 'step1',
      attribute: 'general',
      children: [
        {
          id: 'general',
          attribute: 'general',
          type: 'vertical',
          options: [
            {
              attribute: 'settings',
              type: 'typedkeyvalue',
              keyLabel: 'Setting',
              valueLabel: 'Value',
              keys: [
                { attribute: 'debug', type: 'boolean' },
                { attribute: 'prefix', type: 'text' },
                {
                  attribute: 'logLevel',
                  type: 'choice',
                  display: 'dropdown',
                  choices: [
                    { label: 'Info', name: 'info' },
                    { label: 'Debug', name: 'debug' },
                  ],
                },
              ],
            } as never,
            { attribute: 'tls', type: 'boolean' } as never,
          ],
          children: [],
        },
      ],
    },
  ],
};

describe('typed key/value and boolean options', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('builds a form array for a typed key/value option and a false-defaulted boolean control', () => {
    const form = buildForm(fb, wizardSections(typedKeyValueWizard));
    expect(form.get(['step1', 'general', 'settings'])).toBeInstanceOf(FormArray);
    expect(form.get(['step1', 'general', 'tls'])!.value).toBe(false);
  });

  it('assembles typed values, drops blank-key rows and keeps a false boolean', () => {
    const form = buildForm(fb, wizardSections(typedKeyValueWizard));
    const array = form.get(['step1', 'general', 'settings']) as FormArray;

    const debug = buildTypedKeyValueRowGroup(fb);
    debug.get('key')!.setValue('debug');
    debug.get('value')!.setValue(true);
    array.push(debug);

    const logLevel = buildTypedKeyValueRowGroup(fb);
    logLevel.get('key')!.setValue('logLevel');
    logLevel.get('value')!.setValue('info');
    array.push(logLevel);

    const blank = buildTypedKeyValueRowGroup(fb);
    blank.get('value')!.setValue('ignored');
    array.push(blank);

    expect(formToJson(wizardSections(typedKeyValueWizard), form)).toEqual({
      general: {
        general: { settings: { debug: true, logLevel: 'info' }, tls: false },
      },
    });
  });

  it('round-trips typed values through populate and toJson without string coercion', () => {
    const configuration = {
      general: {
        general: { settings: { debug: false, prefix: 'app' }, tls: true },
      },
    };

    const form = buildForm(fb, wizardSections(typedKeyValueWizard));
    populateForm(fb, wizardSections(typedKeyValueWizard), form, configuration);

    const array = form.get(['step1', 'general', 'settings']) as FormArray;
    expect(array.length).toBe(2);
    expect(array.at(0).get('value')!.value).toBe(false);
    expect(formToJson(wizardSections(typedKeyValueWizard), form)).toEqual(configuration);
  });
});

const requiredWizard: ServiceFrontendConfigurationCreateWizard = {
  title: 'required',
  steps: [
    {
      id: 'step1',
      attribute: 'general',
      children: [
        {
          id: 'general',
          attribute: 'general',
          type: 'vertical',
          options: [
            { attribute: 'name', type: 'text', required: true, readonly: false },
            {
              attribute: 'libraries',
              type: 'choice',
              display: 'multi',
              required: true,
              choices: [{ label: 'pgaudit', name: 'pgaudit' }],
            },
          ] as never,
          children: [],
        },
      ],
    },
  ],
};

describe('required options', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('marks the step invalid until every required control holds a value', () => {
    const form = buildForm(fb, wizardSections(requiredWizard));
    const step = form.get('step1') as FormGroup;

    expect(step.invalid).toBe(true);

    form.get(['step1', 'general', 'name'])!.setValue('db');
    expect(step.invalid).toBe(true);

    form.get(['step1', 'general', 'libraries'])!.setValue(['pgaudit']);
    expect(step.valid).toBe(true);
  });

  it('does not validate options that are not required', () => {
    const form = buildForm(fb, wizardSections(choiceWizard));
    expect((form.get('step1') as FormGroup).valid).toBe(true);
  });
});

/**
 * A list whose items carry the option types whose empty value is an array. An item added
 * through the dialog and an item read back from the backend have to start the same way -
 * these controls hand their value to a multi-select, which cannot read a string.
 */
const arrayValuedSubOptions = [
  { attribute: 'name', type: 'text', required: false, readonly: false },
  { attribute: 'domains', type: 'entitylist', entity: 'domains', required: false },
  { attribute: 'links', type: 'servicelink', targetTypes: ['postgresql-standalone'] },
  {
    attribute: 'sizes',
    type: 'choice',
    display: 'multi',
    choices: [{ label: 'Small', name: 'small' }],
  },
  { attribute: 'enabled', type: 'boolean', required: false },
];

const listWithArrayValuedSubOptions = {
  attribute: 'targets',
  type: 'list',
  options: arrayValuedSubOptions,
} as never;

describe('buildListItemGroup', () => {
  it('starts an array-valued sub-option as an empty array, like a stored item does', () => {
    const fb = new FormBuilder();

    const item = buildListItemGroup(fb, listWithArrayValuedSubOptions);

    expect(item.get('domains')!.value).toEqual([]);
    expect(item.get('links')!.value).toEqual([]);
    expect(item.get('sizes')!.value).toEqual([]);
    expect(item.get('enabled')!.value).toBe(false);
    expect(item.get('name')!.value).toBe('');
  });

  // the same option at the top of a section and inside a list item are the same control,
  // so they cannot disagree about what "empty" is
  it('agrees with buildSectionGroup about every empty value', () => {
    const fb = new FormBuilder();
    const sections = editorSections({
      title: 'targets',
      sections: [
        {
          id: 'general',
          type: 'vertical',
          options: arrayValuedSubOptions,
          children: [],
        },
      ],
    } as never);
    const form = buildForm(fb, sections);
    const item = buildListItemGroup(fb, listWithArrayValuedSubOptions);

    for (const attribute of ['name', 'domains', 'links', 'sizes', 'enabled']) {
      expect(item.get(attribute)!.value).toEqual(
        form.get(['general', 'general', attribute])!.value,
      );
    }
  });
});
