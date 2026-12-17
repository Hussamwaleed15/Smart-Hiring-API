import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { DashboardPage } from './pages/DashboardPage';
import { makeApplication, makeJob, makeLeaderboard, makeStats, mockApi } from './test/mockApi';

function renderDashboard() {
  return render(
    <MemoryRouter initialEntries={['/dashboard/2001']}>
      <Routes>
        <Route path="/dashboard/:jobId" element={<DashboardPage />} />
      </Routes>
    </MemoryRouter>
  );
}

describe('Candidate Details Drawer & Job Analytics (#35)', () => {
  it('loads route 9 in the drawer and saves the decision with `note` (finding #9)', async () => {
    const { calls } = mockApi({
      'GET /jobs/2001/leaderboard': () => ({ body: makeLeaderboard() }),
      'GET /jobs/2001/stats': () => ({ body: makeStats() }),
      'GET /jobs/2001': () => ({ body: makeJob() }),
      'GET /applications/a-1': () => ({ body: makeApplication() }),
      'GET /bonus/applications/a-1/interviews': () => ({ body: { application_id: 'a-1', interviews: [] } }),
      'PATCH /applications/a-1/decision': () => ({
        body: { status: 'updated', application_id: 'a-1', decision: 'SHORTLISTED' },
      }),
    });
    renderDashboard();
    fireEvent.click((await screen.findAllByRole('button', { name: 'Details' }))[0]);

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(await screen.findByText('mona@example.com')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Drawer Decision'), { target: { value: 'SHORTLISTED' } });
    fireEvent.change(screen.getByLabelText('Recruiter Note'), { target: { value: 'Ready for final interview' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save Decision' }));

    await waitFor(() => expect(screen.getByText('Decision saved: SHORTLISTED.')).toBeInTheDocument());
    expect(calls.find((c) => c.method === 'PATCH')!.body).toEqual({
      decision: 'SHORTLISTED',
      note: 'Ready for final interview',
    });
  });

  it('renders analytics from the real route 15 shape', async () => {
    mockApi({
      'GET /jobs/2001/leaderboard': () => ({ body: makeLeaderboard() }),
      'GET /jobs/2001/stats': () => ({ body: makeStats() }),
      'GET /jobs/2001': () => ({ body: makeJob() }),
    });
    renderDashboard();
    await screen.findByText('Mona Fathy');
    fireEvent.click(screen.getByRole('tab', { name: /Job Analytics/i }));

    expect(await screen.findByText('Score Distribution Histogram')).toBeInTheDocument();
    expect(screen.getByText('Hiring Funnel')).toBeInTheDocument();
    expect(screen.getByText('Skill Coverage')).toBeInTheDocument();
    expect(screen.getByText('80.5')).toBeInTheDocument();
  });
});
