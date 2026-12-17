import type { JobStatsResponse } from '../api/types';
import { StatusBadge } from './StatusBadge';

interface JobAnalyticsPanelProps {
  stats: JobStatsResponse;
}

/** Renders route 15 exactly as the backend returns it; no value here is computed from fixtures. */
export function JobAnalyticsPanel({ stats }: JobAnalyticsPanelProps) {
  const { funnel, score } = stats;
  const buckets = Object.entries(stats.score_histogram);
  const maxBucket = Math.max(1, ...buckets.map(([, count]) => count));
  const knockoutRate = funnel.scored > 0 ? ((funnel.knocked_out / funnel.scored) * 100).toFixed(1) : '0.0';
  const funnelSteps: { label: string; value: number }[] = [
    { label: 'Received', value: funnel.received },
    { label: 'Scored', value: funnel.scored },
    { label: 'Ranked', value: Math.max(0, funnel.scored - funnel.knocked_out) },
    { label: 'Shortlisted', value: funnel.shortlisted },
    { label: 'Hired', value: funnel.hired },
  ];
  const maxFunnel = Math.max(1, funnel.received);

  return (
    <div className="analytics-stack">
      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Average Score</div>
          <div className="kpi-value">{score.avg.toFixed(1)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Median (P50)</div>
          <div className="kpi-value">{score.p50.toFixed(1)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">P90 Score</div>
          <div className="kpi-value">{score.p90.toFixed(1)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Knockout Rate</div>
          <div className="kpi-value">{knockoutRate}%</div>
        </div>
      </div>

      <div className="card">
        <h2 style={{ margin: '0 0 16px', fontSize: '1.1rem' }}>Hiring Funnel</h2>
        <table className="data-table" aria-label="Hiring funnel">
          <tbody>
            {funnelSteps.map((step) => (
              <tr key={step.label}>
                <th scope="row" style={{ width: 140 }}>
                  {step.label}
                </th>
                <td>
                  <div className="skill-bar-track">
                    <div
                      className="skill-bar-fill"
                      style={{ width: `${Math.round((step.value / maxFunnel) * 100)}%` }}
                    />
                  </div>
                </td>
                <td style={{ width: 90, textAlign: 'right' }}>{step.value.toLocaleString()}</td>
              </tr>
            ))}
          </tbody>
        </table>
        <p style={{ fontSize: '0.82rem', color: 'var(--text-muted)', marginBottom: 0 }}>
          Queued {funnel.queued.toLocaleString()} · Failed {funnel.failed.toLocaleString()} · Rejected{' '}
          {funnel.rejected.toLocaleString()} · {stats.scored_per_sec.toFixed(1)} scored/s
        </p>
      </div>

      <div className="card">
        <h2 style={{ margin: '0 0 16px', fontSize: '1.1rem' }}>Score Distribution Histogram</h2>
        {buckets.length === 0 || funnel.scored === 0 ? (
          <p style={{ color: 'var(--text-muted)' }}>No scored applications yet.</p>
        ) : (
          <>
            <div className="histogram-chart" role="img" aria-label="Score distribution histogram">
              {buckets.map(([bucket, count]) => {
                const heightPct = count === 0 ? 0 : Math.max(4, Math.round((count / maxBucket) * 100));
                return (
                  <div key={bucket} className="histogram-col">
                    <span className="histogram-count">{count.toLocaleString()}</span>
                    <div className="histogram-bar-wrap">
                      <div className="histogram-bar" style={{ height: `${heightPct}%` }} />
                    </div>
                    <span className="histogram-label">{bucket}</span>
                  </div>
                );
              })}
            </div>
            {/* Screen-reader equivalent of the chart */}
            <table className="sr-only">
              <caption>Score histogram</caption>
              <tbody>
                {buckets.map(([bucket, count]) => (
                  <tr key={bucket}>
                    <th scope="row">{bucket}</th>
                    <td>{count}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </div>

      <div className="form-grid">
        <div className="card">
          <h2 style={{ margin: '0 0 14px', fontSize: '1.1rem' }}>Skill Coverage</h2>
          {stats.skill_coverage.length === 0 ? (
            <p style={{ color: 'var(--text-muted)' }}>No data yet.</p>
          ) : (
            <div className="skill-bars-list">
              {stats.skill_coverage.map((item) => (
                <div key={item.skill} className="skill-bar-row">
                  <div className="form-section-header" style={{ fontSize: '0.88rem' }}>
                    <strong>{item.skill}</strong>
                    <span>
                      {item.candidates.toLocaleString()} ({Math.round(item.fraction * 100)}%)
                    </span>
                  </div>
                  <div className="skill-bar-track">
                    <div className="skill-bar-fill" style={{ width: `${Math.round(item.fraction * 100)}%` }} />
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="card">
          <h2 style={{ margin: '0 0 14px', fontSize: '1.1rem' }}>Recruiter Decisions</h2>
          <div className="decision-stats-grid">
            {(
              [
                ['SHORTLISTED', funnel.shortlisted],
                ['HIRED', funnel.hired],
                ['REJECTED', funnel.rejected],
              ] as const
            ).map(([label, value]) => (
              <div key={label} className="decision-stat-card">
                <StatusBadge label={label} />
                <div className="kpi-value" style={{ fontSize: '1.4rem' }}>
                  {value.toLocaleString()}
                </div>
              </div>
            ))}
          </div>
          {stats.most_missing_required.length > 0 && (
            <>
              <h3 style={{ fontSize: '0.95rem', margin: '16px 0 8px' }}>Most missing required skills</h3>
              <ul style={{ margin: 0, paddingInlineStart: 18 }}>
                {stats.most_missing_required.map((m) => (
                  <li key={m.skill}>
                    {m.skill}: {m.missing.toLocaleString()} candidates
                  </li>
                ))}
              </ul>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
