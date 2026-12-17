import { useEffect, useState, type FormEvent } from 'react';
import { describeApiError, isAbortError, smartHiringApi } from '../api/client';
import type { ApplicationDetailResponse, Decision, LeaderboardEntry } from '../api/types';
import { InterviewsPanel } from './InterviewsPanel';
import { ScoreBar } from './ScoreBar';
import { StatePanel } from './StatePanel';
import { StatusBadge } from './StatusBadge';

interface CandidateDetailsDrawerProps {
  entry: LeaderboardEntry;
  blindReview: boolean;
  onClose: () => void;
  /** Must reject when the backend rejects, so the drawer never shows a false success. */
  onDecisionSaved: (applicationId: string, decision: Decision, note: string) => Promise<void>;
}

const DECISIONS: Decision[] = ['NEW', 'SHORTLISTED', 'REJECTED', 'HIRED'];

function fmt(value: number | null | undefined): string {
  return typeof value === 'number' ? value.toFixed(1) : '—';
}

export function CandidateDetailsDrawer({
  entry,
  blindReview,
  onClose,
  onDecisionSaved,
}: CandidateDetailsDrawerProps) {
  const [detail, setDetail] = useState<ApplicationDetailResponse | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [decision, setDecision] = useState<Decision>(entry.decision);
  const [note, setNote] = useState<string>('');
  const [saving, setSaving] = useState<boolean>(false);
  const [saveResult, setSaveResult] = useState<{ ok: boolean; message: string } | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setDetail(null);
    setLoadError(null);
    setDecision(entry.decision);
    setNote('');
    setSaveResult(null);
    smartHiringApi
      .getApplication(entry.application_id, controller.signal)
      .then((res) => {
        if (controller.signal.aborted) return;
        setDetail(res);
        setDecision(res.decision);
      })
      .catch((err) => {
        if (isAbortError(err) || controller.signal.aborted) return;
        setLoadError(describeApiError(err, 'Could not load this application.'));
      });
    return () => controller.abort();
  }, [entry.application_id, entry.decision, reloadKey]);

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') onClose();
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  async function handleSave(event: FormEvent) {
    event.preventDefault();
    setSaving(true);
    setSaveResult(null);
    try {
      await onDecisionSaved(entry.application_id, decision, note.trim());
      setDetail((prev) => (prev ? { ...prev, decision } : prev));
      setSaveResult({ ok: true, message: `Decision saved: ${decision}.` });
    } catch (err) {
      setSaveResult({ ok: false, message: `Not saved: ${describeApiError(err)}` });
    } finally {
      setSaving(false);
    }
  }

  const title = blindReview ? `Candidate ${entry.application_id}` : (detail?.candidate.name ?? entry.name);
  const rank = detail ? detail.rank : entry.rank;

  return (
    <div className="drawer-backdrop" role="presentation" onClick={onClose}>
      <div
        className="drawer-panel"
        role="dialog"
        aria-modal="true"
        aria-labelledby="candidate-drawer-title"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="modal-header">
          <div>
            <h2 id="candidate-drawer-title" style={{ margin: 0, fontSize: '1.25rem' }}>
              {title}
            </h2>
            <code style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
              {entry.application_id} · {rank ? `Rank #${rank}` : 'Not ranked'}
            </code>
          </div>
          <button type="button" className="btn btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>

        {loadError ? (
          <StatePanel
            variant="error"
            title="Application details unavailable"
            description={loadError}
            onRetry={() => setReloadKey((k) => k + 1)}
          />
        ) : !detail ? (
          <StatePanel variant="loading" title="Loading application..." />
        ) : (
          <>
            {!blindReview && (
              <div className="drawer-section">
                <div className="form-grid">
                  <div>
                    <div className="kpi-label">Email</div>
                    <div>{detail.candidate.email}</div>
                  </div>
                  <div>
                    <div className="kpi-label">Location & Phone</div>
                    <div>
                      {detail.candidate.location ?? 'Not specified'}
                      {detail.candidate.phone ? ` · ${detail.candidate.phone}` : ''}
                    </div>
                  </div>
                </div>
              </div>
            )}
            <div className="drawer-section">
              <div className="form-grid">
                <div>
                  <div className="kpi-label">Experience</div>
                  <div>{detail.years_experience ?? '—'} years</div>
                </div>
                <div>
                  <div className="kpi-label">Education</div>
                  <div>{detail.education ?? '—'}</div>
                </div>
              </div>
            </div>

            <div className="drawer-section">
              <div className="form-section-header" style={{ marginBottom: 10 }}>
                <strong>Score Breakdown</strong>
                <StatusBadge label={detail.knocked_out ? 'KNOCKED_OUT' : detail.processing_status} />
              </div>
              {detail.score !== null ? (
                <>
                  <div style={{ marginBottom: 12 }}>
                    <ScoreBar score={detail.score} />
                  </div>
                  <div className="breakdown-detail-list">
                    <div className="weight-summary-row">
                      <span>Skills</span>
                      <strong>{fmt(detail.breakdown?.skills)}</strong>
                    </div>
                    <div className="weight-summary-row">
                      <span>Experience</span>
                      <strong>{fmt(detail.breakdown?.experience)}</strong>
                    </div>
                    <div className="weight-summary-row">
                      <span>Education</span>
                      <strong>{fmt(detail.breakdown?.education)}</strong>
                    </div>
                    <div className="weight-summary-row">
                      <span>Text Similarity</span>
                      <strong>{fmt(detail.breakdown?.text_similarity)}</strong>
                    </div>
                  </div>
                </>
              ) : (
                <p style={{ color: 'var(--text-muted)' }}>
                  {detail.processing_status === 'FAILED'
                    ? 'Scoring failed for this application (for example an unreadable CV file).'
                    : 'Scoring is still in progress.'}
                </p>
              )}
            </div>

            <div className="drawer-section">
              <strong style={{ display: 'block', marginBottom: 8 }}>Skills Match</strong>
              <div className="skill-chips">
                {(detail.matched_skills ?? []).map((skill) => (
                  <span key={`m-${skill}`} className="skill-chip chip-matched">
                    ✓ {skill}
                  </span>
                ))}
                {(detail.missing_skills ?? []).map((skill) => (
                  <span key={`x-${skill}`} className="skill-chip chip-missing">
                    ✕ {skill}
                  </span>
                ))}
                {(detail.matched_skills ?? []).length + (detail.missing_skills ?? []).length === 0 && (
                  <span style={{ color: 'var(--text-muted)' }}>No skill data yet.</span>
                )}
              </div>
            </div>
          </>
        )}

        {detail && <InterviewsPanel applicationId={detail.application_id} />}

        <form onSubmit={handleSave} className="drawer-section modal-form">
          <strong>Recruiter Decision & Note</strong>
          {saveResult && (
            <div className={saveResult.ok ? 'feedback-banner' : 'form-alert'} role={saveResult.ok ? 'status' : 'alert'}>
              {saveResult.message}
            </div>
          )}
          <label className="form-field">
            <span>Decision</span>
            <select
              aria-label="Drawer Decision"
              value={decision}
              onChange={(e) => setDecision(e.target.value as Decision)}
            >
              {DECISIONS.map((d) => (
                <option key={d} value={d}>
                  {d}
                </option>
              ))}
            </select>
          </label>
          <label className="form-field">
            <span>Recruiter Note</span>
            <textarea
              rows={3}
              aria-label="Recruiter Note"
              maxLength={2000}
              value={note}
              onChange={(e) => setNote(e.target.value)}
              placeholder="Add interview feedback or shortlist notes..."
            />
          </label>
          <div className="modal-footer">
            <button type="submit" className="btn btn-primary" disabled={saving}>
              {saving ? 'Saving...' : 'Save Decision'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
