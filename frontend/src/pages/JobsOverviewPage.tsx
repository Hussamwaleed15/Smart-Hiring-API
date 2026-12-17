import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { describeApiError, isAbortError, smartHiringApi } from '../api/client';
import type { CreateJobPayload, JobView } from '../api/types';
import { JobFormModal } from '../components/JobFormModal';
import { StatePanel } from '../components/StatePanel';
import { StatusBadge } from '../components/StatusBadge';

type StatusFilter = 'all' | 'open' | 'closed';

const PAGE_SIZE = 10;

export function JobsOverviewPage() {
  const [jobs, setJobs] = useState<JobView[]>([]);
  const [total, setTotal] = useState<number>(0);
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [page, setPage] = useState<number>(0);
  const [loading, setLoading] = useState<boolean>(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [feedback, setFeedback] = useState<{ ok: boolean; message: string } | null>(null);
  const [modalMode, setModalMode] = useState<'create' | 'edit' | null>(null);
  const [editingJob, setEditingJob] = useState<JobView | undefined>(undefined);
  const [pendingDelete, setPendingDelete] = useState<JobView | null>(null);
  const [busyJobId, setBusyJobId] = useState<number | null>(null);
  const controllerRef = useRef<AbortController | null>(null);

  // Server-side pagination (route 2: status, limit, offset). Only the latest request may update state.
  const loadJobs = useCallback(async () => {
    controllerRef.current?.abort();
    const controller = new AbortController();
    controllerRef.current = controller;
    setLoading(true);
    try {
      const response = await smartHiringApi.listJobs(statusFilter, PAGE_SIZE, page * PAGE_SIZE, controller.signal);
      if (controller.signal.aborted) return;
      setJobs(Array.isArray(response.jobs) ? response.jobs : []);
      setTotal(response.total ?? 0);
      setLoadError(null);
    } catch (err) {
      if (isAbortError(err) || controller.signal.aborted) return;
      setLoadError(describeApiError(err, 'Could not load jobs.'));
    } finally {
      if (controllerRef.current === controller) setLoading(false);
    }
  }, [statusFilter, page]);

  useEffect(() => {
    void loadJobs();
    return () => controllerRef.current?.abort();
  }, [loadJobs]);

  // Search narrows the current page only; route 2 has no text search parameter.
  const visibleJobs = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();
    if (!query) return jobs;
    return jobs.filter(
      (job) =>
        job.title.toLowerCase().includes(query) ||
        String(job.job_id).includes(query) ||
        (job.location ?? '').toLowerCase().includes(query)
    );
  }, [jobs, searchQuery]);

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const safePage = Math.min(page, totalPages - 1);
  const pagedJobs = visibleJobs;

  const summary = useMemo(() => {
    const openCount = jobs.filter((j) => j.status === 'OPEN').length;
    const totalReceived = jobs.reduce((acc, j) => acc + j.counters.received, 0);
    const totalScored = jobs.reduce((acc, j) => acc + j.counters.scored, 0);
    return { total, openCount, totalReceived, totalScored };
  }, [jobs, total]);

  const suggestedJobId = useMemo(() => {
    const maxId = jobs.reduce((max, j) => Math.max(max, j.job_id), 2000);
    return maxId + 1;
  }, [jobs]);

  async function handleSaveJob(payload: CreateJobPayload) {
    setSubmitting(true);
    setFeedback(null);
    try {
      if (modalMode === 'create') {
        await smartHiringApi.createJob(payload);
        setFeedback({ ok: true, message: `Job #${payload.job_id} created.` });
      } else if (modalMode === 'edit' && editingJob) {
        const { job_id: _ignored, ...changes } = payload;
        void _ignored;
        const res = await smartHiringApi.updateJob(editingJob.job_id, changes);
        setFeedback({
          ok: true,
          message: `Job #${editingJob.job_id} updated to v${res.version}${res.rescoring ? '; rescoring started' : ''}.`,
        });
      }
      setModalMode(null);
      setEditingJob(undefined);
      await loadJobs();
    } catch (err) {
      // Re-throw so the modal stays open and shows the backend's message.
      throw new Error(describeApiError(err, 'Unable to save job.'));
    } finally {
      setSubmitting(false);
    }
  }

  async function handleCloseJob(job: JobView) {
    setFeedback(null);
    setBusyJobId(job.job_id);
    try {
      await smartHiringApi.closeJob(job.job_id);
      setFeedback({ ok: true, message: `Job #${job.job_id} closed.` });
      await loadJobs();
    } catch (err) {
      setFeedback({ ok: false, message: `Failed to close job #${job.job_id}: ${describeApiError(err)}` });
    } finally {
      setBusyJobId(null);
    }
  }

  async function confirmDeleteJob() {
    const job = pendingDelete;
    if (!job) return;
    setPendingDelete(null);
    setFeedback(null);
    setBusyJobId(job.job_id);
    try {
      await smartHiringApi.deleteJob(job.job_id);
      setFeedback({ ok: true, message: `Job #${job.job_id} deleted.` });
      await loadJobs();
    } catch (err) {
      setFeedback({ ok: false, message: `Failed to delete job #${job.job_id}: ${describeApiError(err)}` });
    } finally {
      setBusyJobId(null);
    }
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
          <div className="kpi-label">Open (this page)</div>
          <div className="kpi-value">{summary.openCount}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Received (this page)</div>
          <div className="kpi-value">{summary.totalReceived.toLocaleString()}</div>
        </div>
        <div className="card">
          <div className="kpi-label">Scored (this page)</div>
          <div className="kpi-value">{summary.totalScored.toLocaleString()}</div>
        </div>
      </div>

      {feedback && (
        <div className={feedback.ok ? 'feedback-banner' : 'form-alert'} role={feedback.ok ? 'status' : 'alert'}>
          {feedback.message}
        </div>
      )}

      {pendingDelete && (
        <div className="form-alert" role="alertdialog" aria-labelledby="confirm-delete-text">
          <p id="confirm-delete-text" style={{ margin: '0 0 10px' }}>
            Delete job #{pendingDelete.job_id} “{pendingDelete.title}” and all of its applications? This cannot be
            undone.
          </p>
          <div className="row-actions">
            <button type="button" className="btn btn-danger" onClick={() => void confirmDeleteJob()}>
              Yes, delete job #{pendingDelete.job_id}
            </button>
            <button type="button" className="btn btn-secondary" onClick={() => setPendingDelete(null)}>
              Cancel
            </button>
          </div>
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

      {loadError && jobs.length > 0 && (
        <div className="form-alert" role="alert">
          {loadError} — showing the last loaded page.
        </div>
      )}
      {loadError && jobs.length === 0 ? (
        <StatePanel variant="error" title="Cannot load jobs" description={loadError} onRetry={() => void loadJobs()} />
      ) : loading && jobs.length === 0 ? (
        <StatePanel variant="loading" title="Loading jobs..." />
      ) : pagedJobs.length === 0 ? (
        <StatePanel
          variant="empty"
          title={total === 0 && statusFilter === 'all' && !searchQuery ? 'No jobs yet' : 'No matching jobs'}
          description={
            total === 0 && statusFilter === 'all' && !searchQuery
              ? 'Create the first job posting to start receiving applications.'
              : 'Try clearing the search filter or changing the status filter.'
          }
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
                          disabled={busyJobId === job.job_id}
                          onClick={() => void handleCloseJob(job)}
                        >
                          Close
                        </button>
                      )}
                      <button
                        type="button"
                        className="btn btn-danger"
                        disabled={busyJobId === job.job_id}
                        onClick={() => setPendingDelete(job)}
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
