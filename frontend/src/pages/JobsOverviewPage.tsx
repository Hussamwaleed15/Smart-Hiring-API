import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { smartHiringApi } from '../api/client';
import { MOCK_JOBS } from '../api/mockFixtures';
import type { CreateJobPayload, JobView } from '../api/types';
import { JobFormModal } from '../components/JobFormModal';
import { StatePanel } from '../components/StatePanel';
import { StatusBadge } from '../components/StatusBadge';

type StatusFilter = 'all' | 'open' | 'closed';

const PAGE_SIZE = 10;

export function JobsOverviewPage() {
  const [jobs, setJobs] = useState<JobView[]>(MOCK_JOBS);
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [page, setPage] = useState<number>(0);
  const [liveMode, setLiveMode] = useState<boolean>(false);
  const [loading, setLoading] = useState<boolean>(false);
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [modalMode, setModalMode] = useState<'create' | 'edit' | null>(null);
  const [editingJob, setEditingJob] = useState<JobView | undefined>(undefined);

  const loadJobs = useCallback(async () => {
    setLoading(true);
    try {
      const response = await smartHiringApi.listJobs('all', 100, 0);
      if (Array.isArray(response.jobs)) {
        setJobs(response.jobs);
        setLiveMode(true);
      }
    } catch {
      setLiveMode(false);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadJobs();
  }, [loadJobs]);

  const filteredJobs = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();
    return jobs.filter((job) => {
      if (statusFilter === 'open' && job.status !== 'OPEN') return false;
      if (statusFilter === 'closed' && job.status !== 'CLOSED') return false;
      if (!query) return true;
      return (
        job.title.toLowerCase().includes(query) ||
        String(job.job_id).includes(query) ||
        (job.location ?? '').toLowerCase().includes(query)
      );
    });
  }, [jobs, statusFilter, searchQuery]);

  const totalPages = Math.max(1, Math.ceil(filteredJobs.length / PAGE_SIZE));
  const safePage = Math.min(page, totalPages - 1);
  const pagedJobs = filteredJobs.slice(safePage * PAGE_SIZE, (safePage + 1) * PAGE_SIZE);

  const summary = useMemo(() => {
    const openCount = jobs.filter((j) => j.status === 'OPEN').length;
    const totalReceived = jobs.reduce((acc, j) => acc + j.counters.received, 0);
    const totalScored = jobs.reduce((acc, j) => acc + j.counters.scored, 0);
    return { total: jobs.length, openCount, totalReceived, totalScored };
  }, [jobs]);

  const suggestedJobId = useMemo(() => {
    const maxId = jobs.reduce((max, j) => Math.max(max, j.job_id), 2000);
    return maxId + 1;
  }, [jobs]);

  async function handleSaveJob(payload: CreateJobPayload) {
    setSubmitting(true);
    setFeedback(null);
    const nowIso = new Date().toISOString();
    try {
      if (modalMode === 'create') {
        if (liveMode) {
          await smartHiringApi.createJob(payload);
          await loadJobs();
        } else {
          const created: JobView = {
            job_id: payload.job_id,
            title: payload.title,
            description: payload.description,
            location: payload.location ?? null,
            remote: payload.remote,
            required_skills: payload.required_skills,
            nice_to_have_skills: payload.nice_to_have_skills,
            min_years_experience: payload.min_years_experience,
            min_education: payload.min_education,
            weights: payload.weights,
            top_n: payload.top_n,
            blind_review: payload.blind_review,
            closes_at: payload.closes_at ?? null,
            status: 'OPEN',
            version: 1,
            counters: { received: 0, scored: 0, knocked_out: 0, shortlisted: 0 },
            change_seq: 0,
            created_at: nowIso,
            updated_at: nowIso,
          };
          setJobs((prev) => [created, ...prev]);
        }
        setFeedback(`Job #${payload.job_id} created.`);
      } else if (modalMode === 'edit' && editingJob) {
        if (liveMode) {
          await smartHiringApi.updateJob(editingJob.job_id, payload);
          await loadJobs();
        } else {
          setJobs((prev) =>
            prev.map((job) =>
              job.job_id === editingJob.job_id
                ? {
                    ...job,
                    title: payload.title,
                    description: payload.description,
                    location: payload.location ?? null,
                    remote: payload.remote,
                    required_skills: payload.required_skills,
                    nice_to_have_skills: payload.nice_to_have_skills,
                    min_years_experience: payload.min_years_experience,
                    min_education: payload.min_education,
                    weights: payload.weights,
                    top_n: payload.top_n,
                    blind_review: payload.blind_review,
                    closes_at: payload.closes_at ?? null,
                    version: job.version + 1,
                    updated_at: nowIso,
                  }
                : job
            )
          );
        }
        setFeedback(`Job #${editingJob.job_id} updated and rescore triggered.`);
      }
      setModalMode(null);
      setEditingJob(undefined);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCloseJob(job: JobView) {
    setFeedback(null);
    if (liveMode) {
      try {
        await smartHiringApi.closeJob(job.job_id);
        await loadJobs();
      } catch {
        setFeedback(`Failed to close job #${job.job_id}.`);
        return;
      }
    } else {
      setJobs((prev) =>
        prev.map((item) =>
          item.job_id === job.job_id
            ? { ...item, status: 'CLOSED', updated_at: new Date().toISOString() }
            : item
        )
      );
    }
    setFeedback(`Job #${job.job_id} closed.`);
  }

  async function handleDeleteJob(job: JobView) {
    setFeedback(null);
    if (liveMode) {
      try {
        await smartHiringApi.deleteJob(job.job_id);
        await loadJobs();
      } catch {
        setFeedback(`Failed to delete job #${job.job_id}.`);
        return;
      }
    } else {
      setJobs((prev) => prev.filter((item) => item.job_id !== job.job_id));
    }
    setFeedback(`Job #${job.job_id} deleted.`);
  }

  return (
    <section aria-labelledby="jobs-heading">
      <div className="page-header-row">
        <div>
          <h1 id="jobs-heading" style={{ margin: 0, fontSize: '1.5rem' }}>
            Open Positions
          </h1>
          <p style={{ margin: '4px 0 0', color: 'var(--text-secondary)' }}>
            Manage job postings, scoring weights, and jump straight into live candidate rankings.
          </p>
        </div>
        <div className="header-actions">
          <span className={`badge ${liveMode ? 'badge-open' : 'badge-queued'}`}>
            {liveMode ? 'Live API' : 'Offline Preview'}
          </span>
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => {
              setEditingJob(undefined);
              setModalMode('create');
            }}
          >
            + New Job
          </button>
        </div>
      </div>

      <div className="kpi-grid">
        <div className="card">
          <div className="kpi-label">Total Jobs</div>
          <div className="kpi-value">{summary.total}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Open Roles</div>
          <div className="kpi-value">{summary.openCount}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Applications Received</div>
          <div className="kpi-value">{summary.totalReceived.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Applications Scored</div>
          <div className="kpi-value">{summary.totalScored.toLocaleString()}</div>
        </div>
      </div>

      {feedback && (
        <div className="feedback-banner" role="status">
          {feedback}
        </div>
      )}

      <div className="toolbar-row">
        <div className="filter-pills" role="group" aria-label="Filter jobs by status">
          {(['all', 'open', 'closed'] as StatusFilter[]).map((status) => (
            <button
              key={status}
              type="button"
              className={`pill-btn ${statusFilter === status ? 'active' : ''}`}
              onClick={() => {
                setStatusFilter(status);
                setPage(0);
              }}
            >
              {status === 'all' ? 'All' : status === 'open' ? 'Open' : 'Closed'}
            </button>
          ))}
        </div>

        <input
          type="search"
          className="search-input"
          aria-label="Search jobs"
          placeholder="Search by title, ID, or location..."
          value={searchQuery}
          onChange={(e) => {
            setSearchQuery(e.target.value);
            setPage(0);
          }}
        />
      </div>

      {loading && jobs.length === 0 ? (
        <StatePanel variant="loading" title="Loading jobs..." />
      ) : pagedJobs.length === 0 ? (
        <StatePanel
          variant="empty"
          title="No matching jobs"
          description="Try clearing the search filter or create a new job posting."
        />
      ) : (
        <div className="card">
          <table className="data-table">
            <thead>
              <tr>
                <th>Job ID</th>
                <th>Title & Requirements</th>
                <th>Status</th>
                <th>Scored / Received</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {pagedJobs.map((job) => (
                <tr key={job.job_id}>
                  <td>
                    <strong>#{job.job_id}</strong>
                    <div style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                      v{job.version}
                    </div>
                  </td>
                  <td>
                    <strong>{job.title}</strong>
                    <div style={{ fontSize: '0.82rem', color: 'var(--text-muted)' }}>
                      {job.location ?? 'Anywhere'}
                      {job.remote ? ' · Remote' : ''}
                      {job.blind_review ? ' · Blind Review' : ''}
                    </div>
                    <div className="skill-chips">
                      {job.required_skills.slice(0, 4).map((skill) => (
                        <span key={skill.name} className="skill-chip">
                          {skill.name}
                          {skill.must_have ? '*' : ''}
                        </span>
                      ))}
                    </div>
                  </td>
                  <td>
                    <StatusBadge label={job.status} />
                  </td>
                  <td>
                    <div>
                      {job.counters.scored.toLocaleString()} /{' '}
                      {job.counters.received.toLocaleString()}
                    </div>
                    <div style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                      {job.counters.shortlisted} shortlisted
                    </div>
                  </td>
                  <td>
                    <div className="row-actions">
                      <Link className="btn btn-primary" to={`/dashboard/${job.job_id}`}>
                        Open Dashboard
                      </Link>
                      <button
                        type="button"
                        className="btn btn-secondary"
                        onClick={() => {
                          setEditingJob(job);
                          setModalMode('edit');
                        }}
                      >
                        Edit
                      </button>
                      {job.status === 'OPEN' && (
                        <button
                          type="button"
                          className="btn btn-secondary"
                          onClick={() => void handleCloseJob(job)}
                        >
                          Close
                        </button>
                      )}
                      <button
                        type="button"
                        className="btn btn-danger"
                        onClick={() => void handleDeleteJob(job)}
                      >
                        Delete
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>

          {totalPages > 1 && (
            <div className="pagination-row">
              <button
                type="button"
                className="btn btn-secondary"
                disabled={safePage === 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
              >
                Previous
              </button>
              <span style={{ fontSize: '0.88rem', color: 'var(--text-secondary)' }}>
                Page {safePage + 1} of {totalPages}
              </span>
              <button
                type="button"
                className="btn btn-secondary"
                disabled={safePage >= totalPages - 1}
                onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
              >
                Next
              </button>
            </div>
          )}
        </div>
      )}

      {modalMode && (
        <JobFormModal
          mode={modalMode}
          initialJob={editingJob}
          suggestedJobId={suggestedJobId}
          submitting={submitting}
          onClose={() => {
            setModalMode(null);
            setEditingJob(undefined);
          }}
          onSubmit={handleSaveJob}
        />
      )}
    </section>
  );
}
