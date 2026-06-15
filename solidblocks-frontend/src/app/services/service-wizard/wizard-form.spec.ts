import { FormArray, FormBuilder, FormGroup } from '@angular/forms';

import { ServiceConfigurationCreateWizard } from '../../api';
import {
  buildListItemGroup,
  buildWizardForm,
  flattenContainers,
  wizardFormToJson,
} from './wizard-form';

const wizard: ServiceConfigurationCreateWizard = {
  title: 'PostgreSQL',
  steps: [
    {
      name: 'page1',
      options: [
        {
          name: 'basic',
          type: 'vertical',
          options: [
            { name: 'name', type: 'text' },
            { name: 'password', type: 'secret' },
          ],
          children: [
            {
              name: 'tuning',
              type: 'horizontal',
              options: [{ name: 'connections', type: 'number' }],
              children: [],
            },
          ],
        },
        {
          name: 'extensions',
          type: 'vertical',
          options: [
            {
              name: 'extensions',
              type: 'list',
              options: [{ name: 'extension', type: 'text' }],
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
    const names = flattenContainers(wizard.steps[0].options).map((container) => container.name);
    expect(names).toEqual(['basic', 'tuning', 'extensions']);
  });

  it('builds a control per simple option and a form array per list option', () => {
    const form = buildWizardForm(fb, wizard);

    expect(form.get(['page1', 'basic', 'name'])).toBeTruthy();
    expect(form.get(['page1', 'tuning', 'connections'])).toBeTruthy();
    expect(form.get(['page1', 'extensions', 'extensions'])).toBeInstanceOf(FormArray);
  });

  it('assembles the flattened result in the documented shape', () => {
    const form = buildWizardForm(fb, wizard);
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

    expect(wizardFormToJson(wizard, form)).toEqual({
      page1: {
        basic: {
          name: { value: 'db' },
          password: { value: 'secret' },
        },
        tuning: {
          connections: { value: '100' },
        },
        extensions: {
          extensions: { value: [{ extension: { value: 'pgcrypto' } }] },
        },
      },
    });
  });
});
