import { useEffect, useState } from 'react';
import { describeApiError, smartHiringApi } from '../api/client';
import type { JobInterviewRow } from '../api/types';
import { StatePanel } from './StatePanel';

/** Organized schedule of a job's interviews: upcoming first, then past. */
export function JobInterviewsPanel({ jobId }: { jobId: number }) {
  const [rows, setRows] = useState<JobInterviewRow[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const c = new AbortController();
    smartHiringApi
      .listJobInterviews(jobId, c.signal)
      .then((r) => setRows(r.interviews))
      .catch((err) => !c.signal.aborted && setError(describeApiError(err, 'Could not load interviews.')));
    return () => c.abort();
  }, [jobId]);

  if (error) return <StatePanel variant="error" title="Interviews unavailable" description={error} />;
  if (!rows) return <StatePanel variant="loading" title="Loading interviews..." />;
  if (rows.length === 0)
    return <StatePanel variant="empty" title="No interviews scheduled" description="Open a candidate's Details to schedule one." />;

  const now = Date.now();
  const upcoming = rows.filter((r) => r.status === 'SCHEDULED' && new Date(r.scheduled_at).getTime() >= now);
  const others = rows.filter((r) => !upcoming.includes(r));
  const byDay = new Map<string, JobInterviewRow[]>();
  for (const r of upcoming) {
    const day = new Date(r.scheduled_at).toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' });
    byDay.set(day, [...(byDay.get(day) ?? []), r]);
  }

  return (
    <div className="analytics-stack">
      <div className="card">
        <h2 style={{ marginTop: 0, fontSize: '1.1rem' }}>Upcoming ({upcoming.length})</h2>
        {upcoming.length === 0 && <p className="muted">Nothing upcoming.</p>}
        {[...byDay.entries()].map(([day, items]) => (
          <div key={day} style={{ marginBottom: 12 }}>
            <div className="kpi-label">{day}</div>
            <ul className="interview-list">
              {items.map((r) => (
                <li key={r.interview_id}>
                  <strong>{new Date(r.scheduled_at).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</strong>{' '}
                  {r.candidate} · with {r.interviewer}
                  {r.meeting_link ? (
                    <a href={r.meeting_link} target="_blank" rel="noopener noreferrer">
                      meeting link
                    </a>
                  ) : null}
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
      {others.length > 0 && (
        <div className="card">
          <h2 style={{ marginTop: 0, fontSize: '1.1rem' }}>History</h2>
          <table className="data-table">
            <thead>
              <tr><th>When</th><th>Candidate</th><th>Interviewer</th><th>Status</th></tr>
            </thead>
            <tbody>
              {others.map((r) => (
                <tr key={r.interview_id}>
                  <td>{new Date(r.scheduled_at).toLocaleString()}</td>
                  <td>{r.candidate}</td>
                  <td>{r.interviewer}</td>
                  <td>{r.status}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
