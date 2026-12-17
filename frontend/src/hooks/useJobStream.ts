import { useEffect, useRef, useState } from 'react';
import { getRecruiterApiKey, smartHiringApi } from '../api/client';
import { CHANGE_EVENT_TYPES, type ChangeEvent, type StreamStats } from '../api/types';

export type StreamStatus = 'connecting' | 'connected' | 'reconnecting' | 'offline';

interface UseJobStreamOptions {
  jobId: number;
  /** change_seq of the snapshot the page already rendered; the stream continues after it. */
  initialSeq: number;
  enabled: boolean;
  onEvent?: (event: ChangeEvent) => void;
}

const MAX_EVENTS = 20;
const RETRY_BASE_MS = 1000;
const RETRY_MAX_MS = 15000;

/**
 * Follows route 14 for ONE job. All state (cursor, buffered events, stats) is scoped to jobId and
 * reset when it changes, so a stream for job A can never leak events or its cursor into job B.
 * Events are de-duplicated by seq, so replay after a reconnect does not repeat items or callbacks.
 */
export function useJobStream({ jobId, initialSeq, enabled, onEvent }: UseJobStreamOptions) {
  const [status, setStatus] = useState<StreamStatus>('offline');
  const [events, setEvents] = useState<ChangeEvent[]>([]);
  const [stats, setStats] = useState<StreamStats | null>(null);
  const cursorRef = useRef<{ jobId: number; seq: number }>({ jobId, seq: initialSeq });
  const onEventRef = useRef(onEvent);

  useEffect(() => {
    onEventRef.current = onEvent;
  }, [onEvent]);

  // Reset everything that belongs to the previous job.
  if (cursorRef.current.jobId !== jobId) {
    cursorRef.current = { jobId, seq: initialSeq };
  }
  useEffect(() => {
    setEvents([]);
    setStats(null);
  }, [jobId]);

  useEffect(() => {
    if (cursorRef.current.jobId === jobId && initialSeq > cursorRef.current.seq) {
      cursorRef.current = { jobId, seq: initialSeq };
    }
  }, [jobId, initialSeq]);

  useEffect(() => {
    if (!enabled || typeof EventSource === 'undefined') {
      setStatus('offline');
      return;
    }

    const streamJobId = jobId;
    let closed = false;
    let attempt = 0;
    let source: EventSource | null = null;
    let retryTimer: ReturnType<typeof setTimeout> | null = null;

    const handleChange = (raw: string) => {
      if (closed || cursorRef.current.jobId !== streamJobId) return;
      let parsed: ChangeEvent;
      try {
        parsed = JSON.parse(raw) as ChangeEvent;
      } catch {
        return;
      }
      if (typeof parsed.seq !== 'number' || parsed.seq <= cursorRef.current.seq) {
        return; // replayed or stale event
      }
      cursorRef.current = { jobId: streamJobId, seq: parsed.seq };
      setEvents((prev) => [parsed, ...prev].slice(0, MAX_EVENTS));
      onEventRef.current?.(parsed);
    };

    const handleStats = (raw: string) => {
      if (closed) return;
      try {
        setStats(JSON.parse(raw) as StreamStats);
      } catch {
        // ignore malformed heartbeat stats
      }
    };

    async function connect() {
      if (closed) return;
      setStatus(attempt === 0 ? 'connecting' : 'reconnecting');
      let token: string | undefined;
      if (getRecruiterApiKey()) {
        try {
          token = (await smartHiringApi.issueStreamToken(streamJobId)).stream_token;
        } catch {
          token = undefined; // fall through: the server answers 401 and we retry with backoff
        }
        if (closed) return;
      }
      source = new EventSource(smartHiringApi.buildStreamUrl(streamJobId, cursorRef.current.seq, token));
      source.onopen = () => {
        if (closed) return;
        attempt = 0;
        setStatus('connected');
      };
      source.onmessage = (event) => handleChange(event.data);
      for (const type of CHANGE_EVENT_TYPES) {
        source.addEventListener(type, (event) => handleChange((event as MessageEvent<string>).data));
      }
      source.addEventListener('STATS', (event) => handleStats((event as MessageEvent<string>).data));
      source.onerror = () => {
        if (closed) return;
        source?.close();
        attempt += 1;
        setStatus('reconnecting');
        // Reconnect from our own cursor (after_seq) so the server replays only what we missed.
        const delay = Math.min(RETRY_MAX_MS, RETRY_BASE_MS * 2 ** Math.min(attempt - 1, 4));
        retryTimer = setTimeout(() => void connect(), delay);
      };
    }

    void connect();

    return () => {
      closed = true;
      source?.close();
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [jobId, enabled]);

  return { status, events, stats };
}
