import { HttpClient } from '@angular/common/http';
import { inject, Injectable, PendingTasks } from '@angular/core';
import type { Marked, Tokens } from 'marked';
import { catchError, defer, finalize, type Observable, switchMap } from 'rxjs';

import { environment } from '../../../environments/environment';
import { DEFAULT_LOCALE, type Locale } from '../../i18n';

/** A markdown file, split into its title and its body as HTML. */
export interface MarkdownDocument {
  /** The text of the first level-1 heading, or empty when the file has none. */
  readonly title: string;
  /** The rest of the file as HTML. Bind it with `[innerHTML]`, which sanitizes it. */
  readonly html: string;
}

/**
 * Where the file [name] is served for [locale]: `public/content/<name>.<locale>.md`. Under
 * `content/`, because a folder named like a route (`/tutorial`) would hide the route on a reload.
 */
export function markdownUrl(name: string, locale: string): string {
  return `/content/${name}.${locale}.md`;
}

function escapeAttribute(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');
}

/**
 * GitHub flavored markdown. An external link opens in a new tab, so the reader keeps the console; a
 * link into the console (`/cli`) stays in the tab; a link to a file gets `download`.
 *
 * Loaded on first use rather than imported, so `marked` stays out of the initial bundle.
 */
let parser: Promise<Marked> | undefined;

function loadParser(): Promise<Marked> {
  parser ??= import('marked').then(
    ({ Marked }) =>
      new Marked({
        gfm: true,
        async: false,
        renderer: {
          link({ href, title, tokens }: Tokens.Link): string {
            const text = this.parser.parseInline(tokens);
            const titleAttribute = title ? ` title="${escapeAttribute(title)}"` : '';
            const newTab = /^https?:\/\//i.test(href) ? ' target="_blank" rel="noopener"' : '';
            // a link to a file (`.zip`) downloads it, and the view does not route it
            const path = href.replace(/^[a-z]+:\/\/[^/]*/i, '').split(/[?#]/)[0];
            const download = /\/[^/]*\.[a-z0-9]+$/i.test(path) ? ' download' : '';
            return `<a href="${escapeAttribute(href)}"${titleAttribute}${newTab}${download}>${text}</a>`;
          },
        },
      }),
  );
  return parser;
}

/**
 * Placeholders a file can use for values that differ per deployment of the console. `{{downloadBaseUrl}}`
 * is the static host the CLI binaries and the example archive are served from.
 */
export function fillPlaceholders(source: string): string {
  return source.replaceAll('{{downloadBaseUrl}}', environment.cliDownloadBaseUrl);
}

/**
 * Renders markdown. The first `# heading` becomes the title and is taken out of the body, so each
 * locale's file also carries its title.
 */
export async function renderMarkdown(source: string): Promise<MarkdownDocument> {
  const markdown = await loadParser();
  const tokens = markdown.lexer(source);
  const index = tokens.findIndex((token) => token.type === 'heading' && token.depth === 1);
  const title = index >= 0 ? (tokens[index] as Tokens.Heading).text : '';
  if (index >= 0) {
    tokens.splice(index, 1);
  }
  return { title, html: markdown.parser(tokens) };
}

/** Renders markdown as it stands, a leading `# heading` included; for text that has no title. */
export async function renderMarkdownHtml(source: string): Promise<string> {
  const markdown = await loadParser();
  return markdown.parse(source) as string;
}

/**
 * Reads the markdown files under `public/content/`, one per locale, with {@link fillPlaceholders} applied. A
 * locale without a file falls back to English; when that fails too, the observable errors.
 */
@Injectable({ providedIn: 'root' })
export class MarkdownDocuments {
  private readonly http = inject(HttpClient);
  private readonly pendingTasks = inject(PendingTasks);

  load(name: string, locale: Locale): Observable<MarkdownDocument> {
    const english = this.fetch(name, DEFAULT_LOCALE);
    const source =
      locale === DEFAULT_LOCALE
        ? english
        : this.fetch(name, locale).pipe(catchError(() => english));
    // A pending task until the text is rendered, because the render is a promise the
    // HTTP client does not track: without it the app reads as stable before the text is there.
    return defer(() => {
      const done = this.pendingTasks.add();
      return source.pipe(
        switchMap((markdown) => renderMarkdown(fillPlaceholders(markdown))),
        finalize(done),
      );
    });
  }

  private fetch(name: string, locale: Locale): Observable<string> {
    return this.http.get(markdownUrl(name, locale), { responseType: 'text' });
  }
}
