import { Link } from 'react-router-dom';
import { MOCK_JOBS } from '../api/mockFixtures';
import { StatusBadge } from '../components/StatusBadge';

export function JobsOverviewPage() {
  return (
    <section aria-labelledby="jobs-heading">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 20 }}>
        <div>
          <h1 id="jobs-heading" style={{ margin: 0, fontSize: '1.5rem' }}>Open Positions</h1>
          <p style={{ margin: '4px 0 0', color: 'var(--text-secondary)' }}>
            Select a job to inspect live candidate rankings and analytics.
          </p>
        </div>
      </div>

      <div className="card">
        <table className="data-table">
          <thead>
            <tr>
              <th>Job ID</th>
              <th>Title</th>
              <th>Status</th>
              <th>Scored / Received</th>
              <th>Action</th>
            </tr>
          </thead>
          <tbody>
            {MOCK_JOBS.map((job) => (
              <tr key={job.job_id}>
                <td>#{job.job_id}</td>
                <td>
                  <strong>{job.title}</strong>
                  <div style={{ fontSize: '0.82rem', color: 'var(--text-muted)' }}>
                    {job.location ?? 'Anywhere'} {job.remote ? '· Remote' : ''}
                  </div>
                </td>
                <td><StatusBadge label={job.status} /></td>
                <td>{job.counters.scored.toLocaleString()} / {job.counters.received.toLocaleString()}</td>
                <td>
                  <Link className="btn btn-primary" to={`/dashboard/${job.job_id}`}>
                    Open Dashboard
                  </Link>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
