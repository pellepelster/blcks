import { Component, ElementRef, computed, inject, signal } from '@angular/core';

import { environment } from '../../environments/environment';
import type { Environment } from '../../environments/environment.type';
import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { CopyButton } from '../shared';

export type CliArch = 'amd64' | 'arm64';

export type CliPlatformId = 'linux' | 'macos' | 'windows';

const GO_OS: Record<CliPlatformId, string> = {
  linux: 'linux',
  macos: 'darwin',
  windows: 'windows',
};

const PLATFORM_IDS: readonly CliPlatformId[] = ['linux', 'macos', 'windows'];

const ARCHS: readonly CliArch[] = ['amd64', 'arm64'];

const CLI_PATH = 'cli';

const DEFAULT_PLATFORM: CliPlatformId = 'linux';

export interface PlatformSource {
  readonly userAgentData?: { readonly platform?: string };
  readonly platform?: string;
  readonly userAgent?: string;
}

const PLATFORM_PATTERNS: readonly (readonly [CliPlatformId, RegExp])[] = [
  ['windows', /windows|win32|win64/i],
  ['macos', /macos|mac os x|macintel|macintosh/i],
  ['linux', /linux|x11/i],
];

export interface CliDownload {
  readonly arch: CliArch;
  readonly file: string;
  readonly url: string;
}

export interface CliPlatform {
  readonly id: CliPlatformId;
  readonly heading: string;
  readonly binary: CliDownload;
  readonly install: string;
  readonly shell: string;
}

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

  protected readonly arch = signal<CliArch>('amd64');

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

  protected readonly selectedPlatform = computed<CliPlatform>(() =>
    this.platforms().find((entry) => entry.id === this.platform())!,
  );

  protected selectPlatform(id: CliPlatformId): void {
    this.platform.set(id);
    this.host.nativeElement.querySelector<HTMLElement>(`#cli-tab-${id}`)?.focus();
  }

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

    event.preventDefault();
    this.selectPlatform(PLATFORM_IDS[next]);
  }

  protected downloadLabel(file: string): string {
    return this.translations.format(this.t().cli.downloadLabel, { file });
  }
}

function download(id: CliPlatformId, arch: CliArch): CliDownload {
  const suffix = id === 'windows' ? '.exe' : '';
  const file = `blcks-cli-${GO_OS[id]}-${arch}${suffix}`;
  return { arch, file, url: `${environment.cliDownloadBaseUrl}/${CLI_PATH}/${file}` };
}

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
