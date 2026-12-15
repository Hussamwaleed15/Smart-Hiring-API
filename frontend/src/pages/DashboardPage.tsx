import { useParams } from 'react-router-dom';
import { MOCK_LEADERBOARD } from '../api/mockFixtures';
import { ScoreBar } from '../components/ScoreBar';
import { StatusBadge } from '../components/StatusBadge';

export function DashboardPage() {
  const { jobId } = useParams();
  const data = MOCK_LEADERBOARD;

  return (
    <section aria-labelledby="dashboard-heading">
      <div style={{ marginBottom: 20 }}>
        <h1 id="dashboard-heading" style={{ margin: 0, fontSize: '1.5rem' }}>
          Live Ranking Dashboard — Job #{jobId ?? data.job_id}
        </h1>
        <p style={{ margin: '4px 0 0', color: 'var(--text-secondary)' }}>
          Real-time candidate leaderboard powered by Redis sorted sets and SSE change feed.
        </p>
      </div>

      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Received</div>
          <div className="kpi-value">{data.total_received.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Scored</div>
          <div className="kpi-value">{data.total_scored.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Ranked</div>
          <div className="kpi-value">{data.total_ranked.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Change Seq</div>
          <div className="kpi-value">#{data.change_seq}</div>
        </div>
      </div>

      <div className="card">
        <h2 style={{ margin: '0 0 14px', fontSize: '1.1rem' }}>Top Ranked Candidates</h2>
        <table className="data-table">
          <thead>
            <tr>
              <th>Rank</th>
              <th>Candidate</th>
              <th>Application ID</th>
              <th>Score</th>
              <th>Decision</th>
            </tr>
          </thead>
          <tbody>
            {data.entries.map((entry) => (
              <tr key={entry.application_id}>
                <td><strong>#{entry.rank ?? '-'}</strong></td>
                <td>{entry.name}</td>
                <td><code>{entry.application_id}</code></td>
                <td><ScoreBar score={entry.score} /></td>
                <td><StatusBadge label={entry.decision} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
