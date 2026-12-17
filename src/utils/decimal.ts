import type { DecimalValue } from '../types/leave';

export function decimal3(value: DecimalValue): string {
  const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(String(value));
  if (!match) return '0.000';
  return `${match[1]}${match[2]}.${(match[3] || '').padEnd(3, '0').slice(0, 3)}`;
}

export function decimalUnits(value: DecimalValue): bigint {
  const formatted = decimal3(value);
  const negative = formatted.startsWith('-');
  const [whole, fraction] = formatted.replace('-', '').split('.');
  const units = BigInt(whole) * 1000n + BigInt(fraction);
  return negative ? -units : units;
}

export function formatDecimalUnits(units: bigint): string {
  const sign = units < 0n ? '-' : '';
  const absolute = units < 0n ? -units : units;
  const whole = absolute / 1000n;
  const fraction = String(absolute % 1000n).padStart(3, '0');
  return `${sign}${whole}.${fraction}`;
}
