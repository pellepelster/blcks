import { Component, ElementRef, computed, inject, signal } from '@angular/core';

import { environment } from '../../environments/environment';
import type { Environment } from '../../environments/environment.type';
import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { CopyButton } from '../shared';

/** The machine architectures `mise run dev:cli:build` builds the CLI for. */
export type CliArch = 'amd64' | 'arm64';

/** The operating systems the CLI is built for, named the way a reader knows them. */
export type CliPlatformId = 'linux' | 'macos' | 'windows';

/** The token each operating system contributes to a file name; go names macOS `darwin`. */
const GO_OS: Record<CliPlatformId, string> = {
  linux: 'linux',
  macos: 'darwin',
  windows: 'windows',
};

/** The order the platforms are offered in. */
const PLATFORM_IDS: readonly CliPlatformId[] = ['linux', 'macos', 'windows'];

/** Both architectures, for the switch that selects the binary the page offers. */
const ARCHS: readonly CliArch[] = ['amd64', 'arm64'];

/** Where the binaries sit below the static host. Written by `mise run dev:cli:build`. */
const CLI_PATH = 'cli';

/** The tab a reader whose machine cannot be read opens on. Most readers are on linux. */
const DEFAULT_PLATFORM: CliPlatformId = 'linux';

/**
 * What {@link detectPlatform} reads off the browser. `navigator` satisfies it; a test can pass
 * any of the three fields on their own, which is how each step is covered.
 */
export interface PlatformSource {
  /** User-Agent Client Hints. Chromium only, and the one field that is not a guess. */
  readonly userAgentData?: { readonly platform?: string };
  /** Deprecated, and still answered by every engine: `Win32`, `MacIntel`, `Linux x86_64`. */
  readonly platform?: string;
  /** The last resort, because a user agent string is the one thing that is written to lie. */
  readonly userAgent?: string;
}

/** What each operating system looks like in the fields above, most reliable field first. */
const PLATFORM_PATTERNS: readonly (readonly [CliPlatformId, RegExp])[] = [
  ['windows', /windows|win32|win64/i],
  ['macos', /macos|mac os x|macintel|macintosh/i],
  // after macos: a mac's user agent string says "like Mac OS X", never "linux"
  ['linux', /linux|x11/i],
];

/** One downloadable binary: the file as it is served, and the address it is served under. */
export interface CliDownload {
  readonly arch: CliArch;
  readonly file: string;
  readonly url: string;
}

/** One operating system's tab: the binary it offers, and the commands that install it. */
export interface CliPlatform {
  readonly id: CliPlatformId;
  readonly heading: string;
  /** The one binary the tab offers: this operating system, the selected architecture. */
  readonly binary: CliDownload;
  /** Commands that download that binary and put it on the path, ready to copy and run. */
  readonly install: string;
  /** What the terminal bar calls the shell the commands are for. */
  readonly shell: string;
}

/**
 * The CLI page: where to download the connect CLI, and how to install it.
 *
 * The binaries are static files, so the addresses are built from
 * `environment.cliDownloadBaseUrl` rather than read from the API - deployed builds point at
 * `https://static.<root domain>`, local development at the dev-server proxy that reaches the
 * local caddy (see `proxy.conf.json`). {@link platforms} builds the links and the install
 * commands from one place, so the address a reader downloads from and the address the
 * commands fetch cannot drift apart.
 *
 * One architecture is offered at a time, which {@link arch} selects: it moves the download
 * link and the commands together, so the link a reader follows and the address the commands
 * fetch are always the same binary, and every command can be copied and run as it stands.
 *
 * One operating system's instructions are shown at a time, on a tab. The page opens on the tab
 * for the reader's own machine ({@link detectPlatform}), so the usual reader has nothing to
 * select; the architecture holds across the tabs, because it is a property of the machine and
 * not of the tab.
 */
@Component({
  selector: 'blcks-cli',
  imports: [PageHeader, CopyButton],
  templateUrl: './cli.html',
})
export class Cli {
  private readonly translations = inject(Translations);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly t = this.translations.messages;

  protected readonly archs = ARCHS;

  /** The architecture the install commands are written for. Most machines are amd64. */
  protected readonly arch = signal<CliArch>('amd64');

  /** The operating system whose tab is open; the reader's own where it can be read. */
  protected readonly platform = signal<CliPlatformId>(
    detectPlatform(navigator) ?? DEFAULT_PLATFORM,
  );

  protected readonly platforms = computed<CliPlatform[]>(() => {
    const messages = this.t().cli;
    const selectedArch = this.arch();

    return PLATFORM_IDS.map((id) => {
      const binary = download(id, selectedArch);

      return {
        id,
        heading: messages.platforms[id],
        binary,
        install: installCommands(id, binary),
        shell: id === 'windows' ? 'powershell' : 'bash',
      };
    });
  });

  /** The one platform the panel renders. {@link PLATFORM_IDS} always holds the selection. */
  protected readonly selectedPlatform = computed<CliPlatform>(() =>
    this.platforms().find((entry) => entry.id === this.platform())!,
  );

  /** Opens a tab and moves the focus onto it, which is what a tab bar does with a click too. */
  protected selectPlatform(id: CliPlatformId): void {
    this.platform.set(id);
    this.host.nativeElement.querySelector<HTMLElement>(`#cli-tab-${id}`)?.focus();
  }

  /**
   * Arrow keys walk the tab bar and wrap round, Home and End go to its ends - the keys the
   * aria tabs pattern asks for. Only the open tab is reachable with tab, so without this the
   * other two could not be reached from the keyboard at all.
   */
  protected onTabKeydown(event: KeyboardEvent): void {
    const last = PLATFORM_IDS.length - 1;
    const current = PLATFORM_IDS.indexOf(this.platform());
    let next: number;

    switch (event.key) {
      case 'ArrowLeft':
        next = current === 0 ? last : current - 1;
        break;
      case 'ArrowRight':
        next = current === last ? 0 : current + 1;
        break;
      case 'Home':
        next = 0;
        break;
      case 'End':
        next = last;
        break;
      default:
        return;
    }

    // the arrow keys would otherwise scroll the page out from under the tab bar
    event.preventDefault();
    this.selectPlatform(PLATFORM_IDS[next]);
  }

  /** "Download blcks-cli-linux-amd64", for the copy button and the link's aria-label. */
  protected downloadLabel(file: string): string {
    return this.translations.format(this.t().cli.downloadLabel, { file });
  }
}

/** The file name and address of one binary. `<base>/cli/blcks-cli-<os>-<arch>`. */
function download(id: CliPlatformId, arch: CliArch): CliDownload {
  // windows does not run a file that has no .exe extension, and the build names it so
  const suffix = id === 'windows' ? '.exe' : '';
  const file = `blcks-cli-${GO_OS[id]}-${arch}${suffix}`;
  return { arch, file, url: `${environment.cliDownloadBaseUrl}/${CLI_PATH}/${file}` };
}

/**
 * The install commands for one operating system: download the binary, put it on the path under
 * the name the CLI is called by, `blcks-cli`, and sign in with `blcks-cli auth login`. The sign-in names
 * `BLCKS_ENV` when this console is not prod, because the CLI goes to prod when told nothing.
 *
 * Words stay out of these strings. They are commands, and a locale does not translate them.
 */
export function installCommands(
  id: CliPlatformId,
  binary: CliDownload,
  cliEnvironment: Environment['cliEnvironment'] = environment.cliEnvironment,
): string {
  const named = cliEnvironment !== 'prod';

  if (id === 'windows') {
    return [
      `Invoke-WebRequest -Uri ${binary.url} -OutFile blcks-cli.exe`,
      'New-Item -ItemType Directory -Force "$Env:LOCALAPPDATA\\Programs\\blcks"',
      'Move-Item -Force blcks-cli.exe "$Env:LOCALAPPDATA\\Programs\\blcks\\blcks-cli.exe"',
      ...(named ? [`$Env:BLCKS_ENV = "${cliEnvironment}"`] : []),
      // the folder is not on the path of this shell yet, so the first call names the file
      '& "$Env:LOCALAPPDATA\\Programs\\blcks\\blcks-cli.exe" auth login',
    ].join('\n');
  }

  return [
    `curl -fLO ${binary.url}`,
    `chmod +x ${binary.file}`,
    'sudo mv blcks-cli-* /usr/local/bin/blcks-cli',
    `${named ? `BLCKS_ENV=${cliEnvironment} ` : ''}blcks-cli auth login`,
  ].join('\n');
}

/**
 * The operating system the browser runs on, or null where none of the three the CLI is built
 * for can be read off it.
 *
 * Three steps, most reliable first, because no one field is answered by every browser:
 *
 * 1. `navigator.userAgentData.platform`, the User-Agent Client Hints field. Chromium only, and
 *    the one of the three that is a stated platform rather than a string to search.
 * 2. `navigator.platform`. Deprecated, and still answered by firefox and safari, which have no
 *    userAgentData. `Win32`, `MacIntel`, `Linux x86_64`.
 * 3. `navigator.userAgent`. Last, because it is the field that is rewritten - by the reader, by
 *    an extension, by a browser that wants a site meant for another one.
 *
 * macOS is tested before linux: a mac's user agent string says "like Mac OS X" and never says
 * linux, but a "X11" or "Linux" reading must not win over a mac reading in an earlier field.
 *
 * The architecture is not detected with it. It cannot be: `navigator.platform` says `MacIntel`
 * on every mac, apple silicon included, and the client hint that would answer it is asked for
 * asynchronously and by chromium alone. Both architectures stay one click apart on the page.
 */
export function detectPlatform(source: PlatformSource | undefined): CliPlatformId | null {
  const readings = [source?.userAgentData?.platform, source?.platform, source?.userAgent];

  for (const reading of readings) {
    if (!reading) {
      continue;
    }
    const match = PLATFORM_PATTERNS.find(([, pattern]) => pattern.test(reading));
    if (match) {
      return match[0];
    }
  }

  return null;
}
