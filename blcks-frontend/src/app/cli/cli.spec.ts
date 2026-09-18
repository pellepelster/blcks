import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Cli, detectPlatform, installCommands } from './cli';
import { environment } from '../../environments/environment';

describe('Cli', () => {
  let fixture: ComponentFixture<Cli>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Cli],
      providers: [provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(Cli);
    fixture.detectChanges();
  });

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function tabs(): HTMLButtonElement[] {
    return Array.from(element().querySelectorAll('[role="tab"]'));
  }

  function openTab(name: string): void {
    tabs()
      .find((tab) => tab.textContent!.trim() === name)!
      .click();
    fixture.detectChanges();
  }

  function openTabName(): string {
    return tabs()
      .find((tab) => tab.getAttribute('aria-selected') === 'true')!
      .textContent!.trim();
  }

  function selectArch(name: string): void {
    Array.from(element().querySelectorAll('button'))
      .find((button) => button.textContent!.trim() === name)!
      .click();
    fixture.detectChanges();
  }

  function downloadLinks(): HTMLAnchorElement[] {
    return Array.from(element().querySelectorAll('a[download]'));
  }

  function downloadLink(): HTMLAnchorElement {
    return element().querySelector('a[download]')!;
  }

  function snippet(): string {
    return element().querySelector('.terminal__body pre')!.textContent!;
  }

  /** Reads something off each operating system's tab in turn, in tab order. */
  function acrossTabs<T>(read: () => T[]): T[] {
    return ['Linux', 'macOS', 'Windows'].flatMap((name) => {
      openTab(name);
      return read();
    });
  }

  /** Reads something off both architectures of each tab: every binary the page can offer. */
  function acrossTabsAndArchs<T>(read: () => T): T[] {
    return acrossTabs(() =>
      ['amd64', 'arm64'].map((arch) => {
        selectArch(arch);
        return read();
      }),
    );
  }

  // A tab offers one binary, so it takes both the tab and the architecture switch to reach
  // all six `mise run dev:cli:build` builds. An unreachable one would leave a machine with
  // nothing to download.
  it('offers every binary the build produces', () => {
    expect(acrossTabsAndArchs(() => downloadLink().textContent!.trim())).toEqual([
      'blcks-cli-linux-amd64',
      'blcks-cli-linux-arm64',
      'blcks-cli-darwin-amd64',
      'blcks-cli-darwin-arm64',
      'blcks-cli-windows-amd64.exe',
      'blcks-cli-windows-arm64.exe',
    ]);
  });

  // The address is the static host's, and it comes from the environment config rather than
  // from the API, so the deployed builds point at `static.<root domain>`.
  it('builds the addresses from the environment download base', () => {
    const base = environment.cliDownloadBaseUrl;

    expect(acrossTabsAndArchs(() => downloadLink().getAttribute('href'))).toEqual([
      `${base}/cli/blcks-cli-linux-amd64`,
      `${base}/cli/blcks-cli-linux-arm64`,
      `${base}/cli/blcks-cli-darwin-amd64`,
      `${base}/cli/blcks-cli-darwin-arm64`,
      `${base}/cli/blcks-cli-windows-amd64.exe`,
      `${base}/cli/blcks-cli-windows-arm64.exe`,
    ]);
  });

  // The commands are meant to be copied and run as they stand, so they carry the same address
  // the links do, and they end with the binary on the path under the name it is called by.
  it('installs the binary under the name the CLI is called by', () => {
    const base = environment.cliDownloadBaseUrl;
    const [linux, macos, windows] = acrossTabs(() => [snippet()]);

    expect(linux).toContain(`curl -fLO ${base}/cli/blcks-cli-linux-amd64`);
    expect(linux).toContain('chmod +x blcks-cli-linux-amd64');
    expect(linux).toContain('sudo mv blcks-cli-* /usr/local/bin/blcks-cli');

    expect(macos).toContain(`curl -fLO ${base}/cli/blcks-cli-darwin-amd64`);
    expect(macos).toContain('sudo mv blcks-cli-* /usr/local/bin/blcks-cli');

    // windows does not run a file that has no .exe extension, and powershell is not a shell
    // that has chmod
    expect(windows).toContain('Invoke-WebRequest');
    expect(windows).toContain(`${base}/cli/blcks-cli-windows-amd64.exe`);
    expect(windows).not.toContain('chmod');
  });

  // The last step signs in, so the CLI is ready to use when the commands are through. The CLI
  // goes to prod when told nothing, so a console for another backend names it.
  it('ends with the sign-in, naming the backend where it is not prod', () => {
    const binary = { arch: 'amd64' as const, file: 'blcks-cli-linux-amd64', url: '/x' };
    const exe = { arch: 'amd64' as const, file: 'blcks-cli-windows-amd64.exe', url: '/x' };

    expect(installCommands('linux', binary, 'prod').split('\n').at(-1)).toBe(
      'blcks-cli auth login',
    );
    expect(installCommands('linux', binary, 'test').split('\n').at(-1)).toBe(
      'BLCKS_ENV=test blcks-cli auth login',
    );

    const windows = installCommands('windows', exe, 'local').split('\n');
    expect(windows.at(-2)).toBe('$Env:BLCKS_ENV = "local"');
    expect(windows.at(-1)).toBe('& "$Env:LOCALAPPDATA\\Programs\\blcks\\blcks-cli.exe" auth login');
    expect(installCommands('windows', exe, 'prod')).not.toContain('BLCKS_ENV');
  });

  // A reader reads one machine's instructions. The other two are off the page rather than
  // below it, so nothing that is not for this machine can be copied by accident.
  it('shows one operating system at a time', () => {
    openTab('macOS');

    expect(element().querySelectorAll('[role="tabpanel"]')).toHaveLength(1);
    expect(tabs().map((tab) => tab.getAttribute('aria-selected'))).toEqual([
      'false',
      'true',
      'false',
    ]);
    expect(snippet()).toContain('blcks-cli-darwin-amd64');
  });

  // amd64 is offered first because most machines are amd64; an arm reader throws the switch
  // and the link and the commands move together, so the file that is downloaded and the file
  // the commands install cannot be two different ones. The choice is the machine's, not the
  // tab's, so it holds when another tab is opened.
  it('moves the download link and the commands together, on every tab', () => {
    const base = environment.cliDownloadBaseUrl;

    openTab('Linux');
    expect(downloadLink().textContent!.trim()).toBe('blcks-cli-linux-amd64');

    selectArch('arm64');
    expect(downloadLink().getAttribute('href')).toBe(`${base}/cli/blcks-cli-linux-arm64`);
    expect(snippet()).toContain('blcks-cli-linux-arm64');
    expect(snippet()).not.toContain('blcks-cli-linux-amd64');

    // one binary per tab: the reader is not asked to pick their architecture twice
    expect(downloadLinks()).toHaveLength(1);

    openTab('Windows');
    expect(downloadLink().textContent!.trim()).toBe('blcks-cli-windows-arm64.exe');
    expect(snippet()).toContain('blcks-cli-windows-arm64.exe');
  });

  // Only the open tab can be reached with the tab key, which is the tabs pattern; without the
  // arrow keys the other two could not be reached from the keyboard at all.
  it('walks the tab bar with the arrow keys, and wraps round', () => {
    openTab('Linux');
    expect(tabs().map((tab) => tab.getAttribute('tabindex'))).toEqual(['0', '-1', '-1']);

    tabs()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
    fixture.detectChanges();
    expect(openTabName()).toBe('macOS');

    tabs()[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    fixture.detectChanges();
    expect(openTabName()).toBe('Linux');

    // the first tab's left is the last tab, so the bar has no dead end
    tabs()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    fixture.detectChanges();
    expect(openTabName()).toBe('Windows');

    tabs()[2].dispatchEvent(new KeyboardEvent('keydown', { key: 'Home' }));
    fixture.detectChanges();
    expect(openTabName()).toBe('Linux');
  });

  // The usual reader has nothing to select, because the page opened on their own machine.
  it('opens on the tab for the machine the browser runs on', () => {
    const headings: Record<string, string> = { linux: 'Linux', macos: 'macOS', windows: 'Windows' };
    const expected = headings[detectPlatform(navigator) ?? 'linux'];

    expect(openTabName()).toBe(expected);
  });
});

describe('detectPlatform', () => {
  // Chromium answers the client hint, and it is a stated platform rather than a string that
  // has to be searched, so it is read before the two fields that are guesses.
  it('reads the user agent client hint first', () => {
    expect(
      detectPlatform({
        userAgentData: { platform: 'macOS' },
        platform: 'Win32',
        userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64)',
      }),
    ).toBe('macos');
  });

  // firefox and safari have no userAgentData, and both still answer navigator.platform
  it('falls back to the platform every engine answers', () => {
    expect(detectPlatform({ platform: 'Win32' })).toBe('windows');
    expect(detectPlatform({ platform: 'MacIntel' })).toBe('macos');
    expect(detectPlatform({ platform: 'Linux x86_64' })).toBe('linux');
    expect(detectPlatform({ platform: 'Linux aarch64' })).toBe('linux');
  });

  // last, because a user agent string is the field that gets rewritten
  it('falls back to the user agent string', () => {
    expect(detectPlatform({ userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64)' })).toBe(
      'windows',
    );
    expect(detectPlatform({ userAgent: 'Mozilla/5.0 (X11; Ubuntu; Linux x86_64)' })).toBe('linux');
  });

  // a mac says "like Mac OS X" and never says linux, but the X11 reading must not win first
  it('does not read a mac as linux', () => {
    expect(
      detectPlatform({
        userAgent: 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15',
      }),
    ).toBe('macos');
  });

  // the caller opens the default tab on null; guessing wrong would be worse than not guessing
  it('answers null where the machine cannot be read', () => {
    expect(detectPlatform(undefined)).toBeNull();
    expect(detectPlatform({})).toBeNull();
    expect(detectPlatform({ platform: '', userAgent: 'Mozilla/5.0 (PlayStation 5)' })).toBeNull();
  });
});
