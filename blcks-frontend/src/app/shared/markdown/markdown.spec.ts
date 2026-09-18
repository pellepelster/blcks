import { environment } from '../../../environments/environment';
import { fillPlaceholders, markdownUrl, renderMarkdown } from './markdown';

describe('renderMarkdown', () => {
  it('takes the first level-1 heading as the title and out of the body', async () => {
    const content = await renderMarkdown('# Hello\n\nBody text.');
    expect(content.title).toBe('Hello');
    expect(content.html).not.toContain('<h1');
    expect(content.html).toContain('<p>Body text.</p>');
  });

  it('has an empty title when the file has no level-1 heading', async () => {
    expect((await renderMarkdown('## Only a section\n\nText.')).title).toBe('');
  });

  it('renders basic formatting', async () => {
    const { html } = await renderMarkdown('**bold** _italic_ `code`\n\n- one\n- two\n\n1. first');
    expect(html).toContain('<strong>bold</strong>');
    expect(html).toContain('<em>italic</em>');
    expect(html).toContain('<code>code</code>');
    expect(html).toContain('<li>one</li>');
    expect(html).toContain('<ol>');
  });

  it('opens an external link in a new tab', async () => {
    expect((await renderMarkdown('[docs](https://example.org)')).html).toContain(
      '<a href="https://example.org" target="_blank" rel="noopener">docs</a>',
    );
  });

  it('keeps a link into the console in the tab', async () => {
    expect((await renderMarkdown('[CLI](/cli)')).html).toContain('<a href="/cli">CLI</a>');
  });

  it('makes a link to a file a download', async () => {
    expect((await renderMarkdown('[zip](/files/app.zip)')).html).toContain(
      '<a href="/files/app.zip" download>zip</a>',
    );
  });
});

describe('fillPlaceholders', () => {
  it('fills the download host of this build', () => {
    expect(fillPlaceholders('{{downloadBaseUrl}}/a.zip')).toBe(
      `${environment.cliDownloadBaseUrl}/a.zip`,
    );
  });
});

describe('markdownUrl', () => {
  it('names one file per locale', () => {
    expect(markdownUrl('tutorial/wuphf', 'de')).toBe('/content/tutorial/wuphf.de.md');
  });
});
