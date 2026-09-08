import { HttpResponse } from '@angular/common/http';

const FILE_NAME_STAR = /filename\*=\s*(?:UTF-8|utf-8)''([^;]+)/;
const FILE_NAME = /filename=\s*(?:"([^"]*)"|([^;]+))/;

/**
 * The file name a `Content-Disposition` header asks for, or [fallback] when it names
 * none. The rfc 5987 `filename*` form wins over the plain one, which is the order a
 * browser applies them in when both are present.
 */
export function fileNameFrom(contentDisposition: string | null, fallback: string): string {
  if (!contentDisposition) {
    return fallback;
  }

  const encoded = FILE_NAME_STAR.exec(contentDisposition);
  if (encoded) {
    try {
      return decodeURIComponent(encoded[1].trim());
    } catch {
      // a malformed escape is not worth failing a download over
    }
  }

  const plain = FILE_NAME.exec(contentDisposition);
  return (plain?.[1] ?? plain?.[2])?.trim() || fallback;
}

/**
 * Hands the response body to the browser as a file download. The bytes have to travel
 * through `HttpClient` rather than a plain link, because only then does the auth
 * interceptor attach the bearer token - so the download is an object url and a
 * synthetic anchor rather than an `href`.
 */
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
  // not in this task: a browser that starts the download asynchronously would find the
  // url already revoked and abort it
  setTimeout(() => URL.revokeObjectURL(url));
}
