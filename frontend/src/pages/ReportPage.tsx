import { useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { describeApiError, smartHiringApi } from '../api/client';
import type { JobStatsResponse, JobView, LeaderboardResponse } from '../api/types';
import { StatePanel } from '../components/StatePanel';

/** Printable job summary. "Save as PDF" in the browser print dialog produces the PDF report. */
export function ReportPage() {
  const { jobId } = useParams();
  const [params] = useSearchParams();
  const selected = (params.get('ids') ?? '').split(',').filter(Boolean);
  const id = Number.parseInt(jobId ?? '', 10);
  const [job, setJob] = useState<JobView | null>(null);
  const [stats, setStats] = useState<JobStatsResponse | null>(null);
  const [board, setBoard] = useState<LeaderboardResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!Number.isFinite(id)) return;
    const c = new AbortController();
    Promise.all([
      smartHiringApi.getJob(id, c.signal),
      smartHiringApi.getJobStats(id, c.signal),
      smartHiringApi.getLeaderboard(id, { limit: 100, include_breakdown: true, include_knocked_out: false }, c.signal),
    ])
      .then(([j, s, b]) => {
        setJob(j);
        setStats(s);
        setBoard(b);
      })
      .catch((err) => {
        if (!c.signal.aborted) setError(describeApiError(err, 'Could not load report data.'));
      });
    return () => c.abort();
  }, [id]);

  if (error) return <StatePanel variant="error" title="Report unavailable" description={error} />;
  if (!job || !stats || !board) return <StatePanel variant="loading" title="Preparing report..." />;

  const blind = job.blind_review;
  const entries = selected.length ? board.entries.filter((e) => selected.includes(e.application_id)) : board.entries;
  const f = stats.funnel;

  return (
    <article className="report" aria-labelledby="report-title">
      <div className="no-print page-header-row">
        <Link to={`/dashboard/${job.job_id}`} className="btn btn-secondary">
          ← Back
        </Link>
        <button type="button" className="btn btn-primary" onClick={() => window.print()}>
          Print / Save as PDF
        </button>
      </div>
      <header>
        <h1 id="report-title">Hiring report — {job.title}</h1>
        <p className="muted">
          Job #{job.job_id} · version {job.version} · status {job.status} · generated {new Date().toLocaleString()}
          {blind ? ' · blind review' : ''}
        </p>
      </header>

      <h2>Summary</h2>
      <table className="data-table report-kv">
        <tbody>
          <tr><th>Applications received</th><td>{f.received}</td><th>Scored</th><td>{f.scored}</td></tr>
          <tr><th>Queued</th><td>{f.queued}</td><th>Failed</th><td>{f.failed}</td></tr>
          <tr><th>Knocked out</th><td>{f.knocked_out}</td><th>Shortlisted</th><td>{f.shortlisted}</td></tr>
          <tr><th>Hired</th><td>{f.hired}</td><th>Rejected</th><td>{f.rejected}</td></tr>
          <tr><th>Average score</th><td>{stats.score.avg.toFixed(1)}</td><th>Median / P90 / max</th><td>{stats.score.p50.toFixed(1)} / {stats.score.p90.toFixed(1)} / {stats.score.max.toFixed(1)}</td></tr>
        </tbody>
      </table>

      <h2>Score distribution</h2>
      <table className="data-table">
        <thead><tr>{Object.keys(stats.score_histogram).map((k) => <th key={k}>{k}</th>)}</tr></thead>
        <tbody><tr>{Object.values(stats.score_histogram).map((v, i) => <td key={i}>{v}</td>)}</tr></tbody>
      </table>

      <h2>Skill coverage</h2>
      <table className="data-table">
        <thead><tr><th>Skill</th><th>Candidates</th><th>Coverage</th></tr></thead>
        <tbody>
          {stats.skill_coverage.map((s) => (
            <tr key={s.skill}><td>{s.skill}</td><td>{s.candidates}</td><td>{Math.round(s.fraction * 100)}%</td></tr>
          ))}
        </tbody>
      </table>

      <h2>{selected.length ? 'Selected candidates' : `Ranking (top ${entries.length})`}</h2>
      <table className="data-table">
        <thead>
          <tr><th>Rank</th><th>Candidate</th><th>Score</th><th>Skills</th><th>Exp.</th><th>Edu.</th><th>Text</th><th>Decision</th></tr>
        </thead>
        <tbody>
          {entries.map((e) => (
            <tr key={e.application_id}>
              <td>{e.rank ?? '—'}</td>
              <td>{blind ? `Candidate ${e.application_id}` : e.name}</td>
              <td>{e.score.toFixed(1)}</td>
              <td>{e.breakdown?.skills ?? '—'}</td>
              <td>{e.breakdown?.experience ?? '—'}</td>
              <td>{e.breakdown?.education ?? '—'}</td>
              <td>{e.breakdown?.text_similarity ?? '—'}</td>
              <td>{e.decision}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </article>
  );
}
