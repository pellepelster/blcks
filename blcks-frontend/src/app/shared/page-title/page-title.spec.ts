import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter, Router, TitleStrategy } from '@angular/router';

import { Translations } from '../../i18n';
import { pageTitle, PageTitleStrategy, usePageTitle } from './page-title';

@Component({ template: '' })
class Plain {}

@Component({ template: '' })
class Entity {
  constructor() {
    usePageTitle(() => 'Server web-1');
  }
}

describe('page title', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        { provide: TitleStrategy, useClass: PageTitleStrategy },
        provideRouter([
          { path: '', component: Plain },
          { path: 'cli', component: Plain, data: pageTitle((t) => t.messages().cli.title) },
          {
            path: 'servers',
            component: Plain,
            data: pageTitle((t) => t.messages().servers.list.title),
          },
          {
            path: 'servers/:id',
            component: Entity,
            data: pageTitle((t) => t.messages().servers.list.title),
          },
        ]),
      ],
    });
  });

  async function visit(url: string): Promise<string> {
    await TestBed.inject(Router).navigateByUrl(url);
    TestBed.tick();
    return TestBed.inject(Title).getTitle();
  }

  it('names the product alone where a route names no page', async () => {
    expect(await visit('/')).toBe('Solidblocks');
  });

  it('names the page of the route, then the product', async () => {
    expect(await visit('/cli')).toBe('CLI - Solidblocks');
  });

  it('names the entity a view shows, and drops it when the view closes', async () => {
    const fixture = TestBed.createComponent(Entity);
    TestBed.tick();
    expect(TestBed.inject(Title).getTitle()).toBe('Server web-1 - Solidblocks');

    fixture.destroy();
    expect(await visit('/cli')).toBe('CLI - Solidblocks');
  });

  it('follows the locale without a navigation', async () => {
    await TestBed.inject(Translations).setLocale('en');
    expect(await visit('/servers')).toBe('Servers - Solidblocks');

    await TestBed.inject(Translations).setLocale('de');
    TestBed.tick();
    expect(TestBed.inject(Title).getTitle()).toBe('Server - Solidblocks');
  });
});
