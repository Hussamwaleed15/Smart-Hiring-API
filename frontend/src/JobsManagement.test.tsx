import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import type { JobView } from './api/types';
import { JobsOverviewPage } from './pages/JobsOverviewPage';
import { makeJob, mockApi } from './test/mockApi';

function renderJobsPage() {
  return render(
    <MemoryRouter>
      <JobsOverviewPage />
    </MemoryRouter>
  );
}

function jobsBackend(initial: JobView[]) {
  let jobs = [...initial];
  const api = mockApi({
    'GET /jobs': (c) => {
      const status = new URL(c.path, 'http://x').searchParams.get('status');
      const list = jobs.filter((j) => status === 'all' || j.status === status?.toUpperCase());
      return { body: { total: list.length, limit: 10, offset: 0, jobs: list } };
    },
    'POST /jobs/2001/close': () => {
      jobs = jobs.map((j) => (j.job_id === 2001 ? { ...j, status: 'CLOSED' } : j));
      return { body: { status: 'closed', job_id: 2001, closed_at: 'now' } };
    },
    'DELETE /jobs/2001': () => {
      jobs = jobs.filter((j) => j.job_id !== 2001);
      return { body: { status: 'deleted', job_id: 2001 } };
    },
    'POST /jobs': (c) => {
      const p = c.body as JobView;
      jobs = [makeJob({ job_id: p.job_id, title: p.title }), ...jobs];
      return { status: 201, body: { status: 'created', job_id: p.job_id, version: 1 } };
    },
  });
  return api;
}

describe('Jobs Management UI (#32)', () => {
  it('requests the status filter from the server and searches within the page', async () => {
    const { calls } = jobsBackend([makeJob()]);
    renderJobsPage();
    expect(await screen.findByText('Senior Backend Engineer')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Closed' }));
    expect(await screen.findByText('No matching jobs')).toBeInTheDocument();
    expect(calls.some((c) => c.path.includes('status=closed'))).toBe(true);

    fireEvent.click(screen.getByRole('button', { name: 'All' }));
    await screen.findByText('Senior Backend Engineer');
    fireEvent.change(screen.getByLabelText('Search jobs'), { target: { value: '2001' } });
    expect(screen.getByText('Senior Backend Engineer')).toBeInTheDocument();
  });

  it('validates scoring weights and creates a job through the API', async () => {
    const { calls } = jobsBackend([makeJob()]);
    renderJobsPage();
    await screen.findByText('Senior Backend Engineer');
    fireEvent.click(screen.getByRole('button', { name: '+ New Job' }));
    fireEvent.change(screen.getByLabelText('Job Title'), { target: { value: 'Platform Engineer' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Own Kubernetes and Kafka clusters' } });
    fireEvent.change(screen.getByLabelText('Skill name 1'), { target: { value: 'kubernetes' } });
    fireEvent.change(screen.getByLabelText('Skills'), { target: { value: '0.9' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create Job' }));
    expect(screen.getByRole('alert')).toHaveTextContent(/sum to 1.000/i);

    fireEvent.change(screen.getByLabelText('Skills'), { target: { value: '0.5' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create Job' }));
    await waitFor(() => expect(screen.getByText('Platform Engineer')).toBeInTheDocument());
    expect(calls.some((c) => c.method === 'POST' && c.path === '/jobs')).toBe(true);
  });

  it('keeps the modal open and shows the backend error when create fails (finding #3)', async () => {
    mockApi({
      'GET /jobs': () => ({ body: { total: 0, limit: 10, offset: 0, jobs: [] } }),
      'POST /jobs': () => ({ status: 409, body: { status: 'error', code: 'JOB_ALREADY_EXISTS', message: 'exists' } }),
    });
    renderJobsPage();
    await screen.findByText('No jobs yet');
    fireEvent.click(screen.getByRole('button', { name: '+ New Job' }));
    fireEvent.change(screen.getByLabelText('Job Title'), { target: { value: 'X' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Y' } });
    fireEvent.change(screen.getByLabelText('Skill name 1'), { target: { value: 'java' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create Job' }));
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent(/JOB_ALREADY_EXISTS/));
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('closes, then deletes only after confirmation', async () => {
    const { calls } = jobsBackend([makeJob()]);
    renderJobsPage();
    fireEvent.click(await screen.findByRole('button', { name: 'Close' }));
    await waitFor(() => expect(screen.getByText('CLOSED')).toBeInTheDocument());

    fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
    fireEvent.click(screen.getByRole('button', { name: /Yes, delete job #2001/ }));
    await waitFor(() => expect(screen.queryByText('Senior Backend Engineer')).not.toBeInTheDocument());
    expect(calls.some((c) => c.method === 'DELETE' && c.path === '/jobs/2001')).toBe(true);
  });
});
