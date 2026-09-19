import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { PostgresqlStandaloneEditor } from './postgresql-standalone-editor';

// the editor definition the backend serves for the type: the readonly name and version, the
// lists that say what the instance holds, and the window its backups reach back over
const POSTGRESQL_CONFIG = {
  type: 'postgresql-standalone',
  create: { title: 'PostgreSQL', steps: [] },
  editor: {
    title: 'PostgreSQL',
    sections: [
      {
        id: 'general',
        type: 'vertical',
        title: 'General',
        options: [
          { type: 'text', attribute: 'name', readonly: true, title: 'Name' },
          {
            type: 'choice',
            attribute: 'version',
            display: 'dropdown',
            readonly: true,
            title: 'Version',
            choices: [{ label: 'PostgreSQL 18', name: '18' }],
          },
        ],
      },
      {
        id: 'contents',
        type: 'vertical',
        title: 'Databases',
        options: [
          {
            attribute: 'databases',
            options: [
              {
                attribute: 'name',
                required: true,
                title: 'Name',
                validators: [
                  { type: 'required' },
                  { pattern: '[a-z][a-z0-9_-]{0,62}', message: 'bad name', type: 'regex' },
                ],
                type: 'text',
              },
            ],
            lists: [
              {
                attribute: 'users',
                options: [
                  {
                    attribute: 'name',
                    required: true,
                    title: 'Name',
                    validators: [
                      { type: 'required' },
                      { pattern: '[a-z][a-z0-9_-]{0,62}', message: 'bad name', type: 'regex' },
                    ],
                    type: 'text',
                  },
                  { attribute: 'admin', required: false, title: 'Admin', type: 'boolean' },
                  { attribute: 'read', required: false, title: 'Read', type: 'boolean' },
                  { attribute: 'write', required: false, title: 'Write', type: 'boolean' },
                ],
                lists: [],
                required: false,
                title: 'Users',
                summary: '{name}',
                type: 'list',
              },
            ],
            required: false,
            title: 'Databases',
            summary: '{name}',
            type: 'list',
          },
        ],
      },
      {
        id: 'backups',
        type: 'vertical',
        title: 'Backups',
        options: [
          {
            type: 'number',
            attribute: 'backupRetentionDays',
            required: true,
            title: 'Recovery window (days)',
            validators: [{ type: 'required' }, { type: 'range', min: 7, max: 30 }],
          },
        ],
      },
    ],
  },
};

describe('PostgresqlStandaloneEditor', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PostgresqlStandaloneEditor],
      providers: [
        provideRouter([{ path: 'home', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(
    databases: {
      name: string;
      users?: { name: string; admin: boolean; read: boolean; write: boolean }[];
    }[],
    backupRetentionDays = 7,
  ) {
    const fixture = TestBed.createComponent(PostgresqlStandaloneEditor);
    fixture.detectChanges();
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/postgresql-standalone/1'),
      )
      .flush({
        id: '1',
        name: 'shop',
        type: 'postgresql-standalone',
        version: 18,
        backupRetentionDays,
        databases: databases.map((database) => ({
          ...database,
          owner: database.name,
          password: 'p',
          users: (database.users ?? []).map((user) => ({ ...user, password: 'p' })),
        })),
      });
    httpTesting
      .expectOne(
        (req) => req.method === 'GET' && req.url.endsWith('/services/wizard/configuration'),
      )
      .flush([POSTGRESQL_CONFIG]);
    fixture.detectChanges();
    return fixture;
  }

  it('shows the version the instance runs, which the response reports as a number', () => {
    const el = render([]).nativeElement as HTMLElement;

    const version = el.querySelector('select') as HTMLSelectElement;
    expect(version.selectedOptions[0]?.textContent?.trim()).toBe('PostgreSQL 18');
  });

  // the field names an item of a list, so no control renders it; the alert is where it lands
  it('shows an error naming a field inside a list', () => {
    const fixture = render([{ name: 'orders' }]);
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();
    httpTesting
      .expectOne(
        (req) => req.method === 'PUT' && req.url.endsWith('/services/postgresql-standalone/1'),
      )
      .flush(
        {
          errors: [
            {
              code: 'PATTERN',
              field: 'databases[0].name',
              message: "item 1 of 'databases': a database name starts with a lowercase letter",
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    const alert = el.querySelector('.alert-danger');
    expect(alert?.textContent).toContain('a database name starts with a lowercase letter');
    // and not against the service's own readonly name field, which carries the same attribute
    expect(el.querySelectorAll('.invalid-feedback')).toHaveLength(0);
  });

  it('shows an error naming a whole list', () => {
    const fixture = render([{ name: 'orders' }]);
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();
    httpTesting
      .expectOne(
        (req) => req.method === 'PUT' && req.url.endsWith('/services/postgresql-standalone/1'),
      )
      .flush(
        {
          errors: [
            {
              code: 'INVALID_VALUE',
              field: 'users',
              message:
                "user 'reporting' names database 'invoices', which this instance does not hold",
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(el.querySelector('.alert-danger')?.textContent).toContain('does not hold');
  });

  it('shows the databases the instance holds', () => {
    const el = render([{ name: 'orders' }]).nativeElement as HTMLElement;

    expect(el.textContent).toContain('orders');
  });

  // the option is named after the response field it is filled from; a name the response does not
  // carry would render empty, and the required control would leave the whole editor unsaveable
  it('shows the recovery window the service stores', () => {
    const el = render([], 14).nativeElement as HTMLElement;

    const window = el.querySelector('input[type="number"]') as HTMLInputElement;
    expect(window.value).toBe('14');
    expect((el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).disabled).toBe(
      false,
    );
  });

  it('posts the recovery window it was given, and a changed one after it is typed', () => {
    const fixture = render([]);
    const el = fixture.nativeElement as HTMLElement;

    const window = el.querySelector('input[type="number"]') as HTMLInputElement;
    window.value = '21';
    window.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/services/postgresql-standalone/1'),
    );
    // a number, not the text the input holds: the endpoint takes it as one
    expect((put.request.body as { backupRetentionDays: number }).backupRetentionDays).toBe(21);
  });

  it('shows a user inside the card of the database it may reach', () => {
    const fixture = render([
      { name: 'orders', users: [{ name: 'reporting', admin: false, read: true, write: false }] },
    ]);
    const el = fixture.nativeElement as HTMLElement;

    // the user is nested in the database's card, not listed beside it
    const card = el.querySelector('.card') as HTMLElement;
    expect(card.textContent).toContain('orders');
    expect(card.textContent).toContain('reporting');
  });

  it('adds a database through the dialog and posts it with an empty user list', () => {
    const fixture = render([{ name: 'orders' }]);
    const el = fixture.nativeElement as HTMLElement;

    // the databases list's own Add stands under its cards, so it is the last one
    const adds = el.querySelectorAll<HTMLButtonElement>('.btn-outline-primary');
    adds[adds.length - 1].click();
    fixture.detectChanges();
    // the dialog asks for the database's own fields only, so there is one input and no
    // second dialog stacked on this one
    expect(el.querySelectorAll('.modal input')).toHaveLength(1);
    const name = el.querySelector('.modal input') as HTMLInputElement;
    name.value = 'invoices';
    name.dispatchEvent(new Event('input'));
    (el.querySelector('.modal-footer .btn-primary') as HTMLButtonElement).click();
    fixture.detectChanges();

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/services/postgresql-standalone/1'),
    );
    expect(put.request.body).toEqual({
      databases: [
        { name: 'orders', users: [] },
        { name: 'invoices', users: [] },
      ],
      backupRetentionDays: 7,
    });
  });

  it('posts the users a database card carries', () => {
    const fixture = render([
      { name: 'orders', users: [{ name: 'reporting', admin: false, read: true, write: false }] },
      { name: 'invoices', users: [] },
    ]);
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/services/postgresql-standalone/1'),
    );
    expect(put.request.body).toEqual({
      databases: [
        {
          name: 'orders',
          users: [{ name: 'reporting', admin: false, read: true, write: false }],
        },
        { name: 'invoices', users: [] },
      ],
      backupRetentionDays: 7,
    });
  });

  it('adds a user to one database without touching the other', () => {
    const fixture = render([{ name: 'orders' }, { name: 'invoices' }]);
    const el = fixture.nativeElement as HTMLElement;

    // Add buttons in document order: one under the users of each database card, then the
    // databases list's own under the cards
    const adds = el.querySelectorAll('.btn-outline-primary');
    expect(adds).toHaveLength(3);
    (adds[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    const name = el.querySelector('.modal input') as HTMLInputElement;
    name.value = 'reporting';
    name.dispatchEvent(new Event('input'));
    (el.querySelector('.modal-footer .btn-primary') as HTMLButtonElement).click();
    fixture.detectChanges();

    (el.querySelector('.card-footer .btn-primary') as HTMLButtonElement).click();

    const put = httpTesting.expectOne(
      (req) => req.method === 'PUT' && req.url.endsWith('/services/postgresql-standalone/1'),
    );
    expect(put.request.body).toEqual({
      databases: [
        {
          name: 'orders',
          users: [{ name: 'reporting', admin: false, read: false, write: false }],
        },
        { name: 'invoices', users: [] },
      ],
      backupRetentionDays: 7,
    });
  });
});
