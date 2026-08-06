import { TestBed } from '@angular/core/testing';

import { CardSelect } from './card-select';

describe('CardSelect', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [CardSelect] }).compileComponents();
  });

  function createFixture() {
    const fixture = TestBed.createComponent(CardSelect);
    fixture.componentRef.setInput('field', 'networkAccess');
    fixture.componentRef.setInput('choices', [
      { label: 'Mutual TLS', name: 'mtls' },
      { label: 'WireGuard', name: 'wireguard' },
    ]);
    return fixture;
  }

  it('reflects a pre-populated value as the selected card', () => {
    const fixture = createFixture();

    // a control value set before the first render (the editor case) must still be selected
    fixture.componentInstance.writeValue('mtls');
    fixture.detectChanges();

    const cards = fixture.nativeElement.querySelectorAll('button[role="radio"]');
    expect(cards[0].getAttribute('aria-checked')).toBe('true');
    expect(cards[0].classList).toContain('selected');
    expect(cards[1].getAttribute('aria-checked')).toBe('false');
  });

  it('emits the clicked choice name and marks its card selected', () => {
    const fixture = createFixture();
    fixture.detectChanges();

    let emitted: string | undefined;
    fixture.componentInstance.registerOnChange((value: string) => (emitted = value));

    const cards = fixture.nativeElement.querySelectorAll('button[role="radio"]');
    (cards[1] as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(emitted).toBe('wireguard');
    expect(cards[1].classList).toContain('selected');
    expect(cards[0].getAttribute('aria-checked')).toBe('false');
  });
});
