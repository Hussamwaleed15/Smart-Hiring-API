import { describe, expect, it } from 'vitest';
import { neutralize, toCsv, toXlsx } from './exporters';

describe('exporters', () => {
  it('neutralizes spreadsheet formula injection', () => {
    expect(neutralize('=HYPERLINK("http://x")')).toBe(`'=HYPERLINK("http://x")`);
    expect(neutralize('+1')).toBe("'+1");
    expect(neutralize('-2')).toBe("'-2");
    expect(neutralize('@SUM(A1)')).toBe("'@SUM(A1)");
    expect(neutralize('Sara Ali')).toBe('Sara Ali');
  });

  it('writes CSV with BOM, quoting and numbers', () => {
    const csv = toCsv({ headers: ['name', 'score'], rows: [['=cmd', 91.5], ['A, "B"', 80]] });
    expect(csv.startsWith('\uFEFF')).toBe(true);
    expect(csv).toContain(`'=cmd,91.5`);
    expect(csv).toContain('"A, ""B""",80');
  });

  it('writes a valid stored ZIP with the xlsx parts', () => {
    const bytes = toXlsx({ headers: ['name', 'score'], rows: [['=x', 1]] }, 'Ranking');
    expect(bytes[0]).toBe(0x50); // P
    expect(bytes[1]).toBe(0x4b); // K
    const text = new TextDecoder().decode(bytes);
    expect(text).toContain('xl/worksheets/sheet1.xml');
    expect(text).toContain('&apos;=x'.replace('&apos;', "'"));
    expect(text).toContain('<v>1</v>');
  });
});
