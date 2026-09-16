import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, RouterOutlet } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { HelpContext } from '../../help/help-context';
import { type TabEntry, TabNav } from './tab-nav';

const TABS: readonly TabEntry[] = [
  {
    path: 'first',
    label: () => 'First',
    help: () => ({ summary: 'The first tab.' }),
  },
  {
    path: 'second',
    label: () => 'Second',
    help: () => ({ summary: 'The second tab.' }),
  },
];

@Component({
  imports: [TabNav, RouterOutlet],
  template: `
    <blcks-tab-nav [tabs]="tabs" />
    <router-outlet />
  `,
})
class Shell {
  readonly tabs = TABS;
}

@Component({ template: 'a tab' })
class Tab {}

describe('TabNav', () => {
  let harness: RouterTestingHarness;
  let context: HelpContext;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'things/:id',
            component: Shell,
            children: [
              { path: 'first', component: Tab },
              { path: 'second', component: Tab },
            ],
          },
          { path: 'elsewhere', component: Tab },
        ]),
      ],
    });
    context = TestBed.inject(HelpContext);
    harness = await RouterTestingHarness.create();
  });

  it('draws a link per tab and declares the active tab', async () => {
    await harness.navigateByUrl('/things/1/first');
    const links = [...harness.routeNativeElement!.querySelectorAll('a.nav-link')];
    expect(links.map((link) => link.textContent?.trim())).toEqual(['First', 'Second']);
    expect(links[0].classList).toContain('active');
    expect(context.tab()).toEqual({ label: 'First', help: { summary: 'The first tab.' } });
  });

  it('follows the tab the reader moves to', async () => {
    await harness.navigateByUrl('/things/1/first');
    await harness.navigateByUrl('/things/1/second');
    expect(context.tab()?.label).toBe('Second');
  });

  it('clears the tab when the view leaves', async () => {
    await harness.navigateByUrl('/things/1/first');
    await harness.navigateByUrl('/elsewhere');
    expect(context.tab()).toBeNull();
  });
});
