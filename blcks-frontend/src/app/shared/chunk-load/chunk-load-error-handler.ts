import { ErrorHandler, Injectable } from '@angular/core';

/** When the last reload for a chunk-load error happened, so a second one soon after is not repeated. */
export const CHUNK_RELOAD_KEY = 'blcks.chunkReload';

/** A chunk that still fails this soon after a reload is not a new deployment; reloading again would loop. */
const RELOAD_WINDOW_MS = 30_000;

/** What the browsers say when a lazy chunk cannot be loaded: Chromium, WebKit, Firefox, webpack. */
const CHUNK_LOAD_MESSAGE =
  /Failed to fetch dynamically imported module|Importing a module script failed|error loading dynamically imported module|ChunkLoadError/i;

/** Whether [error] is a lazy chunk that did not load; a promise rejection carries it in `rejection`. */
export function isChunkLoadError(error: unknown): boolean {
  const candidates = [error, (error as { rejection?: unknown } | null)?.rejection];
  return candidates.some((candidate) => {
    const message = (candidate as { message?: unknown } | null)?.message;
    return typeof message === 'string' && CHUNK_LOAD_MESSAGE.test(message);
  });
}

/**
 * Reloads the page once when a lazy chunk does not load. The usual cause is a new deployment while
 * the console was open: the chunk names are hashed, so the old names are gone, and only a reload
 * picks up the new ones. Without it, the view the reader opened stays empty.
 *
 * A second chunk-load error within {@link RELOAD_WINDOW_MS} goes to the default handler: then the
 * chunk is really missing, or the network is down, and reloading again would loop.
 */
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
      // Without session storage there is no loop guard, so do not reload at all.
      return false;
    }
    this.reload();
    return true;
  }

  /** The reload itself; a test replaces it. */
  protected reload(): void {
    location.reload();
  }
}
