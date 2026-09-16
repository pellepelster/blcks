import { HttpHeaders, HttpResponse } from '@angular/common/http';

import { fileNameFrom, saveBlob } from './download';

describe('fileNameFrom', () => {
  it('reads a quoted file name', () => {
    expect(fileNameFrom('attachment; filename="takeout-blog-abc123.zip"', 'fallback.zip')).toBe(
      'takeout-blog-abc123.zip',
    );
  });

  it('reads an unquoted file name', () => {
    expect(fileNameFrom('attachment; filename=takeout.zip', 'fallback.zip')).toBe('takeout.zip');
  });

  it('prefers the encoded file name over the plain one', () => {
    expect(
      fileNameFrom(
        'attachment; filename="takeout-gro-e.zip"; filename*=UTF-8\'\'takeout-gr%C3%B6%C3%9Fe.zip',
        'fallback.zip',
      ),
    ).toBe('takeout-größe.zip');
  });

  it('reads the whole uploaded name when it tries to smuggle in a second filename', () => {
    // as the controller encodes the upload name `a.txt"; filename*=UTF-8''evil.exe`
    expect(
      fileNameFrom(
        'attachment; filename="=?UTF-8?Q?a.txt=22;_filename*=3DUTF-8\'\'evil.exe?="; ' +
          "filename*=UTF-8''a.txt%22%3B%20filename%2A%3DUTF-8%27%27evil.exe",
        'fallback.zip',
      ),
    ).toBe("a.txt\"; filename*=UTF-8''evil.exe");
  });

  it('falls back when the header is missing or names nothing', () => {
    expect(fileNameFrom(null, 'fallback.zip')).toBe('fallback.zip');
    expect(fileNameFrom('attachment', 'fallback.zip')).toBe('fallback.zip');
  });
});

describe('saveBlob', () => {
  it('offers the body under the name the response asks for', () => {
    vi.useFakeTimers();
    const createObjectURL = vi.fn().mockReturnValue('blob:url');
    const revokeObjectURL = vi.fn();
    vi.stubGlobal('URL', { ...URL, createObjectURL, revokeObjectURL });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});

    const body = new Blob(['zip']);
    saveBlob(
      new HttpResponse({
        body,
        headers: new HttpHeaders({ 'Content-Disposition': 'attachment; filename="takeout.zip"' }),
      }),
      'fallback.zip',
    );

    expect(createObjectURL).toHaveBeenCalledWith(body);
    expect(click).toHaveBeenCalled();
    expect(document.querySelector('a[download]')).toBeNull();

    // released only once the browser has had the click: revoking in the same task
    // aborts a download that starts asynchronously
    expect(revokeObjectURL).not.toHaveBeenCalled();
    vi.runAllTimers();
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:url');

    click.mockRestore();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it('does nothing when the response has no body', () => {
    const createObjectURL = vi.fn();
    vi.stubGlobal('URL', { ...URL, createObjectURL });

    saveBlob(new HttpResponse<Blob>({ body: null }), 'fallback.zip');

    expect(createObjectURL).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
  });
});
