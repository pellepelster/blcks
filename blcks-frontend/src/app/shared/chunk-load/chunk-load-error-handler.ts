import { ErrorHandler, Injectable } from '@angular/core';

export const CHUNK_RELOAD_KEY = 'blcks.chunkReload';

const RELOAD_WINDOW_MS = 30_000;

const CHUNK_LOAD_MESSAGE =
  /Failed to fetch dynamically imported module|Importing a module script failed|error loading dynamically imported module|ChunkLoadError/i;

export function isChunkLoadError(error: unknown): boolean {
  const candidates = [error, (error as { rejection?: unknown } | null)?.rejection];
  return candidates.some((candidate) => {
    const message = (candidate as { message?: unknown } | null)?.message;
    return typeof message === 'string' && CHUNK_LOAD_MESSAGE.test(message);
  });
}

@Injectable()
export class ChunkLoadErrorHandler implements ErrorHandler {
  private readonly fallback = new ErrorHandler();

  handleError(error: unknown): void {
    if (isChunkLoadError(error) && this.reloadOnce()) {
      return;
    }
    this.fallback.handleError(error);
  }

  private reloadOnce(): boolean {
    try {
      const last = Number(sessionStorage.getItem(CHUNK_RELOAD_KEY)) || 0;
      if (Date.now() - last < RELOAD_WINDOW_MS) {
        return false;
      }
      sessionStorage.setItem(CHUNK_RELOAD_KEY, String(Date.now()));
    } catch {
      return false;
    }
    this.reload();
    return true;
  }

  protected reload(): void {
    location.reload();
  }
}
