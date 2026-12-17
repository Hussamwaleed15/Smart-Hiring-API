import { useEffect, useRef, useState } from 'react';
import { ApiClientError, smartHiringApi } from '../api/client';
import type { SystemStats } from '../api/types';
import { StatePanel } from '../components/StatePanel';

const POLL_MS = 3000;
const HISTORY = 40;

interface Sample {
  at: number;
  scoredPerSec: number;
  appsPerSec: number;
  queueLag: number;
}

function Sparkline({ values, label }: { values: number[]; label: string }) {
  if (values.length < 2) return <div className="spark-empty muted">collecting…</div>;
  const max = Math.max(1, ...values);
  const w = 240;
  const h = 48;
  const pts = values.map((v, i) => `${(i / (values.length - 1)) * w},${h - (v / max) * (h - 4) - 2}`).join(' ');
  return (
    <svg viewBox={`0 0 ${w} ${h}`} width="100%" height={h} role="img" aria-label={`${label}: latest ${values[values.length - 1]}`}>
      <polyline points={pts} fill="none" stroke="var(--brand)" strokeWidth="2" vectorEffect="non-scaling-stroke" />
    </svg>
  );
}

/** Shows only what the backend actually reports (routes 18 and 19); nothing here is simulated. */
export function MonitoringPage() {
  const [stats, setStats] = useState<SystemStats | null>(null);
  const [health, setHealth] = useState<{ ok: boolean; detail: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [history, setHistory] = useState<Sample[]>([]);
  const [lastUpdated, setLastUpdated] = useState<number | null>(null);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    let cancelled = false;
    const controller = new AbortController();

    async function poll() {
      const [statsResult, healthResult] = await Promise.allSettled([
        smartHiringApi.systemStats(controller.signal),
        smartHiringApi.health(),
      ]);
      if (cancelled) return;
      if (statsResult.status === 'fulfilled') {
        const s = statsResult.value;
        setStats(s);
        setError(null);
        setHistory((prev) =>
          [...prev, { at: Date.now(), scoredPerSec: s.scored_per_sec, appsPerSec: s.applications_per_sec, queueLag: s.queue_lag }].slice(-HISTORY)
        );
        setLastUpdated(Date.now());
      } else {
        setError('Backend unreachable — cannot read /api/v1/stats.');
      }
      if (healthResult.status === 'fulfilled') {
        setHealth({ ok: true, detail: 'All dependencies reachable (PostgreSQL, Redis, Kafka).' });
      } else {
        const err = healthResult.reason;
        setHealth({
          ok: false,
          detail: err instanceof ApiClientError ? err.message : 'Health endpoint unreachable.',
        });
      }
      timer.current = setTimeout(poll, POLL_MS);
    }
    void poll();
    return () => {
      cancelled = true;
      controller.abort();
      if (timer.current) clearTimeout(timer.current);
    };
  }, []);

  return (
    <section aria-labelledby="monitoring-heading">
      <div className="page-header-row">
        <div>
          <h1 id="monitoring-heading" style={{ margin: 0, fontSize: '1.5rem' }}>
            System Monitoring
          </h1>
          <p className="muted" style={{ margin: '4px 0 0' }}>
            Live values from <code>/api/v1/health</code> and <code>/api/v1/stats</code>, refreshed every {POLL_MS / 1000}s.
            {lastUpdated ? ` Last update ${new Date(lastUpdated).toLocaleTimeString()}.` : ''}
          </p>
        </div>
        {health && (
          <span className={`badge ${health.ok ? 'badge-open' : 'badge-closed'}`} role="status">
            {health.ok ? '● Healthy' : '● Degraded'}
          </span>
        )}
      </div>

      {health && !health.ok && (
        <div className="form-alert" role="alert">
          {health.detail}
        </div>
      )}
      {error && !stats && <StatePanel variant="error" title="Monitoring unavailable" description={error} />}
      {!stats && !error && <StatePanel variant="loading" title="Loading system metrics..." />}

      {stats && (
        <>
          <div className="kpi-grid">
            <div className="card">
              <div className="kpi-label">Applications received</div>
              <div className="kpi-value">{stats.applications_received.toLocaleString()}</div>
            </div>
            <div className="card">
              <div className="kpi-label">Scored</div>
              <div className="kpi-value">{stats.applications_scored.toLocaleString()}</div>
            </div>
            <div className="card">
              <div className="kpi-label">Queue backlog (lag)</div>
              <div className="kpi-value">{stats.queue_lag.toLocaleString()}</div>
            </div>
            <div className="card">
              <div className="kpi-label">Failed / rejected / duplicate</div>
              <div className="kpi-value" style={{ fontSize: '1.3rem' }}>
                {stats.applications_failed} / {stats.applications_rejected} / {stats.applications_duplicate}
              </div>
            </div>
          </div>
          <div className="form-grid" style={{ marginTop: 16 }}>
            <div className="card">
              <div className="kpi-label">Scoring rate — {stats.scored_per_sec.toFixed(1)} /s</div>
              <Sparkline values={history.map((h) => h.scoredPerSec)} label="Scored per second" />
            </div>
            <div className="card">
              <div className="kpi-label">Ingestion rate — {stats.applications_per_sec.toFixed(1)} /s</div>
              <Sparkline values={history.map((h) => h.appsPerSec)} label="Applications per second" />
            </div>
            <div className="card">
              <div className="kpi-label">Queue lag over time</div>
              <Sparkline values={history.map((h) => h.queueLag)} label="Queue lag" />
            </div>
            <div className="card">
              <div className="kpi-label">Runtime</div>
              <dl className="mini-dl">
                <dt>Jobs</dt>
                <dd>{stats.jobs}</dd>
                <dt>HTTP requests</dt>
                <dd>{stats.requests.toLocaleString()}</dd>
                <dt>Live SSE clients</dt>
                <dd>{stats.sse_clients}</dd>
                <dt>Uptime</dt>
                <dd>{Math.floor(stats.uptime_sec / 60)} min</dd>
              </dl>
            </div>
          </div>
          <p className="muted" style={{ fontSize: '0.8rem', marginTop: 12 }}>
            Not instrumented by the backend (therefore not shown): per-route latency percentiles, Kafka consumer lag per
            partition, Redis memory usage.
          </p>
        </>
      )}
    </section>
  );
}
