import { useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { ApiClientError, describeApiError, smartHiringApi } from '../api/client';
import type { TrackingView } from '../api/types';
import { StatePanel } from '../components/StatePanel';

/** Candidate-facing status page reached through a private tracking link. Shows only the candidate's own progress. */
export function TrackStatusPage() {
  const { token } = useParams();
  const [view, setView] = useState<TrackingView | null>(null);
  const [error, setError] = useState<{ notFound: boolean; message: string } | null>(null);

  useEffect(() => {
    if (!token) return;
    const c = new AbortController();
    smartHiringApi
      .trackApplication(token, c.signal)
      .then((v) => setView(v))
      .catch((err) => {
        if (c.signal.aborted) return;
        setError({
          notFound: err instanceof ApiClientError && err.status === 404,
          message: describeApiError(err, 'Could not load your application status.'),
        });
      });
    return () => c.abort();
  }, [token]);

  if (error) {
    return error.notFound ? (
      <StatePanel
        variant="error"
        title="This tracking link is invalid or has expired"
        description="Please use the latest link you received, or contact the recruiter."
      />
    ) : (
      <StatePanel variant="error" title="Status unavailable" description={error.message} />
    );
  }
  if (!view) return <StatePanel variant="loading" title="Loading your application status..." />;

  return (
    <section aria-labelledby="track-heading" className="track-page">
      <h1 id="track-heading" style={{ fontSize: '1.5rem', margin: 0 }}>
        Your application
      </h1>
      <p className="muted">
        {view.job_title} · reference <code>{view.application_id}</code>
        {view.job_status === 'CLOSED' ? ' · this position is now closed to new applicants' : ''}
      </p>
      <div className="card">
        <div className="kpi-label">Current status</div>
        <div className="kpi-value" style={{ fontSize: '1.4rem' }}>
          {view.stage}
        </div>
      </div>
      <ol className="timeline" aria-label="Application progress">
        {view.timeline.map((s) => (
          <li key={s.key} className={s.done ? 'done' : ''}>
            <span className="timeline-dot" aria-hidden="true" />
            <div>
              <strong>{s.label}</strong>
              <div className="muted" style={{ fontSize: '0.8rem' }}>
                {s.done ? (s.at ? new Date(s.at).toLocaleString() : 'Done') : 'Pending'}
              </div>
            </div>
          </li>
        ))}
      </ol>
      {view.interviews.length > 0 && (
        <div className="card">
          <h2 style={{ fontSize: '1.05rem', marginTop: 0 }}>Interviews</h2>
          <ul>
            {view.interviews.map((i) => (
              <li key={i.scheduled_at}>
                {new Date(i.scheduled_at).toLocaleString()} — {i.status.toLowerCase()}
                {i.meeting_link && i.status === 'SCHEDULED' ? (
                  <>
                    {' '}
                    · <a href={i.meeting_link} target="_blank" rel="noopener noreferrer">meeting link</a>
                  </>
                ) : null}
              </li>
            ))}
          </ul>
        </div>
      )}
      <p className="muted" style={{ fontSize: '0.8rem' }}>Last checked {new Date(view.checked_at).toLocaleString()}.</p>
    </section>
  );
}
