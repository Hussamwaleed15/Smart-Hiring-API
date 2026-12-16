import { useEffect, useState, type FormEvent } from 'react';
import { smartHiringApi } from '../api/client';
import { MOCK_APPLICATION_DETAILS } from '../api/mockFixtures';
import type { ApplicationDetailResponse, Decision, LeaderboardEntry } from '../api/types';
import { ScoreBar } from './ScoreBar';
import { StatusBadge } from './StatusBadge';

interface CandidateDetailsDrawerProps {
  entry: LeaderboardEntry;
  liveMode: boolean;
  onClose: () => void;
  onDecisionSaved: (applicationId: string, decision: Decision, notes: string) => Promise<void>;
}

const DECISIONS: Decision[] = ['NEW', 'SHORTLISTED', 'REJECTED', 'HIRED'];

function buildFallbackDetail(entry: LeaderboardEntry): ApplicationDetailResponse {
  const fixture = MOCK_APPLICATION_DETAILS[entry.application_id];
  if (fixture) {
    return { ...fixture, decision: entry.decision };
  }
  return {
    application_id: entry.application_id,
    job_id: 2001,
    candidate: {
      name: entry.name,
      email: `${entry.application_id}@example.com`,
    },
    cv_text: 'Full CV text will load from the backend when connected.',
    skills: entry.matched_skills ?? [],
    years_experience: 4,
    education: 'BACHELOR',
    score: entry.score,
    rank: entry.rank,
    knocked_out: entry.rank === null,
    knockout_reasons: entry.rank === null ? ['Missing required must-have skill'] : [],
    breakdown: entry.breakdown ?? { skills: 0, experience: 0, education: 0, text_similarity: 0 },
    matched_skills: entry.matched_skills ?? [],
    missing_skills: entry.missing_skills ?? [],
    decision: entry.decision,
    notes: '',
    processing_status: 'SCORED',
    scored_version: entry.scored_version,
    applied_at: new Date().toISOString(),
  };
}

export function CandidateDetailsDrawer({
  entry,
  liveMode,
  onClose,
  onDecisionSaved,
}: CandidateDetailsDrawerProps) {
  const [detail, setDetail] = useState<ApplicationDetailResponse>(() => buildFallbackDetail(entry));
  const [decision, setDecision] = useState<Decision>(entry.decision);
  const [notes, setNotes] = useState<string>(detail.notes ?? '');
  const [saving, setSaving] = useState<boolean>(false);

  useEffect(() => {
    let active = true;
    const fallback = buildFallbackDetail(entry);
    setDetail(fallback);
    setDecision(entry.decision);
    setNotes(fallback.notes ?? '');

    if (!liveMode) return;
    smartHiringApi
      .getApplication(entry.application_id)
      .then((res) => {
        if (!active) return;
        setDetail(res);
        setDecision(res.decision);
        setNotes(res.notes ?? '');
      })
      .catch(() => {
        return;
      });
    return () => {
      active = false;
    };
  }, [entry, liveMode]);

  async function handleSave(event: FormEvent) {
    event.preventDefault();
    setSaving(true);
    try {
      await onDecisionSaved(detail.application_id, decision, notes.trim());
      setDetail((prev) => ({ ...prev, decision, notes: notes.trim() }));
    } finally {
      setSaving(false);
    }
  }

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
              {detail.candidate.name}
            </h2>
            <code style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
              {detail.application_id} · Rank {detail.rank ? `#${detail.rank}` : 'KNOCKED_OUT'}
            </code>
          </div>
          <button type="button" className="btn btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>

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
            <div>
              <div className="kpi-label">Experience</div>
              <div>{detail.years_experience} years</div>
            </div>
            <div>
              <div className="kpi-label">Education</div>
              <div>{detail.education}</div>
            </div>
          </div>
        </div>

        <div className="drawer-section">
          <div className="form-section-header" style={{ marginBottom: 10 }}>
            <strong>Score Breakdown</strong>
            <StatusBadge label={detail.processing_status} />
          </div>
          <div style={{ marginBottom: 12 }}>
            <ScoreBar score={detail.score} />
          </div>
          <div className="breakdown-detail-list">
            <div className="weight-summary-row">
              <span>Skills</span>
              <strong>{detail.breakdown.skills.toFixed(1)}</strong>
            </div>
            <div className="weight-summary-row">
              <span>Experience</span>
              <strong>{detail.breakdown.experience.toFixed(1)}</strong>
            </div>
            <div className="weight-summary-row">
              <span>Education</span>
              <strong>{detail.breakdown.education.toFixed(1)}</strong>
            </div>
            <div className="weight-summary-row">
              <span>Text Similarity</span>
              <strong>{detail.breakdown.text_similarity.toFixed(1)}</strong>
            </div>
          </div>
        </div>

        <div className="drawer-section">
          <strong style={{ display: 'block', marginBottom: 8 }}>Skills Match</strong>
          <div className="skill-chips">
            {detail.matched_skills.map((skill) => (
              <span key={`m-${skill}`} className="skill-chip chip-matched">
                ✓ {skill}
              </span>
            ))}
            {detail.missing_skills.map((skill) => (
              <span key={`x-${skill}`} className="skill-chip chip-missing">
                ✕ {skill}
              </span>
            ))}
          </div>
        </div>

        <div className="drawer-section">
          <strong style={{ display: 'block', marginBottom: 8 }}>Extracted CV Text</strong>
          <pre className="cv-preview-box">{detail.cv_text}</pre>
        </div>

        <form onSubmit={handleSave} className="drawer-section modal-form">
          <strong>Recruiter Decision & Notes</strong>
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
            <span>Recruiter Notes</span>
            <textarea
              rows={3}
              aria-label="Recruiter Notes"
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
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
