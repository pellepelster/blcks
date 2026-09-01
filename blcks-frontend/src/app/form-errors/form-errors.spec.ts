import { HttpErrorResponse } from '@angular/common/http';

import { GENERAL_ERROR_CODE, toErrorMessages } from './form-errors';

describe('toErrorMessages', () => {
  it('passes the backend errors through', () => {
    const errors = [{ code: 'required', field: 'name', message: 'name is required' }];
    const response = new HttpErrorResponse({ status: 400, error: { errors } });

    expect(toErrorMessages(response, 'save failed')).toEqual(errors);
  });

  // the field controls filter by `error.field.startsWith(...)`, so a fallback without a field
  // would throw during change detection instead of showing the message
  it('makes up a general error with the full wire shape when the body carries none', () => {
    const response = new HttpErrorResponse({ status: 500, error: 'Internal Server Error' });

    expect(toErrorMessages(response, 'save failed')).toEqual([
      { code: GENERAL_ERROR_CODE, field: '', message: 'save failed' },
    ]);
  });

  it('makes up a general error when the request never reached the server', () => {
    const response = new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') });

    expect(toErrorMessages(response, 'save failed')[0].field).toBe('');
  });
});
