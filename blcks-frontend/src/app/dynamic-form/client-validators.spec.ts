import { FormControl } from '@angular/forms';

import { clientValidator } from './client-validators';
import { ConfigurationOptionValidatorsInner } from '../api';

function errorsFor(validator: ConfigurationOptionValidatorsInner, value: unknown) {
  const fn = clientValidator(validator)!;
  return new FormControl(value, fn).errors;
}

describe('clientValidator', () => {
  it('length flags too-short and too-long, and passes within bounds', () => {
    const validator = { type: 'length', min: 3, max: 5 } as ConfigurationOptionValidatorsInner;
    expect(errorsFor(validator, 'ab')?.['length']).toEqual({ key: 'tooShort', params: { min: 3 } });
    expect(errorsFor(validator, 'abcdef')?.['length']).toEqual({
      key: 'tooLong',
      params: { max: 5 },
    });
    expect(errorsFor(validator, 'abc')).toBeNull();
  });

  it('length leaves an empty value to the required validator', () => {
    const validator = { type: 'length', min: 3 } as ConfigurationOptionValidatorsInner;
    expect(errorsFor(validator, '')).toBeNull();
  });

  it('regex requires a full match and reports its custom message', () => {
    const validator = {
      type: 'regex',
      pattern: '[a-z]+',
      message: 'letters only',
    } as ConfigurationOptionValidatorsInner;
    expect(errorsFor(validator, 'abc')).toBeNull();
    expect(errorsFor(validator, 'ab1')?.['regex'].message).toBe('letters only');
  });

  it('range bounds a numeric string value', () => {
    const validator = { type: 'range', min: 1, max: 100 } as ConfigurationOptionValidatorsInner;
    expect(errorsFor(validator, '0')?.['range']).toEqual({ key: 'tooSmall', params: { min: 1 } });
    expect(errorsFor(validator, '101')?.['range']).toEqual({
      key: 'tooLarge',
      params: { max: 100 },
    });
    expect(errorsFor(validator, '50')).toBeNull();
  });
});
