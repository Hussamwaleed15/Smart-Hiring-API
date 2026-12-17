import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { DashboardPage } from './pages/DashboardPage';
import { ENTRIES, makeJob, makeLeaderboard, makeStats, mockApi, type RecordedCall } from './test/mockApi';

function lastLeaderboardCall(calls: RecordedCall[]): RecordedCall {
  const list = calls.filter((c) => c.path.startsWith('/jobs/2001/leaderboard'));
  return list[list.length - 1];
}

function renderDashboard() {
  return render(
    <MemoryRouter initialEntries={['/dashboard/2001']}>
      <Routes>
        <Route path="/dashboard/:jobId" element={<DashboardPage />} />
        <Route path="/apply/:jobId" element={<div>Apply Route</div>} />
      </Routes>
    </MemoryRouter>
  );
}

function standardRoutes(extra = {}) {
  return mockApi({
    'GET /jobs/2001/leaderboard': () => ({ body: makeLeaderboard() }),
    'GET /jobs/2001/stats': () => ({ body: makeStats() }),
    'GET /jobs/2001': () => ({ body: makeJob() }),
    ...extra,
  });
}

describe('Live Leaderboard & SSE Dashboard (#34)', () => {
  it('sends filters to the server instead of filtering mock data locally', async () => {
    const { calls } = standardRoutes();
    renderDashboard();
    await screen.findByText('Mona Fathy');

    fireEvent.change(screen.getByLabelText('Min Score'), { target: { value: '90' } });
    fireEvent.change(screen.getByLabelText('Filter by Decision'), { target: { value: 'SHORTLISTED' } });
    fireEvent.change(screen.getByLabelText('Filter by Skill'), { target: { value: 'Kafka' } });

    await waitFor(() => {
      const last = lastLeaderboardCall(calls);
      expect(last.path).toContain('min_score=90');
      expect(last.path).toContain('decision=SHORTLISTED');
      expect(last.path).toContain('skill=kafka');
      expect(last.path).toContain('offset=0');
    });
  });

  it('requests knocked-out candidates from the server when toggled', async () => {
    const { calls } = standardRoutes();
    renderDashboard();
    await screen.findByText('Mona Fathy');
    fireEvent.click(screen.getByLabelText('Include Knocked-Out'));
    await waitFor(() => {
      const last = lastLeaderboardCall(calls);
      expect(last.path).toContain('include_knocked_out=true');
    });
  });

  it('paginates with offset and disables Next on the last page', async () => {
    const page1 = Array.from({ length: 20 }, (_, i) => ({ ...ENTRIES[0], rank: i + 1, application_id: `p-${i}`, name: `C${i}` }));
    const { calls } = standardRoutes({
      'GET /jobs/2001/leaderboard': (c: { path: string }) =>
        c.path.includes('offset=20')
          ? { body: makeLeaderboard({ offset: 20, total_ranked: 21, entries: [{ ...ENTRIES[0], rank: 21, application_id: 'p-20', name: 'Last One' }] }) }
          : { body: makeLeaderboard({ total_ranked: 21, entries: page1 }) },
    });
    renderDashboard();
    await screen.findByText('C0');
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    expect(await screen.findByText('Last One')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
    expect(calls.some((c) => c.path.includes('offset=20'))).toBe(true);
  });

  it('updates a decision through the API using the contract field and reports success', async () => {
    const { calls } = standardRoutes({
      'PATCH /applications/a-1/decision': () => ({ body: { status: 'updated', application_id: 'a-1', decision: 'HIRED' } }),
    });
    renderDashboard();
    fireEvent.change(await screen.findByLabelText('Decision for Mona Fathy'), { target: { value: 'HIRED' } });
    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent(/HIRED/));
    expect(calls.find((c) => c.method === 'PATCH')!.body).toEqual({ decision: 'HIRED' });
  });

  it('reports a failed decision update instead of faking success (finding #3)', async () => {
    standardRoutes({
      'PATCH /applications/a-1/decision': () => ({ status: 503, body: { status: 'error', code: 'UNAVAILABLE', message: 'down' } }),
    });
    renderDashboard();
    fireEvent.change(await screen.findByLabelText('Decision for Mona Fathy'), { target: { value: 'HIRED' } });
    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent(/Failed to update decision/));
  });

  it('shows an error state, not mock candidates, when the backend is unreachable', async () => {
    mockApi({ 'GET /jobs': () => 'network-error' });
    renderDashboard();
    expect(await screen.findByText('Dashboard unavailable')).toBeInTheDocument();
    expect(screen.queryByText('Mona Fathy')).not.toBeInTheDocument();
  });

  it('masks candidate names under blind review', async () => {
    standardRoutes({ 'GET /jobs/2001': () => ({ body: makeJob({ blind_review: true }) }) });
    renderDashboard();
    expect(await screen.findByText('Candidate a-1')).toBeInTheDocument();
    expect(screen.queryByText('Mona Fathy')).not.toBeInTheDocument();
  });
});
