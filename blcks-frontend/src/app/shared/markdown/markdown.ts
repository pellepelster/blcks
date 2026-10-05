import { HttpClient } from '@angular/common/http';
import { inject, Injectable, PendingTasks } from '@angular/core';
import type { Marked, Tokens } from 'marked';
import { catchError, defer, finalize, type Observable, switchMap } from 'rxjs';

import { environment } from '../../../environments/environment';
import { DEFAULT_LOCALE, type Locale } from '../../i18n';

export interface MarkdownDocument {
  readonly title: string;
  readonly html: string;
}

export function markdownUrl(name: string, locale: string): string {
  return `/content/${name}.${locale}.md`;
}

function escapeAttribute(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');
}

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
            const path = href.replace(/^[a-z]+:\/\/[^/]*/i, '').split(/[?#]/)[0];
            const download = /\/[^/]*\.[a-z0-9]+$/i.test(path) ? ' download' : '';
            return `<a href="${escapeAttribute(href)}"${titleAttribute}${newTab}${download}>${text}</a>`;
          },
        },
      }),
  );
  return parser;
}

export function fillPlaceholders(source: string): string {
  return source.replaceAll('{{downloadBaseUrl}}', environment.cliDownloadBaseUrl);
}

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

export async function renderMarkdownHtml(source: string): Promise<string> {
  const markdown = await loadParser();
  return markdown.parse(source) as string;
}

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
