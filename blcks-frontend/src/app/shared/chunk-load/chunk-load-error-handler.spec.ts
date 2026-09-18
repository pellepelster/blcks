import { vi } from 'vitest';

import {
  CHUNK_RELOAD_KEY,
  ChunkLoadErrorHandler,
  isChunkLoadError,
} from './chunk-load-error-handler';

class TestHandler extends ChunkLoadErrorHandler {
  reloads = 0;
  protected override reload(): void {
    this.reloads++;
  }
}

describe('isChunkLoadError', () => {
  it('knows the messages of the browsers', () => {
    for (const message of [
      'Failed to fetch dynamically imported module: http://x/chunk-A.js',
      'Importing a module script failed.',
      'error loading dynamically imported module',
    ]) {
      expect(isChunkLoadError(new TypeError(message))).toBe(true);
    }
  });

  it('reads a promise rejection', () => {
    expect(
      isChunkLoadError({ rejection: new TypeError('Importing a module script failed.') }),
    ).toBe(true);
  });

  it('leaves other errors alone', () => {
    expect(isChunkLoadError(new Error('boom'))).toBe(false);
    expect(isChunkLoadError(null)).toBe(false);
  });
});

describe('ChunkLoadErrorHandler', () => {
  const chunkError = new TypeError('Failed to fetch dynamically imported module: /chunk-A.js');

  beforeEach(() => sessionStorage.removeItem(CHUNK_RELOAD_KEY));

  it('reloads on a chunk-load error', () => {
    const handler = new TestHandler();
    handler.handleError(chunkError);
    expect(handler.reloads).toBe(1);
  });

  it('does not reload again soon after, so a missing chunk cannot loop', () => {
    const logged = vi.spyOn(console, 'error').mockImplementation(() => {});
    const handler = new TestHandler();

    handler.handleError(chunkError);
    handler.handleError(chunkError);

    expect(handler.reloads).toBe(1);
    expect(logged).toHaveBeenCalled();
    logged.mockRestore();
  });

  it('hands other errors to the default handler', () => {
    const logged = vi.spyOn(console, 'error').mockImplementation(() => {});
    const handler = new TestHandler();

    handler.handleError(new Error('boom'));

    expect(handler.reloads).toBe(0);
    expect(logged).toHaveBeenCalled();
    logged.mockRestore();
  });
});
