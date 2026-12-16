import type { Decision, JobStatsResponse } from '../api/types';
import { StatusBadge } from './StatusBadge';

interface JobAnalyticsPanelProps {
  stats: JobStatsResponse;
}

const DECISION_ORDER: Decision[] = ['NEW', 'SHORTLISTED', 'HIRED', 'REJECTED'];

export function JobAnalyticsPanel({ stats }: JobAnalyticsPanelProps) {
  const buckets = Object.entries(stats.score_histogram);
  const maxBucket = Math.max(1, ...buckets.map(([, count]) => count));
  const maxSkill = Math.max(1, ...stats.top_skills.map((item) => item.count));
  const knockoutRate =
    stats.total_scored > 0
      ? ((stats.total_knocked_out / stats.total_scored) * 100).toFixed(1)
      : '0.0';

  return (
    <div className="analytics-stack">
      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Average Score</div>
          <div className="kpi-value">{stats.average_score.toFixed(1)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Median Score</div>
          <div className="kpi-value">{stats.median_score.toFixed(1)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">P90 Score</div>
          <div className="kpi-value">{stats.p90_score.toFixed(1)}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Knockout Rate</div>
          <div className="kpi-value">{knockoutRate}%</div>
        </div>
      </div>

      <div className="card">
        <h2 style={{ margin: '0 0 16px', fontSize: '1.1rem' }}>Score Distribution Histogram</h2>
        <div className="histogram-chart" role="img" aria-label="Score distribution histogram">
          {buckets.map(([bucket, count]) => {
            const heightPct = Math.max(4, Math.round((count / maxBucket) * 100));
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
      </div>

      <div className="form-grid">
        <div className="card">
          <h2 style={{ margin: '0 0 14px', fontSize: '1.1rem' }}>Top Candidate Skills</h2>
          <div className="skill-bars-list">
            {stats.top_skills.map((item) => {
              const widthPct = Math.max(6, Math.round((item.count / maxSkill) * 100));
              return (
                <div key={item.skill} className="skill-bar-row">
                  <div className="form-section-header" style={{ fontSize: '0.88rem' }}>
                    <strong>{item.skill}</strong>
                    <span>{item.count.toLocaleString()}</span>
                  </div>
                  <div className="skill-bar-track">
                    <div className="skill-bar-fill" style={{ width: `${widthPct}%` }} />
                  </div>
                </div>
              );
            })}
          </div>
        </div>

        <div className="card">
          <h2 style={{ margin: '0 0 14px', fontSize: '1.1rem' }}>Recruiter Decisions</h2>
          <div className="decision-stats-grid">
            {DECISION_ORDER.map((decision) => (
              <div key={decision} className="decision-stat-card">
                <StatusBadge label={decision} />
                <div className="kpi-value" style={{ fontSize: '1.4rem' }}>
                  {(stats.decisions[decision] ?? 0).toLocaleString()}
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}
