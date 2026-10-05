import { HttpResponse } from '@angular/common/http';

const FILE_NAME_STAR = /filename\*=\s*(?:UTF-8|utf-8)''([^;]+)/;
const FILE_NAME = /filename=\s*(?:"([^"]*)"|([^;]+))/;

export function fileNameFrom(contentDisposition: string | null, fallback: string): string {
  if (!contentDisposition) {
    return fallback;
  }

  const encoded = FILE_NAME_STAR.exec(contentDisposition);
  if (encoded) {
    try {
      return decodeURIComponent(encoded[1].trim());
    } catch {}
  }

  const plain = FILE_NAME.exec(contentDisposition);
  return (plain?.[1] ?? plain?.[2])?.trim() || fallback;
}

export function saveBlob(response: HttpResponse<Blob>, fallbackName: string): void {
  const body = response.body;
  if (!body) {
    return;
  }

  const url = URL.createObjectURL(body);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileNameFrom(response.headers.get('Content-Disposition'), fallbackName);
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(url));
}
