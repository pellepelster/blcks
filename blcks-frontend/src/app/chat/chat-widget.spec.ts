import { TestBed } from '@angular/core/testing';

import { CHAT_SCRIPT_ID, ChatWidget } from './chat-widget';

describe('ChatWidget', () => {
  const config = { propertyId: 'p1', widgetId: 'w1' };

  afterEach(() => document.getElementById(CHAT_SCRIPT_ID)?.remove());

  it('adds the embed script of the configured widget', () => {
    TestBed.inject(ChatWidget).load(config);

    const script = document.getElementById(CHAT_SCRIPT_ID) as HTMLScriptElement;
    expect(script.src).toBe('https://embed.tawk.to/p1/w1');
    expect(script.async).toBe(true);
    expect((window as unknown as { Tawk_API?: object }).Tawk_API).toBeDefined();
  });

  it('adds it once, however often it is started', () => {
    const chat = TestBed.inject(ChatWidget);
    chat.load(config);
    chat.load(config);

    expect(document.querySelectorAll(`#${CHAT_SCRIPT_ID}`).length).toBe(1);
  });

  it('adds nothing without a configuration', () => {
    TestBed.inject(ChatWidget).load(null);

    expect(document.getElementById(CHAT_SCRIPT_ID)).toBeNull();
  });
});
