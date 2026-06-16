import { FormArray, FormBuilder, FormGroup } from '@angular/forms';

import { ServiceConfigurationCreateWizard, ServiceConfigurationEditor } from '../../api';
import {
  buildForm,
  buildListItemGroup,
  editorSections,
  flattenContainers,
  formToJson,
  populateForm,
  wizardSections,
} from './wizard-form';

const wizard: ServiceConfigurationCreateWizard = {
  title: 'PostgreSQL',
  steps: [
    {
      id: 'page1',
      name: 'page1',
      options: [
        {
          id: 'basic',
          name: 'basic',
          type: 'vertical',
          options: [
            { id: 'name', name: 'name', type: 'text' },
            { id: 'password', name: 'password', type: 'secret' },
          ],
          children: [
            {
              id: 'tuning',
              name: 'tuning',
              type: 'horizontal',
              options: [{ id: 'connections', name: 'connections', type: 'number' }],
              children: [],
            },
          ],
        },
        {
          id: 'extensions',
          type: 'vertical',
          options: [
            {
              id: 'extensions',
              name: 'extensions',
              type: 'list',
              options: [{ id: 'extension', name: 'extension', type: 'text' }],
            } as never,
          ],
          children: [],
        },
      ],
    },
  ],
};

describe('wizard-form', () => {
  let fb: FormBuilder;

  beforeEach(() => {
    fb = new FormBuilder();
  });

  it('flattens nested child containers depth-first', () => {
    const ids = flattenContainers(wizard.steps[0].options).map((container) => container.id);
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
      wizard.steps[0].options[1].options[0] as never,
    ) as FormGroup;
    item.get('extension')!.setValue('pgcrypto');
    list.push(item);

    expect(formToJson(wizardSections(wizard), form)).toEqual({
      page1: {
        basic: {
          name: { value: 'db' },
          password: { value: 'secret' },
        },
        tuning: {
          connections: { value: '100' },
        },
        extensions: { value: [{ extension: { value: 'pgcrypto' } }] },
      },
    });
  });

  it('adds no nesting level for unnamed steps and containers', () => {
    const flat: ServiceConfigurationCreateWizard = {
      title: 'flat',
      steps: [
        {
          id: 'page1',
          options: [
            {
              id: 'layout',
              type: 'vertical',
              options: [{ id: 'name', name: 'name', type: 'text' }],
              children: [],
            },
          ],
        },
      ],
    };

    const form = buildForm(fb, wizardSections(flat));
    form.get(['page1', 'layout', 'name'])!.setValue('db');

    expect(formToJson(wizardSections(flat), form)).toEqual({ name: { value: 'db' } });
  });
});

const editor: ServiceConfigurationEditor = {
  title: 'PostgreSQL',
  tabs: [
    {
      id: 'general',
      name: 'general',
      children: [
        {
          id: 'basic',
          name: 'basic',
          type: 'vertical',
          options: [
            { id: 'name', name: 'name', type: 'text' },
            { id: 'connections', name: 'connections', type: 'number' },
          ],
          children: [],
        },
        {
          id: 'extensions',
          type: 'vertical',
          options: [
            {
              id: 'extensions',
              name: 'extensions',
              type: 'list',
              options: [{ id: 'extension', name: 'extension', type: 'text' }],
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

  it('builds a group per tab keyed by tab name', () => {
    const form = buildForm(fb, editorSections(editor));

    expect(form.get(['general', 'basic', 'name'])).toBeTruthy();
    expect(form.get(['general', 'extensions', 'extensions'])).toBeInstanceOf(FormArray);
  });

  it('round-trips a stored configuration through populate and toJson', () => {
    const configuration = {
      general: {
        basic: {
          name: { value: 'db' },
          connections: { value: '100' },
        },
        extensions: { value: [{ extension: { value: 'pgcrypto' } }] },
      },
    };

    const form = buildForm(fb, editorSections(editor));
    populateForm(fb, editorSections(editor), form, configuration);

    expect(form.get(['general', 'basic', 'name'])!.value).toBe('db');
    expect((form.get(['general', 'extensions', 'extensions']) as FormArray).length).toBe(1);
    expect(formToJson(editorSections(editor), form)).toEqual(configuration);
  });
});
