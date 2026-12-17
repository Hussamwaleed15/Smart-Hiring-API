import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useJobStream } from './useJobStream';

class FakeEventSource {
  static instances: FakeEventSource[] = [];
  url: string;
  listeners: Record<string, ((e: MessageEvent<string>) => void)[]> = {};
  onopen: (() => void) | null = null;
  onmessage: ((e: MessageEvent<string>) => void) | null = null;
  onerror: (() => void) | null = null;
  closed = false;
  constructor(url: string) {
    this.url = url;
    FakeEventSource.instances.push(this);
  }
  addEventListener(type: string, fn: (e: MessageEvent<string>) => void) {
    (this.listeners[type] ??= []).push(fn);
  }
  close() {
    this.closed = true;
  }
  emit(type: string, data: unknown) {
    const ev = { data: JSON.stringify(data) } as MessageEvent<string>;
    this.listeners[type]?.forEach((fn) => fn(ev));
  }
}

const last = () => FakeEventSource.instances[FakeEventSource.instances.length - 1];

beforeEach(() => {
  FakeEventSource.instances = [];
  vi.stubGlobal('EventSource', FakeEventSource);
});
afterEach(() => vi.unstubAllGlobals());

describe('useJobStream (findings #5 and #7)', () => {
  it('listens to every contract event type plus STATS', () => {
    renderHook(() => useJobStream({ jobId: 1, initialSeq: 0, enabled: true }));
    expect(Object.keys(last().listeners).sort()).toEqual(
      ['APPLICATION_SCORED', 'DECISION_CHANGED', 'JOB_CLOSED', 'JOB_UPDATED', 'RESCORE_COMPLETED', 'STATS', 'TOP_CHANGED'].sort()
    );
  });

  it('ignores replayed events after a reconnect and calls onEvent once per seq', () => {
    const onEvent = vi.fn();
    const { result } = renderHook(() => useJobStream({ jobId: 1, initialSeq: 5, enabled: true, onEvent }));
    act(() => {
      last().emit('APPLICATION_SCORED', { seq: 6, type: 'APPLICATION_SCORED', ts: 't', application_id: 'a' });
      last().emit('APPLICATION_SCORED', { seq: 6, type: 'APPLICATION_SCORED', ts: 't', application_id: 'a' });
      last().emit('TOP_CHANGED', { seq: 4, type: 'TOP_CHANGED', ts: 't', top: [] }); // older than snapshot
    });
    expect(onEvent).toHaveBeenCalledTimes(1);
    expect(result.current.events.map((e) => e.seq)).toEqual([6]);
  });

  it('reconnects from its own cursor', () => {
    vi.useFakeTimers();
    renderHook(() => useJobStream({ jobId: 1, initialSeq: 5, enabled: true }));
    act(() => {
      last().emit('JOB_UPDATED', { seq: 9, type: 'JOB_UPDATED', ts: 't', version: 2 });
      last().onerror?.();
      vi.advanceTimersByTime(1500);
    });
    expect(last().url).toContain('after_seq=9');
  });

  it('switching jobs closes the old stream and never carries its cursor or events over', () => {
    const { result, rerender } = renderHook((p: { jobId: number; seq: number }) =>
      useJobStream({ jobId: p.jobId, initialSeq: p.seq, enabled: true })
    , { initialProps: { jobId: 1, seq: 500 } });
    const first = last();
    act(() => first.emit('TOP_CHANGED', { seq: 501, type: 'TOP_CHANGED', ts: 't', top: [] }));
    rerender({ jobId: 2, seq: 3 });
    expect(first.closed).toBe(true);
    expect(last().url).toContain('/jobs/2/stream?after_seq=3');
    expect(result.current.events).toEqual([]);
    // late event from the old stream must be dropped
    act(() => first.emit('TOP_CHANGED', { seq: 502, type: 'TOP_CHANGED', ts: 't', top: [] }));
    expect(result.current.events).toEqual([]);
  });
});
