import { useEffect, useMemo, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { describeApiError, smartHiringApi } from '../api/client';
import type { ApplicationDetailResponse, JobView } from '../api/types';
import { StatePanel } from '../components/StatePanel';
import { StatusBadge } from '../components/StatusBadge';
import { downloadBlob, toCsv } from '../lib/exporters';
import { COMPONENTS, contributions, displayName, knockoutReasons } from '../lib/scoring';

const fmt = (v: number | null | undefined, digits = 1) => (typeof v === 'number' ? v.toFixed(digits) : '—');

/** Side-by-side comparison of 2–3 candidates of one job, with an explanation of every score component. */
export function ComparePage() {
  const { jobId } = useParams();
  const [params] = useSearchParams();
  const ids = useMemo(
    () => (params.get('ids') ?? '').split(',').map((s) => s.trim()).filter(Boolean).slice(0, 3),
    [params]
  );
  const numericJobId = Number.parseInt(jobId ?? '', 10);
  const [job, setJob] = useState<JobView | null>(null);
  const [apps, setApps] = useState<ApplicationDetailResponse[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!Number.isFinite(numericJobId) || ids.length < 2) return;
    const controller = new AbortController();
    Promise.all([
      smartHiringApi.getJob(numericJobId, controller.signal),
      ...ids.map((id) => smartHiringApi.getApplication(id, controller.signal)),
    ])
      .then(([j, ...a]) => {
        if (controller.signal.aborted) return;
        setJob(j as JobView);
        setApps(a as ApplicationDetailResponse[]);
      })
      .catch((err) => {
        if (!controller.signal.aborted) setError(describeApiError(err, 'Could not load candidates.'));
      });
    return () => controller.abort();
  }, [numericJobId, ids]);

  if (ids.length < 2) {
    return (
      <StatePanel
        variant="empty"
        title="Select two or three candidates"
        description="Tick “Compare” on two or three rows of a job's leaderboard, then press Compare."
      />
    );
  }
  if (error) return <StatePanel variant="error" title="Comparison unavailable" description={error} />;
  if (!job || apps.length === 0) return <StatePanel variant="loading" title="Loading comparison..." />;

  const blind = job.blind_review;
  const rows = apps.map((a) => ({ app: a, parts: contributions(a, job), reasons: knockoutReasons(a, job) }));
  const best = Math.max(...apps.map((a) => a.score ?? -1));

  function exportCsv() {
    const headers = ['Candidate', 'Rank', 'Overall', ...COMPONENTS.map((c) => `${c.label} (%)`), 'Matched skills', 'Missing skills', 'Knock-out', 'Decision'];
    const data = rows.map(({ app, parts, reasons }) => [
      displayName(app, blind),
      app.rank ?? '',
      app.score ?? '',
      ...parts.map((p) => (p.percent === null ? '' : Number(p.percent.toFixed(1)))),
      (app.matched_skills ?? []).join(' '),
      (app.missing_skills ?? []).join(' '),
      reasons.join('; '),
      app.decision,
    ]);
    downloadBlob(toCsv({ headers, rows: data }), `job-${job!.job_id}-comparison.csv`, 'text/csv;charset=utf-8');
  }

  return (
    <section aria-labelledby="compare-heading">
      <div className="page-header-row">
        <div>
          <h1 id="compare-heading" style={{ margin: 0, fontSize: '1.5rem' }}>
            Candidate comparison — Job #{job.job_id}
          </h1>
          <p className="muted" style={{ margin: '4px 0 0' }}>
            {job.title} · v{job.version}
            {blind ? ' · Blind review: names and contact details hidden' : ''}
          </p>
        </div>
        <div className="header-actions">
          <button type="button" className="btn btn-secondary" onClick={exportCsv}>
            Export CSV
          </button>
          <Link className="btn btn-secondary" to={`/report/${job.job_id}?ids=${ids.join(',')}`}>
            PDF report
          </Link>
          <Link className="btn btn-primary" to={`/dashboard/${job.job_id}`}>
            Back to leaderboard
          </Link>
        </div>
      </div>

      <div className="card" style={{ overflowX: 'auto' }}>
        <table className="data-table compare-table">
          <thead>
            <tr>
              <th scope="col">Criterion</th>
              {rows.map(({ app }) => (
                <th key={app.application_id} scope="col">
                  {displayName(app, blind)}
                  {app.score === best && best >= 0 && <span className="best-pill">Top score</span>}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            <tr>
              <th scope="row">Rank</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>{app.rank ? `#${app.rank}` : <StatusBadge label="KNOCKED_OUT" />}</td>
              ))}
            </tr>
            <tr>
              <th scope="row">Overall score</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>
                  <strong style={{ fontSize: '1.2rem' }}>{fmt(app.score)}</strong>
                </td>
              ))}
            </tr>
            {COMPONENTS.map((c, idx) => (
              <tr key={c.key}>
                <th scope="row">
                  {c.label}
                  <div className="muted" style={{ fontSize: '0.75rem', fontWeight: 400 }}>
                    weight {Math.round(job.weights[c.key] * 100)}%
                  </div>
                </th>
                {rows.map(({ app, parts }) => {
                  const p = parts[idx];
                  return (
                    <td key={app.application_id}>
                      <div className="contrib">
                        <div className="skill-bar-track" aria-hidden="true">
                          <div className="skill-bar-fill" style={{ width: `${Math.max(0, Math.min(100, p.percent ?? 0))}%` }} />
                        </div>
                        <span dir="ltr">
                          {fmt(p.percent, 0)}% → <strong>{fmt(p.points)} pts</strong>
                        </span>
                      </div>
                    </td>
                  );
                })}
              </tr>
            ))}
            <tr>
              <th scope="row">Matched skills</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>
                  <div className="skill-chips">
                    {(app.matched_skills ?? []).map((s) => (
                      <span key={s} className="skill-chip chip-matched">✓ {s}</span>
                    ))}
                  </div>
                </td>
              ))}
            </tr>
            <tr>
              <th scope="row">Missing skills</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>
                  <div className="skill-chips">
                    {(app.missing_skills ?? []).length === 0 ? <span className="muted">None</span> : null}
                    {(app.missing_skills ?? []).map((s) => (
                      <span key={s} className="skill-chip chip-missing">✕ {s}</span>
                    ))}
                  </div>
                </td>
              ))}
            </tr>
            <tr>
              <th scope="row">Knock-out reasons</th>
              {rows.map(({ app, reasons }) => (
                <td key={app.application_id}>{reasons.length ? reasons.join('; ') : <span className="muted">None</span>}</td>
              ))}
            </tr>
            <tr>
              <th scope="row">Experience</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>
                  <span dir="ltr">
                    {app.years_experience ?? '—'} yrs <span className="muted">(min {job.min_years_experience})</span>
                  </span>
                </td>
              ))}
            </tr>
            <tr>
              <th scope="row">Education</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>
                  <span dir="ltr">
                    {app.education ?? '—'} <span className="muted">(min {job.min_education})</span>
                  </span>
                </td>
              ))}
            </tr>
            <tr>
              <th scope="row">Recruiter decision</th>
              {rows.map(({ app }) => (
                <td key={app.application_id}>
                  <StatusBadge label={app.decision} />
                </td>
              ))}
            </tr>
          </tbody>
        </table>
      </div>
      <p className="muted" style={{ fontSize: '0.82rem', marginTop: 12 }}>
        How the score is built: overall = Σ (component % × weight). Only job-related qualifications are scored — skills,
        years of experience, education level and CV text similarity; no personal characteristics are used.
      </p>
    </section>
  );
}
