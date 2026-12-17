import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { describeApiError, isAbortError, smartHiringApi } from '../api/client';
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
import { JobInterviewsPanel } from '../components/JobInterviewsPanel';
import { WebhooksPanel } from '../components/WebhooksPanel';
import { downloadBlob, toCsv, toXlsx, type Table } from '../lib/exporters';
import { useNotifications } from '../ui/notifications';

type DashboardTab = 'leaderboard' | 'analytics' | 'interviews' | 'webhooks';

const DECISIONS: Decision[] = ['NEW', 'SHORTLISTED', 'REJECTED', 'HIRED'];
const PAGE_SIZE = 20;
const STREAM_REFRESH_DEBOUNCE_MS = 400;

function describeEvent(event: ChangeEvent): string {
  switch (event.type) {
    case 'APPLICATION_SCORED':
      return event.knocked_out
        ? `${event.application_id} knocked out`
        : `${event.application_id} scored ${event.score?.toFixed(1) ?? '—'} → rank #${event.rank ?? '—'}`;
    case 'TOP_CHANGED':
      return event.top && event.top.length > 0
        ? `Top: ${event.top[0].name} (${event.top[0].score.toFixed(1)})`
        : 'Top candidates changed';
    case 'DECISION_CHANGED':
      return `${event.application_id} → ${event.decision}`;
    case 'JOB_UPDATED':
      return `Requirements updated (v${event.version})`;
    case 'RESCORE_COMPLETED':
      return `Rescore completed: ${event.rescored ?? 0} applications (v${event.version})`;
    case 'JOB_CLOSED':
      return 'Job closed';
    default:
      return '';
  }
}

export function DashboardPage() {
  const { jobId } = useParams();
  const numericJobId = useMemo(() => {
    const parsed = Number.parseInt(jobId ?? '', 10);
    return Number.isFinite(parsed) && parsed > 0 ? parsed : null;
  }, [jobId]);

  const [activeTab, setActiveTab] = useState<DashboardTab>('leaderboard');
  const navigate = useNavigate();
  const { notify } = useNotifications();
  const [compareIds, setCompareIds] = useState<string[]>([]);
  const [exporting, setExporting] = useState(false);
  const [job, setJob] = useState<JobView | null>(null);
  const [leaderboard, setLeaderboard] = useState<LeaderboardResponse | null>(null);
  const [jobStats, setJobStats] = useState<JobStatsResponse | null>(null);
  const [statsError, setStatsError] = useState<string | null>(null);
  const [selectedEntry, setSelectedEntry] = useState<LeaderboardEntry | null>(null);
  const [loading, setLoading] = useState<boolean>(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [rescoring, setRescoring] = useState<boolean>(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [pendingDecision, setPendingDecision] = useState<string | null>(null);

  const [minScore, setMinScore] = useState<string>('');
  const [decisionFilter, setDecisionFilter] = useState<Decision | 'ALL'>('ALL');
  const [skillFilter, setSkillFilter] = useState<string>('');
  const [includeKnockedOut, setIncludeKnockedOut] = useState<boolean>(false);
  const [showBreakdown, setShowBreakdown] = useState<boolean>(true);
  const [offset, setOffset] = useState<number>(0);

  // Only the most recent load may write state: older responses are aborted and ignored.
  const loadControllerRef = useRef<AbortController | null>(null);

  const loadDashboard = useCallback(
    async (options: { quiet?: boolean } = {}) => {
      if (numericJobId === null) return;
      loadControllerRef.current?.abort();
      const controller = new AbortController();
      loadControllerRef.current = controller;
      if (!options.quiet) setLoading(true);
      try {
        const parsedMin = minScore.trim() ? Number.parseFloat(minScore) : undefined;
        const [jobRes, lbRes] = await Promise.all([
          smartHiringApi.getJob(numericJobId, controller.signal),
          smartHiringApi.getLeaderboard(
            numericJobId,
            {
              limit: PAGE_SIZE,
              offset,
              min_score: parsedMin !== undefined && Number.isFinite(parsedMin) ? parsedMin : undefined,
              decision: decisionFilter,
              skill: skillFilter,
              include_knocked_out: includeKnockedOut,
              include_breakdown: true,
            },
            controller.signal
          ),
        ]);
        if (controller.signal.aborted) return;
        setJob(jobRes);
        setLeaderboard(lbRes);
        setLoadError(null);
      } catch (err) {
        if (isAbortError(err) || controller.signal.aborted) return;
        setLoadError(describeApiError(err, 'Could not load the leaderboard.'));
      } finally {
        if (loadControllerRef.current === controller) setLoading(false);
      }

      try {
        const statsRes = await smartHiringApi.getJobStats(numericJobId, controller.signal);
        if (controller.signal.aborted) return;
        setJobStats(statsRes);
        setStatsError(null);
      } catch (err) {
        if (isAbortError(err) || controller.signal.aborted) return;
        setStatsError(describeApiError(err, 'Could not load job analytics.'));
      }
    },
    [numericJobId, offset, minScore, decisionFilter, skillFilter, includeKnockedOut]
  );

  useEffect(() => {
    void loadDashboard();
    return () => loadControllerRef.current?.abort();
  }, [loadDashboard]);

  // A new job must never show the previous job's data.
  useEffect(() => {
    setJob(null);
    setLeaderboard(null);
    setJobStats(null);
    setSelectedEntry(null);
    setOffset(0);
    setStatusMessage(null);
  }, [numericJobId]);

  // Coalesce bursts of stream events into one quiet refresh.
  const refreshTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const scheduleRefresh = useCallback(() => {
    if (refreshTimerRef.current) clearTimeout(refreshTimerRef.current);
    refreshTimerRef.current = setTimeout(() => {
      refreshTimerRef.current = null;
      void loadDashboard({ quiet: true });
    }, STREAM_REFRESH_DEBOUNCE_MS);
  }, [loadDashboard]);
  useEffect(
    () => () => {
      if (refreshTimerRef.current) clearTimeout(refreshTimerRef.current);
    },
    []
  );

  const onStreamEvent = useCallback(
    (event: ChangeEvent) => {
      scheduleRefresh();
      const key = `${numericJobId}:${event.seq}`;
      switch (event.type) {
        case 'DECISION_CHANGED':
          notify(`${event.application_id} → ${event.decision}`, event.decision === 'REJECTED' ? 'warning' : 'success', key);
          break;
        case 'TOP_CHANGED':
          if (event.top && event.top[0]) notify(`Top candidate: ${event.top[0].name} (${event.top[0].score.toFixed(1)})`, 'info', key);
          break;
        case 'RESCORE_COMPLETED':
          notify(`Rescore completed (v${event.version})`, 'success', key);
          break;
        case 'JOB_UPDATED':
          notify(`Job requirements updated (v${event.version})`, 'info', key);
          break;
        case 'JOB_CLOSED':
          notify(`Job #${numericJobId} closed`, 'warning', key);
          break;
        default:
          break; // APPLICATION_SCORED is too frequent for a notification; the leaderboard refreshes instead
      }
    },
    [scheduleRefresh, notify, numericJobId]
  );

  const {
    status: streamStatus,
    events: streamEvents,
    stats: streamStats,
  } = useJobStream({
    jobId: numericJobId ?? 0,
    initialSeq: leaderboard?.change_seq ?? 0,
    enabled: numericJobId !== null && leaderboard !== null,
    onEvent: onStreamEvent,
  });

  const wasConnected = useRef(false);
  useEffect(() => {
    if (streamStatus === 'connected') {
      if (wasConnected.current === false && leaderboard) wasConnected.current = true;
    } else if (streamStatus === 'reconnecting' && wasConnected.current) {
      notify('Live connection interrupted — reconnecting…', 'danger', `conn-${Date.now()}`);
      wasConnected.current = false;
    }
  }, [streamStatus, notify, leaderboard]);

  // The backend emits TOP_CHANGED only when the top-N changes; candidates scored below the top-N
  // are picked up through the 1 s STATS counter instead (debounced, so at most ~2 refreshes/s).
  const lastScoredRef = useRef<number | null>(null);
  useEffect(() => {
    const scored = streamStats?.scored;
    if (scored === undefined) return;
    if (lastScoredRef.current !== null && scored > lastScoredRef.current) scheduleRefresh();
    lastScoredRef.current = scored;
  }, [streamStats?.scored, scheduleRefresh]);
  useEffect(() => {
    lastScoredRef.current = null;
  }, [numericJobId]);

  const entries = leaderboard?.entries ?? [];
  const pageTotal = leaderboard
    ? includeKnockedOut
      ? leaderboard.total_scored
      : leaderboard.total_ranked
    : 0;
  const hasNextPage = leaderboard !== null && offset + entries.length < pageTotal && entries.length === PAGE_SIZE;

  async function buildExportTable(onlySelected: boolean): Promise<Table> {
    const parsedMin = minScore.trim() ? Number.parseFloat(minScore) : undefined;
    const all = await smartHiringApi.getLeaderboard(numericJobId!, {
      limit: 500,
      offset: 0,
      min_score: parsedMin !== undefined && Number.isFinite(parsedMin) ? parsedMin : undefined,
      decision: decisionFilter,
      skill: skillFilter,
      include_knocked_out: includeKnockedOut,
      include_breakdown: true,
    });
    const rows = (onlySelected ? all.entries.filter((e) => compareIds.includes(e.application_id)) : all.entries).map((e) => [
      e.rank ?? 'KO',
      blindReview ? `Candidate ${e.application_id}` : e.name,
      e.application_id,
      e.score,
      e.breakdown?.skills ?? '',
      e.breakdown?.experience ?? '',
      e.breakdown?.education ?? '',
      e.breakdown?.text_similarity ?? '',
      (e.matched_skills ?? []).join(' '),
      (e.missing_skills ?? []).join(' '),
      e.decision,
    ]);
    return {
      headers: ['Rank', 'Candidate', 'Application ID', 'Score', 'Skills', 'Experience', 'Education', 'Text similarity', 'Matched skills', 'Missing skills', 'Decision'],
      rows,
    };
  }

  async function handleExport(format: 'csv' | 'xlsx', onlySelected = false) {
    if (numericJobId === null) return;
    setExporting(true);
    try {
      const table = await buildExportTable(onlySelected);
      const base = `job-${numericJobId}-${onlySelected ? 'selected' : 'ranking'}`;
      if (format === 'csv') downloadBlob(toCsv(table), `${base}.csv`, 'text/csv;charset=utf-8');
      else
        downloadBlob(toXlsx(table, `Job ${numericJobId}`), `${base}.xlsx`, 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet');
      notify(`Exported ${table.rows.length} rows (${format.toUpperCase()})`, 'success');
    } catch (err) {
      setStatusMessage(`Export failed: ${describeApiError(err)}`);
    } finally {
      setExporting(false);
    }
  }

  function toggleCompare(id: string) {
    setCompareIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : prev.length >= 3 ? prev : [...prev, id]));
  }

  async function applyDecisionUpdate(applicationId: string, nextDecision: Decision, note?: string) {
    setStatusMessage(null);
    setPendingDecision(applicationId);
    try {
      await smartHiringApi.updateDecision(applicationId, nextDecision, note);
      setStatusMessage(`Updated ${applicationId} to ${nextDecision}.`);
      await loadDashboard({ quiet: true });
    } catch (err) {
      setStatusMessage(`Failed to update decision for ${applicationId}: ${describeApiError(err)}`);
      throw err;
    } finally {
      setPendingDecision(null);
    }
  }

  async function handleTriggerRescore() {
    if (numericJobId === null) return;
    setRescoring(true);
    setStatusMessage(null);
    try {
      const res = await smartHiringApi.triggerRescore(numericJobId);
      setStatusMessage(`Rescore accepted for job #${res.job_id} (v${res.version}); updates arrive live.`);
      await loadDashboard({ quiet: true });
    } catch (err) {
      setStatusMessage(`Could not trigger rescore: ${describeApiError(err)}`);
    } finally {
      setRescoring(false);
    }
  }

  if (numericJobId === null) {
    return (
      <StatePanel
        variant="error"
        title="Invalid job id"
        description="Open a dashboard from the Jobs page."
      />
    );
  }

  if (leaderboard === null) {
    return loadError ? (
      <section aria-labelledby="dashboard-heading">
        <h1 id="dashboard-heading" style={{ fontSize: '1.5rem' }}>
          Live Ranking Dashboard — Job #{numericJobId}
        </h1>
        <StatePanel variant="error" title="Dashboard unavailable" description={loadError} />
        <button type="button" className="btn btn-primary" onClick={() => void loadDashboard()}>
          Retry
        </button>
      </section>
    ) : (
      <StatePanel variant="loading" title="Loading dashboard..." />
    );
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
          <span className={`sse-pill sse-${streamStatus}`} aria-live="polite">
            <span className="pulse-dot" aria-hidden="true" />
            {streamStatus === 'connected'
              ? 'Live'
              : streamStatus === 'offline'
                ? 'Live updates unavailable'
                : streamStatus === 'connecting'
                  ? 'Connecting…'
                  : 'Reconnecting…'}
          </span>
          <Link className="btn btn-secondary" to={`/apply/${numericJobId}`}>
            + Submit CV
          </Link>
          <button type="button" className="btn btn-secondary" disabled={exporting} onClick={() => void handleExport('csv')}>
            Export CSV
          </button>
          <button type="button" className="btn btn-secondary" disabled={exporting} onClick={() => void handleExport('xlsx')}>
            Export Excel
          </button>
          <Link className="btn btn-secondary" to={`/report/${numericJobId}`}>
            PDF report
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
          <div className="kpi-value">
            {(streamStats?.received ?? leaderboard.total_received).toLocaleString()}
          </div>
        </div>
        <div className="card">
          <div className="kpi-label">Scored</div>
          <div className="kpi-value">
            {(streamStats?.scored ?? leaderboard.total_scored).toLocaleString()}
          </div>
        </div>
        <div className="card">
          <div className="kpi-label">Ranked</div>
          <div className="kpi-value">{leaderboard.total_ranked.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Queued</div>
          <div className="kpi-value">
            {streamStats ? streamStats.queued.toLocaleString() : (jobStats?.funnel.queued ?? 0).toLocaleString()}
          </div>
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
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'interviews'}
          className={`tab-btn ${activeTab === 'interviews' ? 'active' : ''}`}
          onClick={() => setActiveTab('interviews')}
        >
          Interviews
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={activeTab === 'webhooks'}
          className={`tab-btn ${activeTab === 'webhooks' ? 'active' : ''}`}
          onClick={() => setActiveTab('webhooks')}
        >
          Webhooks
        </button>
      </div>

      {compareIds.length > 0 && (
        <div className="compare-bar" role="region" aria-label="Selected candidates">
          <span>
            {compareIds.length} selected {compareIds.length < 2 ? '(select 2–3 to compare)' : ''}
          </span>
          <button
            type="button"
            className="btn btn-primary"
            disabled={compareIds.length < 2}
            onClick={() => navigate(`/compare/${numericJobId}?ids=${compareIds.map(encodeURIComponent).join(',')}`)}
          >
            Compare
          </button>
          <button type="button" className="btn btn-secondary" onClick={() => void handleExport('csv', true)}>
            Export selected (CSV)
          </button>
          <button type="button" className="btn btn-secondary" onClick={() => setCompareIds([])}>
            Clear
          </button>
        </div>
      )}

      {statusMessage && (
        <div className="feedback-banner" role="status">
          {statusMessage}
        </div>
      )}

      {loadError && (
        <div className="form-alert" role="alert">
          {loadError} — showing the last loaded data.
        </div>
      )}

      {activeTab === 'interviews' ? (
        <JobInterviewsPanel jobId={numericJobId} />
      ) : activeTab === 'webhooks' ? (
        <WebhooksPanel jobId={numericJobId} />
      ) : activeTab === 'analytics' ? (
        jobStats ? (
          <JobAnalyticsPanel stats={jobStats} />
        ) : (
          <StatePanel
            variant={statsError ? 'error' : 'loading'}
            title={statsError ? 'Analytics unavailable' : 'Loading analytics...'}
            description={statsError ?? undefined}
          />
        )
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
                  {entries.length === 0
                    ? 'No candidates'
                    : `Showing ${offset + 1}–${offset + entries.length} of ${pageTotal.toLocaleString()}`}
                </span>
              </div>

              {loading && entries.length === 0 ? (
                <StatePanel variant="loading" title="Refreshing leaderboard..." />
              ) : entries.length === 0 ? (
                <StatePanel
                  variant="empty"
                  title={
                    leaderboard.total_received === 0
                      ? 'No applications yet'
                      : 'No candidates match current filters'
                  }
                  description={
                    leaderboard.total_received === 0
                      ? 'Candidates appear here as soon as their CVs are scored.'
                      : 'Adjust Min Score, Decision, or Skill filters to see ranked candidates.'
                  }
                />
              ) : (
                <table className="data-table">
                  <thead>
                    <tr>
                      <th scope="col"><span className="sr-only">Compare</span>⇄</th>
                      <th>Rank</th>
                      <th>Candidate</th>
                      <th>Score & Breakdown</th>
                      <th>Decision</th>
                    </tr>
                  </thead>
                  <tbody>
                    {entries.map((entry) => {
                      const displayName = blindReview
                        ? `Candidate ${entry.application_id}`
                        : entry.name;
                      return (
                        <tr key={entry.application_id}>
                          <td>
                            <input
                              type="checkbox"
                              aria-label={`Compare ${displayName}`}
                              checked={compareIds.includes(entry.application_id)}
                              disabled={!compareIds.includes(entry.application_id) && compareIds.length >= 3}
                              onChange={() => toggleCompare(entry.application_id)}
                            />
                          </td>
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
                                disabled={pendingDecision === entry.application_id}
                                onChange={(e) =>
                                  void applyDecisionUpdate(
                                    entry.application_id,
                                    e.target.value as Decision
                                  ).catch(() => undefined)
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
                  disabled={!hasNextPage}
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
              {streamEvents.length === 0 && (
                <p style={{ fontSize: '0.85rem', color: 'var(--text-muted)' }}>
                  No live changes since this page loaded.
                </p>
              )}
              <ul className="change-feed-list">
                {streamEvents.map((event) => (
                  <li key={`${event.seq}-${event.type}`} className="change-feed-item">
                    <div className="form-section-header">
                      <StatusBadge label={event.type} />
                      <code style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>
                        #{event.seq}
                      </code>
                    </div>
                    <div style={{ fontSize: '0.86rem', marginTop: 4 }}>
                      {describeEvent(event)}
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
          blindReview={blindReview}
          onClose={() => setSelectedEntry(null)}
          onDecisionSaved={async (appId, dec, notes) => {
            await applyDecisionUpdate(appId, dec, notes);
          }}
        />
      )}
    </section>
  );
}
