import { TestBed } from '@angular/core/testing';

import { Paginator } from './paginator';

describe('Paginator', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Paginator],
    }).compileComponents();
  });

  function createPaginator(page: number, pageSize: number, total: number) {
    const fixture = TestBed.createComponent(Paginator);
    fixture.componentRef.setInput('page', page);
    fixture.componentRef.setInput('pageSize', pageSize);
    fixture.componentRef.setInput('total', total);
    fixture.detectChanges();
    return fixture;
  }

  function pageLinks(el: HTMLElement): HTMLButtonElement[] {
    return Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link'));
  }

  it('renders a disabled single-page pager when everything fits on one page', () => {
    const fixture = createPaginator(0, 50, 10);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.pagination')).not.toBeNull();
    expect(pageLinks(el).map((b) => b.textContent?.trim())).toEqual(['Previous', '1', 'Next']);
    const items = el.querySelectorAll('.page-item');
    expect(items[0].classList.contains('disabled')).toBe(true);
    expect(items[items.length - 1].classList.contains('disabled')).toBe(true);
    expect(el.querySelector('.page-item.active')?.textContent).toContain('1');
  });

  it('renders page buttons and marks the current page active', () => {
    const fixture = createPaginator(1, 50, 120);
    const el = fixture.nativeElement as HTMLElement;
    const labels = pageLinks(el).map((b) => b.textContent?.trim());
    expect(labels).toEqual(['Previous', '1', '2', '3', 'Next']);
    expect(el.querySelector('.page-item.active')?.textContent).toContain('2');
  });

  it('emits the selected page when a page number is clicked', () => {
    const fixture = createPaginator(0, 50, 120);
    let emitted: number | undefined;
    fixture.componentInstance.pageChange.subscribe((page) => (emitted = page));

    pageLinks(fixture.nativeElement)
      .find((b) => b.textContent?.trim() === '3')
      ?.click();

    expect(emitted).toBe(2);
  });

  it('disables Previous on the first page and Next on the last page', () => {
    const first = createPaginator(0, 50, 120);
    const firstItems = (first.nativeElement as HTMLElement).querySelectorAll('.page-item');
    expect(firstItems[0].classList.contains('disabled')).toBe(true);
    expect(firstItems[firstItems.length - 1].classList.contains('disabled')).toBe(false);

    const last = createPaginator(2, 50, 120);
    const lastItems = (last.nativeElement as HTMLElement).querySelectorAll('.page-item');
    expect(lastItems[0].classList.contains('disabled')).toBe(false);
    expect(lastItems[lastItems.length - 1].classList.contains('disabled')).toBe(true);
  });

  it('does not emit when the current page is clicked again', () => {
    const fixture = createPaginator(0, 50, 120);
    let emissions = 0;
    fixture.componentInstance.pageChange.subscribe(() => emissions++);

    pageLinks(fixture.nativeElement)
      .find((b) => b.textContent?.trim() === '1')
      ?.click();

    expect(emissions).toBe(0);
  });

  it('windows the page numbers around the current page on long lists', () => {
    const fixture = createPaginator(9, 10, 200);
    const labels = pageLinks(fixture.nativeElement).map((b) => b.textContent?.trim());
    expect(labels).toEqual(['Previous', '8', '9', '10', '11', '12', 'Next']);
  });
});
