import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { describeApiError, smartHiringApi } from '../api/client';
import type { Interview } from '../api/types';
import { useNotifications } from '../ui/notifications';

function toLocalInput(iso: string): string {
  const d = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** Interviews and candidate tracking link for one application (persisted by the backend). */
export function InterviewsPanel({ applicationId }: { applicationId: string }) {
  const { notify } = useNotifications();
  const [items, setItems] = useState<Interview[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [interviewer, setInterviewer] = useState('');
  const [when, setWhen] = useState('');
  const [link, setLink] = useState('');
  const [busy, setBusy] = useState(false);
  const [editing, setEditing] = useState<string | null>(null);
  const [editWhen, setEditWhen] = useState('');
  const [trackingUrl, setTrackingUrl] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      const res = await smartHiringApi.listInterviews(applicationId);
      setItems(res.interviews);
      setError(null);
    } catch (err) {
      setError(describeApiError(err, 'Could not load interviews.'));
    }
  }, [applicationId]);

  useEffect(() => {
    void load();
  }, [load]);

  async function schedule(event: FormEvent) {
    event.preventDefault();
    if (!interviewer.trim() || !when) {
      setError('Interviewer and date/time are required.');
      return;
    }
    setBusy(true);
    try {
      await smartHiringApi.scheduleInterview(applicationId, {
        interviewer: interviewer.trim(),
        scheduled_at: new Date(when).toISOString(),
        meeting_link: link.trim() || undefined,
      });
      notify(`Interview scheduled for ${applicationId}`, 'success');
      setInterviewer('');
      setWhen('');
      setLink('');
      await load();
    } catch (err) {
      setError(describeApiError(err, 'Could not schedule the interview.'));
    } finally {
      setBusy(false);
    }
  }

  async function update(id: string, body: { status?: string; scheduled_at?: string }) {
    setBusy(true);
    try {
      await smartHiringApi.updateInterview(id, body);
      setEditing(null);
      await load();
    } catch (err) {
      setError(describeApiError(err, 'Could not update the interview.'));
    } finally {
      setBusy(false);
    }
  }

  async function createTrackingLink() {
    try {
      const res = await smartHiringApi.issueStatusLink(applicationId);
      const url = `${window.location.origin}/track/${res.token}`;
      setTrackingUrl(url);
      try {
        await navigator.clipboard?.writeText(url);
        notify('Tracking link copied to clipboard', 'success');
      } catch {
        // clipboard not permitted: the link is shown for manual copy
      }
    } catch (err) {
      setError(describeApiError(err, 'Could not create a tracking link.'));
    }
  }

  return (
    <div className="drawer-section">
      <strong style={{ display: 'block', marginBottom: 8 }}>Interviews</strong>
      {error && (
        <div className="form-alert" role="alert">
          {error}
        </div>
      )}
      {items === null ? (
        <p className="muted">Loading…</p>
      ) : items.length === 0 ? (
        <p className="muted">No interviews yet.</p>
      ) : (
        <ul className="interview-list">
          {items.map((i) => (
            <li key={i.interview_id}>
              <div>
                <strong>{new Date(i.scheduled_at).toLocaleString()}</strong> · {i.interviewer}{' '}
                <span className={`badge badge-${i.status.toLowerCase()}`}>{i.status}</span>
              </div>
              {editing === i.interview_id ? (
                <div className="row-actions">
                  <input
                    type="datetime-local"
                    aria-label="New date and time"
                    value={editWhen}
                    onChange={(e) => setEditWhen(e.target.value)}
                  />
                  <button
                    type="button"
                    className="btn btn-primary"
                    disabled={busy || !editWhen}
                    onClick={() => void update(i.interview_id, { scheduled_at: new Date(editWhen).toISOString(), status: 'SCHEDULED' })}
                  >
                    Save
                  </button>
                  <button type="button" className="btn btn-secondary" onClick={() => setEditing(null)}>
                    Cancel
                  </button>
                </div>
              ) : (
                i.status === 'SCHEDULED' && (
                  <div className="row-actions">
                    <button
                      type="button"
                      className="btn btn-secondary"
                      onClick={() => {
                        setEditing(i.interview_id);
                        setEditWhen(toLocalInput(i.scheduled_at));
                      }}
                    >
                      Reschedule
                    </button>
                    <button type="button" className="btn btn-secondary" disabled={busy} onClick={() => void update(i.interview_id, { status: 'COMPLETED' })}>
                      Mark completed
                    </button>
                    <button type="button" className="btn btn-danger" disabled={busy} onClick={() => void update(i.interview_id, { status: 'CANCELLED' })}>
                      Cancel interview
                    </button>
                  </div>
                )
              )}
            </li>
          ))}
        </ul>
      )}
      <form className="modal-form" onSubmit={schedule} aria-label="Schedule interview">
        <div className="form-grid">
          <label className="form-field">
            <span>Interviewer</span>
            <input value={interviewer} maxLength={120} onChange={(e) => setInterviewer(e.target.value)} />
          </label>
          <label className="form-field">
            <span>Date & time</span>
            <input type="datetime-local" value={when} onChange={(e) => setWhen(e.target.value)} />
          </label>
        </div>
        <label className="form-field">
          <span>Meeting link (optional)</span>
          <input type="url" placeholder="https://…" value={link} onChange={(e) => setLink(e.target.value)} />
        </label>
        <div className="row-actions">
          <button type="submit" className="btn btn-primary" disabled={busy}>
            Schedule interview
          </button>
          <button type="button" className="btn btn-secondary" onClick={() => void createTrackingLink()}>
            Create candidate tracking link
          </button>
        </div>
        {trackingUrl && (
          <p style={{ fontSize: '0.82rem', wordBreak: 'break-all' }}>
            Tracking link (share with the candidate): <a href={trackingUrl}>{trackingUrl}</a>
          </p>
        )}
      </form>
    </div>
  );
}
