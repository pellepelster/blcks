import { Component, computed, inject, signal } from '@angular/core';

import { environment } from '../../environments/environment';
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

/** Both architectures, so the page can offer the one the reader did not select. */
const ARCHS: readonly CliArch[] = ['amd64', 'arm64'];

/** Where the binaries sit below the static host. Written by `mise run dev:cli:build`. */
const CLI_PATH = 'cli';

/** One downloadable binary: the file as it is served, and the address it is served under. */
export interface CliDownload {
  readonly arch: CliArch;
  readonly file: string;
  readonly url: string;
}

/** One operating system's section: every download it has, and its install commands. */
export interface CliPlatform {
  readonly id: CliPlatformId;
  readonly heading: string;
  /** Both architectures, in {@link ARCHS} order. */
  readonly downloads: readonly CliDownload[];
  /** The download the install commands are written for: the selected architecture. */
  readonly selected: CliDownload;
  /** Commands that download the binary and put it on the path, ready to copy and run. */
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
 * The commands are written for one architecture at a time, which {@link arch} selects, so
 * every command on the page can be copied and run as it stands.
 */
@Component({
  selector: 'blcks-cli',
  imports: [PageHeader, CopyButton],
  templateUrl: './cli.html',
})
export class Cli {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly archs = ARCHS;

  /** The architecture the install commands are written for. Most machines are amd64. */
  protected readonly arch = signal<CliArch>('amd64');

  protected readonly platforms = computed<CliPlatform[]>(() => {
    const messages = this.t().cli;
    const selectedArch = this.arch();

    return PLATFORM_IDS.map((id) => {
      const downloads = ARCHS.map((arch) => download(id, arch));
      const selected = downloads.find((entry) => entry.arch === selectedArch) ?? downloads[0];

      return {
        id,
        heading: messages.platforms[id],
        downloads,
        selected,
        install: installCommands(id, selected),
        shell: id === 'windows' ? 'powershell' : 'bash',
      };
    });
  });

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
 * The install commands for one operating system: download the binary, then put it on the
 * path under the name the CLI is called by, `blcks`.
 *
 * Words stay out of these strings. They are commands, and a locale does not translate them.
 */
function installCommands(id: CliPlatformId, binary: CliDownload): string {
  if (id === 'windows') {
    return [
      `Invoke-WebRequest -Uri ${binary.url} -OutFile blcks.exe`,
      'New-Item -ItemType Directory -Force "$Env:LOCALAPPDATA\\Programs\\blcks"',
      'Move-Item -Force blcks.exe "$Env:LOCALAPPDATA\\Programs\\blcks\\blcks.exe"',
    ].join('\n');
  }

  return [
    `curl -fLO ${binary.url}`,
    `chmod +x ${binary.file}`,
    `sudo mv ${binary.file} /usr/local/bin/blcks`,
  ].join('\n');
}
