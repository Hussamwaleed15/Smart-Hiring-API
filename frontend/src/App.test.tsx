import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { StatePanel } from './components/StatePanel';
import { makeJob, makeLeaderboard, makeStats, mockApi } from './test/mockApi';

describe('Smart Hiring Frontend Foundation (#31)', () => {
  it('renders the jobs overview from the live API with skip link and navigation', async () => {
    mockApi({ 'GET /jobs': () => ({ body: { total: 1, limit: 10, offset: 0, jobs: [makeJob()] } }) });
    window.history.pushState({}, '', '/');
    render(<App />);
    expect(screen.getByText('Skip to main content')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /Open Positions/i })).toBeInTheDocument();
    expect(await screen.findByText('Senior Backend Engineer')).toBeInTheDocument();
  });

  it('shows a real empty state — never mock jobs — when the database has no jobs (finding #1)', async () => {
    mockApi({ 'GET /jobs': () => ({ body: { total: 0, limit: 10, offset: 0, jobs: [] } }) });
    window.history.pushState({}, '', '/');
    render(<App />);
    expect(await screen.findByText('No jobs yet')).toBeInTheDocument();
    expect(screen.queryByText('Senior Backend Engineer')).not.toBeInTheDocument();
  });

  it('shows an error state with retry — never mock jobs — when the API is down', async () => {
    mockApi({ 'GET /jobs': () => 'network-error' });
    window.history.pushState({}, '', '/');
    render(<App />);
    expect(await screen.findByText('Cannot load jobs')).toBeInTheDocument();
    expect(screen.queryByText('Senior Backend Engineer')).not.toBeInTheDocument();
  });

  it('renders the candidate tracking page without recruiter navigation or the API-key control', async () => {
    mockApi({
      'GET /bonus/track/tok123456789012345678901234567890': () => ({
        body: {
          application_id: 'a-1', job_title: 'Backend Engineer', job_status: 'OPEN', stage: 'Shortlisted',
          timeline: [{ key: 'RECEIVED', label: 'Application received', done: true, at: '2026-12-01T10:00:00Z' }],
          interviews: [], checked_at: '2026-12-02T10:00:00Z',
        },
      }),
    });
    window.history.pushState({}, '', '/track/tok123456789012345678901234567890');
    render(<App />);
    expect(await screen.findByText('Your application')).toBeInTheDocument();
    expect(screen.queryByText(/Recruiter API key/)).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /System monitoring/ })).not.toBeInTheDocument();
  });

  it('renders the /dashboard/:jobId route with ranked candidates', async () => {
    mockApi({
      'GET /jobs/2001/leaderboard': () => ({ body: makeLeaderboard() }),
      'GET /jobs/2001/stats': () => ({ body: makeStats() }),
      'GET /jobs/2001': () => ({ body: makeJob() }),
    });
    window.history.pushState({}, '', '/dashboard/2001');
    render(<App />);
    expect(
      await screen.findByRole('heading', { name: /Live Ranking Dashboard — Job #2001/i })
    ).toBeInTheDocument();
    expect(await screen.findByText('Mona Fathy')).toBeInTheDocument();
  });

  it('renders accessible error state and invokes retry handler', () => {
    const onRetry = vi.fn();
    render(<StatePanel variant="error" title="API unavailable" description="503 UNAVAILABLE" onRetry={onRetry} />);
    expect(screen.getByRole('alert')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Retry/i }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });
});
