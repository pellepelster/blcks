import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Cli } from './cli';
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

  function downloadLinks(): HTMLAnchorElement[] {
    return Array.from(element().querySelectorAll('a[download]'));
  }

  function snippets(): string[] {
    return Array.from(element().querySelectorAll('.terminal__body pre')).map(
      (node) => node.textContent!,
    );
  }

  // One link per operating system and architecture, which is what `mise run dev:cli:build`
  // builds. A missing one would leave a machine with nothing to download.
  it('offers every binary the build produces', () => {
    expect(downloadLinks().map((link) => link.textContent!.trim())).toEqual([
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

    expect(downloadLinks().map((link) => link.getAttribute('href'))).toEqual([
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
    const [linux, macos, windows] = snippets();
    const base = environment.cliDownloadBaseUrl;

    expect(linux).toContain(`curl -fLO ${base}/cli/blcks-cli-linux-amd64`);
    expect(linux).toContain('chmod +x blcks-cli-linux-amd64');
    expect(linux).toContain('sudo mv blcks-cli-linux-amd64 /usr/local/bin/blcks');

    expect(macos).toContain(`curl -fLO ${base}/cli/blcks-cli-darwin-amd64`);
    expect(macos).toContain('sudo mv blcks-cli-darwin-amd64 /usr/local/bin/blcks');

    // windows does not run a file that has no .exe extension, and powershell is not a shell
    // that has chmod
    expect(windows).toContain('Invoke-WebRequest');
    expect(windows).toContain(`${base}/cli/blcks-cli-windows-amd64.exe`);
    expect(windows).not.toContain('chmod');
  });

  // amd64 is offered first because most machines are amd64; an arm reader picks the other and
  // every command on the page follows, so nothing has to be edited by hand after a copy.
  it('rewrites the commands for the selected architecture', () => {
    const toggle = Array.from(element().querySelectorAll('button')).find(
      (button) => button.textContent!.trim() === 'arm64',
    )!;
    toggle.click();
    fixture.detectChanges();

    const [linux, , windows] = snippets();
    expect(linux).toContain('blcks-cli-linux-arm64');
    expect(linux).not.toContain('blcks-cli-linux-amd64');
    expect(windows).toContain('blcks-cli-windows-arm64.exe');

    // the links are not a choice of one: both architectures stay downloadable
    expect(downloadLinks()).toHaveLength(6);
  });
});
