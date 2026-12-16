import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { smartHiringApi } from '../api/client';
import {
  MOCK_CHANGE_EVENTS,
  MOCK_JOBS,
  MOCK_JOB_STATS,
  MOCK_KNOCKED_OUT_ENTRIES,
  MOCK_LEADERBOARD,
} from '../api/mockFixtures';
import type {
  ChangeEvent,
  Decision,
  JobStatsResponse,
  JobView,
  LeaderboardEntry,
  LeaderboardResponse,
} from '../api/types';
import { CandidateDetailsDrawer } from '../components/CandidateDetailsDrawer';
import { JobAnalyticsPanel } from '../components/JobAnalyticsPanel';
import { ScoreBar } from '../components/ScoreBar';
import { StatePanel } from '../components/StatePanel';
import { StatusBadge } from '../components/StatusBadge';
import { useJobStream } from '../hooks/useJobStream';

type DashboardTab = 'leaderboard' | 'analytics';

const DECISIONS: Decision[] = ['NEW', 'SHORTLISTED', 'REJECTED', 'HIRED'];
const PAGE_SIZE = 20;

export function DashboardPage() {
  const { jobId } = useParams();
  const numericJobId = useMemo(() => {
    const parsed = Number.parseInt(jobId ?? '', 10);
    return Number.isFinite(parsed) ? parsed : MOCK_LEADERBOARD.job_id;
  }, [jobId]);

  const [activeTab, setActiveTab] = useState<DashboardTab>('leaderboard');
  const [job, setJob] = useState<JobView | null>(
    () => MOCK_JOBS.find((item) => item.job_id === numericJobId) ?? MOCK_JOBS[0]
  );
  const [leaderboard, setLeaderboard] = useState<LeaderboardResponse>(() => ({
    ...MOCK_LEADERBOARD,
    job_id: numericJobId,
  }));
  const [jobStats, setJobStats] = useState<JobStatsResponse>(() => ({
    ...MOCK_JOB_STATS,
    job_id: numericJobId,
  }));
  const [localEvents, setLocalEvents] = useState<ChangeEvent[]>(MOCK_CHANGE_EVENTS);
  const [selectedEntry, setSelectedEntry] = useState<LeaderboardEntry | null>(null);
  const [liveMode, setLiveMode] = useState<boolean>(false);
  const [loading, setLoading] = useState<boolean>(false);
  const [rescoring, setRescoring] = useState<boolean>(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  const [minScore, setMinScore] = useState<string>('');
  const [decisionFilter, setDecisionFilter] = useState<Decision | 'ALL'>('ALL');
  const [skillFilter, setSkillFilter] = useState<string>('');
  const [includeKnockedOut, setIncludeKnockedOut] = useState<boolean>(false);
  const [showBreakdown, setShowBreakdown] = useState<boolean>(true);
  const [offset, setOffset] = useState<number>(0);

  const loadDashboard = useCallback(async () => {
    setLoading(true);
    try {
      const parsedMin = minScore.trim() ? Number.parseFloat(minScore) : undefined;
      const [jobRes, lbRes, statsRes] = await Promise.all([
        smartHiringApi.getJob(numericJobId),
        smartHiringApi.getLeaderboard(numericJobId, {
          limit: PAGE_SIZE,
          offset,
          min_score: Number.isFinite(parsedMin) ? parsedMin : undefined,
          decision: decisionFilter,
          skill: skillFilter,
          include_knocked_out: includeKnockedOut,
          include_breakdown: true,
        }),
        smartHiringApi.getJobStats(numericJobId).catch(() => null),
      ]);
      setJob(jobRes);
      setLeaderboard(lbRes);
      if (statsRes) setJobStats(statsRes);
      setLiveMode(true);
    } catch {
      setLiveMode(false);
    } finally {
      setLoading(false);
    }
  }, [numericJobId, offset, minScore, decisionFilter, skillFilter, includeKnockedOut]);

  useEffect(() => {
    void loadDashboard();
  }, [loadDashboard]);

  const { status: streamStatus, events: streamEvents } = useJobStream({
    jobId: numericJobId,
    initialSeq: leaderboard.change_seq,
    enabled: liveMode,
    onEvent: () => {
      void loadDashboard();
    },
  });

  const combinedEvents = useMemo(() => {
    const merged = [...streamEvents, ...localEvents];
    const seen = new Set<number>();
    return merged
      .filter((item) => {
        if (seen.has(item.seq)) return false;
        seen.add(item.seq);
        return true;
      })
      .slice(0, 15);
  }, [streamEvents, localEvents]);

  const displayedEntries = useMemo(() => {
    if (liveMode) {
      return leaderboard.entries;
    }
    const pool: LeaderboardEntry[] = includeKnockedOut
      ? [...leaderboard.entries, ...MOCK_KNOCKED_OUT_ENTRIES]
      : leaderboard.entries;
    const parsedMin = minScore.trim() ? Number.parseFloat(minScore) : null;
    const normalizedSkill = skillFilter.trim().toLowerCase();

    return pool.filter((entry) => {
      if (parsedMin !== null && Number.isFinite(parsedMin) && entry.score < parsedMin) {
        return false;
      }
      if (decisionFilter !== 'ALL' && entry.decision !== decisionFilter) {
        return false;
      }
      if (
        normalizedSkill &&
        !(entry.matched_skills ?? []).some((s) => s.toLowerCase().includes(normalizedSkill))
      ) {
        return false;
      }
      return true;
    });
  }, [liveMode, leaderboard.entries, includeKnockedOut, minScore, decisionFilter, skillFilter]);

  async function applyDecisionUpdate(applicationId: string, nextDecision: Decision, notes?: string) {
    setStatusMessage(null);
    if (liveMode) {
      try {
        await smartHiringApi.updateDecision(applicationId, nextDecision, notes);
        await loadDashboard();
        setStatusMessage(`Updated ${applicationId} to ${nextDecision}.`);
      } catch {
        setStatusMessage(`Failed to update decision for ${applicationId}.`);
      }
      return;
    }

    const target = leaderboard.entries.find((item) => item.application_id === applicationId);
    setLeaderboard((prev) => ({
      ...prev,
      change_seq: prev.change_seq + 1,
      entries: prev.entries.map((item) =>
        item.application_id === applicationId ? { ...item, decision: nextDecision } : item
      ),
    }));
    const nextSeq = leaderboard.change_seq + 1;
    setLocalEvents((prev) => [
      {
        seq: nextSeq,
        type: 'DECISION_CHANGED',
        job_id: numericJobId,
        application_id: applicationId,
        name: target?.name,
        decision: nextDecision,
        timestamp: new Date().toISOString(),
      },
      ...prev,
    ]);
    setStatusMessage(`Updated ${applicationId} to ${nextDecision}.`);
  }

  async function handleTriggerRescore() {
    setRescoring(true);
    setStatusMessage(null);
    try {
      if (liveMode) {
        const res = await smartHiringApi.triggerRescore(numericJobId);
        setStatusMessage(
          `Rescore queued for ${res.applications_queued} applications (v${res.version}).`
        );
        await loadDashboard();
      } else {
        setStatusMessage('Rescore triggered (Offline Preview Mode).');
      }
    } catch {
      setStatusMessage('Could not trigger rescore.');
    } finally {
      setRescoring(false);
    }
  }

  const blindReview = job?.blind_review ?? false;

  return (
    <section aria-labelledby="dashboard-heading">
      <div className="page-header-row">
        <div>
          <h1 id="dashboard-heading" style={{ margin: 0, fontSize: '1.5rem' }}>
            Live Ranking Dashboard — Job #{numericJobId}
          </h1>
          <p style={{ margin: '4px 0 0', color: 'var(--text-secondary)' }}>
            {job ? `${job.title} · v${job.version}` : 'Real-time candidate leaderboard'}
            {blindReview ? ' · Blind Review Active' : ''}
          </p>
        </div>
        <div className="header-actions">
          <span className={`sse-pill sse-${liveMode ? streamStatus : 'offline'}`}>
            <span className="pulse-dot" aria-hidden="true" />
            {liveMode
              ? streamStatus === 'connected'
                ? 'SSE Live'
                : 'SSE Reconnecting'
              : 'Offline Preview'}
          </span>
          <Link className="btn btn-secondary" to={`/apply/${numericJobId}`}>
            + Submit CV
          </Link>
          <button
            type="button"
            className="btn btn-primary"
            disabled={rescoring}
            onClick={() => void handleTriggerRescore()}
          >
            {rescoring ? 'Rescoring...' : 'Trigger Rescore'}
          </button>
        </div>
      </div>

      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Received</div>
          <div className="kpi-value">{leaderboard.total_received.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Scored</div>
          <div className="kpi-value">{leaderboard.total_scored.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Ranked</div>
          <div className="kpi-value">{leaderboard.total_ranked.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Change Seq</div>
          <div className="kpi-value">#{leaderboard.change_seq}</div>
        </div>
      </div>

      <div className="tab-switcher" role="tablist" aria-label="Dashboard view">
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'leaderboard'}
          className={`tab-btn ${activeTab === 'leaderboard' ? 'active' : ''}`}
          onClick={() => setActiveTab('leaderboard')}
        >
          Live Leaderboard
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'analytics'}
          className={`tab-btn ${activeTab === 'analytics' ? 'active' : ''}`}
          onClick={() => setActiveTab('analytics')}
        >
          Job Analytics & Histogram
        </button>
      </div>

      {statusMessage && (
        <div className="feedback-banner" role="status">
          {statusMessage}
        </div>
      )}

      {activeTab === 'analytics' ? (
        <JobAnalyticsPanel stats={jobStats} />
      ) : (
        <>
          <div className="card filter-bar" style={{ marginBottom: 20 }}>
            <label className="form-field">
              <span>Min Score</span>
              <input
                type="number"
                aria-label="Min Score"
                min={0}
                max={100}
                placeholder="0"
                value={minScore}
                onChange={(e) => {
                  setMinScore(e.target.value);
                  setOffset(0);
                }}
              />
            </label>
            <label className="form-field">
              <span>Decision</span>
              <select
                aria-label="Filter by Decision"
                value={decisionFilter}
                onChange={(e) => {
                  setDecisionFilter(e.target.value as Decision | 'ALL');
                  setOffset(0);
                }}
              >
                <option value="ALL">All Decisions</option>
                {DECISIONS.map((d) => (
                  <option key={d} value={d}>
                    {d}
                  </option>
                ))}
              </select>
            </label>
            <label className="form-field">
              <span>Skill Filter</span>
              <input
                type="text"
                aria-label="Filter by Skill"
                placeholder="e.g. kafka"
                value={skillFilter}
                onChange={(e) => {
                  setSkillFilter(e.target.value);
                  setOffset(0);
                }}
              />
            </label>
            <div className="filter-toggles">
              <label className="checkbox-label">
                <input
                  type="checkbox"
                  checked={includeKnockedOut}
                  onChange={(e) => {
                    setIncludeKnockedOut(e.target.checked);
                    setOffset(0);
                  }}
                />
                <span>Include Knocked-Out</span>
              </label>
              <label className="checkbox-label">
                <input
                  type="checkbox"
                  checked={showBreakdown}
                  onChange={(e) => setShowBreakdown(e.target.checked)}
                />
                <span>Show Breakdown</span>
              </label>
            </div>
          </div>

          <div className="dashboard-grid">
            <div className="card">
              <div className="form-section-header" style={{ marginBottom: 14 }}>
                <h2 style={{ margin: 0, fontSize: '1.1rem' }}>Top Ranked Candidates</h2>
                <span style={{ fontSize: '0.82rem', color: 'var(--text-muted)' }}>
                  Showing {displayedEntries.length} candidates
                </span>
              </div>

              {loading ? (
                <StatePanel variant="loading" title="Refreshing leaderboard..." />
              ) : displayedEntries.length === 0 ? (
                <StatePanel
                  variant="empty"
                  title="No candidates match current filters"
                  description="Adjust Min Score, Decision, or Skill filters to see ranked candidates."
                />
              ) : (
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Rank</th>
                      <th>Candidate</th>
                      <th>Score & Breakdown</th>
                      <th>Decision</th>
                    </tr>
                  </thead>
                  <tbody>
                    {displayedEntries.map((entry) => {
                      const displayName = blindReview
                        ? `Candidate ${entry.application_id}`
                        : entry.name;
                      return (
                        <tr key={entry.application_id}>
                          <td>
                            {entry.rank === null ? (
                              <StatusBadge label="KNOCKED_OUT" />
                            ) : (
                              <strong>#{entry.rank}</strong>
                            )}
                          </td>
                          <td>
                            <strong>{displayName}</strong>
                            <div style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                              <code>{entry.application_id}</code> · v{entry.scored_version}
                            </div>
                            {entry.matched_skills && entry.matched_skills.length > 0 && (
                              <div className="skill-chips">
                                {entry.matched_skills.map((skill) => (
                                  <span key={skill} className="skill-chip">
                                    {skill}
                                  </span>
                                ))}
                              </div>
                            )}
                          </td>
                          <td>
                            <ScoreBar score={entry.score} />
                            {showBreakdown && entry.breakdown && (
                              <div className="breakdown-pills">
                                <span>S:{entry.breakdown.skills}</span>
                                <span>E:{entry.breakdown.experience}</span>
                                <span>Ed:{entry.breakdown.education}</span>
                                <span>T:{entry.breakdown.text_similarity}</span>
                              </div>
                            )}
                          </td>
                          <td>
                            <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                              <StatusBadge label={entry.decision} />
                              <select
                                className="decision-select"
                                aria-label={`Decision for ${displayName}`}
                                value={entry.decision}
                                onChange={(e) =>
                                  void applyDecisionUpdate(
                                    entry.application_id,
                                    e.target.value as Decision
                                  )
                                }
                              >
                                {DECISIONS.map((d) => (
                                  <option key={d} value={d}>
                                    {d}
                                  </option>
                                ))}
                              </select>
                              <button
                                type="button"
                                className="btn btn-secondary"
                                style={{ padding: '4px 10px', fontSize: '0.78rem' }}
                                onClick={() => setSelectedEntry(entry)}
                              >
                                Details
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              )}

              <div className="pagination-row">
                <button
                  type="button"
                  className="btn btn-secondary"
                  disabled={offset === 0}
                  onClick={() => setOffset((prev) => Math.max(0, prev - PAGE_SIZE))}
                >
                  Previous
                </button>
                <button
                  type="button"
                  className="btn btn-secondary"
                  disabled={displayedEntries.length < PAGE_SIZE}
                  onClick={() => setOffset((prev) => prev + PAGE_SIZE)}
                >
                  Next
                </button>
              </div>
            </div>

            <aside className="card" aria-label="Live Change Feed">
              <div className="form-section-header" style={{ marginBottom: 12 }}>
                <h2 style={{ margin: 0, fontSize: '1.05rem' }}>Live Change Feed</h2>
                <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>SSE Stream</span>
              </div>
              <ul className="change-feed-list">
                {combinedEvents.map((event) => (
                  <li key={`${event.seq}-${event.type}`} className="change-feed-item">
                    <div className="form-section-header">
                      <StatusBadge label={event.type} />
                      <code style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>
                        #{event.seq}
                      </code>
                    </div>
                    <div style={{ fontSize: '0.86rem', marginTop: 4 }}>
                      {event.name ? <strong>{event.name}</strong> : null}{' '}
                      {event.new_rank ? `→ Rank #${event.new_rank}` : ''}
                      {event.decision ? `→ ${event.decision}` : ''}
                      {event.score !== undefined ? ` (${event.score.toFixed(1)})` : ''}
                    </div>
                  </li>
                ))}
              </ul>
            </aside>
          </div>
        </>
      )}

      {selectedEntry && (
        <CandidateDetailsDrawer
          entry={selectedEntry}
          liveMode={liveMode}
          onClose={() => setSelectedEntry(null)}
          onDecisionSaved={async (appId, dec, notes) => {
            await applyDecisionUpdate(appId, dec, notes);
          }}
        />
      )}
    </section>
  );
}
