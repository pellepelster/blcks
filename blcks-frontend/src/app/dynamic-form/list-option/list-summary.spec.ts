import { ListConfigurationOption } from '../../api';
import { listItemSummary } from './list-summary';

function portsOption(summary?: string): ListConfigurationOption {
  return {
    attribute: 'ports',
    type: 'list',
    title: 'Ports',
    required: false,
    readonly: false,
    summary,
    options: [
      { type: 'number', attribute: 'port', title: 'Port', required: true, readonly: false },
      {
        type: 'choice',
        display: 'dropdown',
        attribute: 'protocol',
        title: 'Protocol',
        choices: [
          { label: 'TCP', name: 'tcp' },
          { label: 'UDP', name: 'udp' },
        ],
        required: true,
        readonly: false,
      },
    ],
  } as ListConfigurationOption;
}

describe('listItemSummary', () => {
  it('fills the summary template with the item values', () => {
    expect(
      listItemSummary(portsOption('{port}/{protocol}'), { port: '8080', protocol: 'tcp' }),
    ).toBe('8080/tcp');
  });

  it('lists every attribute when the option has no template', () => {
    expect(listItemSummary(portsOption(), { port: '8080', protocol: 'tcp' })).toBe(
      'port: 8080, protocol: tcp',
    );
  });

  it('keeps an unknown placeholder as written rather than rendering it empty', () => {
    expect(listItemSummary(portsOption('{port} via {bogus}'), { port: '8080' })).toBe(
      '8080 via {bogus}',
    );
  });

  it('renders a dash for a value that is not set', () => {
    expect(listItemSummary(portsOption('{port}/{protocol}'), { protocol: 'udp' })).toBe('-/udp');
  });

  it('renders false rather than swallowing it as empty', () => {
    const option = {
      attribute: 'flags',
      type: 'list',
      required: false,
      readonly: false,
      summary: 'debug: {debug}',
      options: [{ type: 'boolean', attribute: 'debug', required: false, readonly: false }],
    } as ListConfigurationOption;

    expect(listItemSummary(option, { debug: false })).toBe('debug: false');
  });
});
