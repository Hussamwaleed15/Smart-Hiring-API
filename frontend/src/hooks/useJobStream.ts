import { useEffect, useRef, useState } from 'react';
import { smartHiringApi } from '../api/client';
import type { ChangeEvent } from '../api/types';

export type StreamStatus = 'connected' | 'reconnecting' | 'offline';

interface UseJobStreamOptions {
  jobId: number;
  initialSeq: number;
  enabled: boolean;
  onEvent?: (event: ChangeEvent) => void;
}

export function useJobStream({ jobId, initialSeq, enabled, onEvent }: UseJobStreamOptions) {
  const [status, setStatus] = useState<StreamStatus>('offline');
  const [events, setEvents] = useState<ChangeEvent[]>([]);
  const lastSeqRef = useRef<number>(initialSeq);
  const onEventRef = useRef(onEvent);

  useEffect(() => {
    onEventRef.current = onEvent;
  }, [onEvent]);

  useEffect(() => {
    if (initialSeq > lastSeqRef.current) {
      lastSeqRef.current = initialSeq;
    }
  }, [initialSeq]);

  useEffect(() => {
    if (!enabled || typeof EventSource === 'undefined') {
      setStatus('offline');
      return;
    }

    let closed = false;
    let source: EventSource | null = null;
    let retryTimer: ReturnType<typeof setTimeout> | null = null;

    function connect() {
      if (closed) return;
      const url = smartHiringApi.buildStreamUrl(jobId, lastSeqRef.current);
      source = new EventSource(url);

      source.onopen = () => {
        if (!closed) setStatus('connected');
      };

      const handlePayload = (raw: string) => {
        try {
          const parsed = JSON.parse(raw) as ChangeEvent;
          if (typeof parsed.seq === 'number' && parsed.seq > lastSeqRef.current) {
            lastSeqRef.current = parsed.seq;
          }
          setEvents((prev) => {
            if (prev.some((item) => item.seq === parsed.seq)) return prev;
            return [parsed, ...prev].slice(0, 20);
          });
          onEventRef.current?.(parsed);
        } catch {
          return;
        }
      };

      source.onmessage = (event) => handlePayload(event.data);

      for (const eventName of [
        'RANK_UPDATED',
        'TOP_CHANGED',
        'KNOCKED_OUT',
        'DECISION_CHANGED',
        'RESCORE_STARTED',
        'RESCORE_DONE',
        'JOB_CLOSED',
      ]) {
        source.addEventListener(eventName, (event) => {
          const messageEvent = event as MessageEvent<string>;
          handlePayload(messageEvent.data);
        });
      }

      source.onerror = () => {
        if (closed) return;
        source?.close();
        setStatus('reconnecting');
        retryTimer = setTimeout(connect, 3000);
      };
    }

    connect();

    return () => {
      closed = true;
      source?.close();
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [jobId, enabled]);

  return { status, events };
}
