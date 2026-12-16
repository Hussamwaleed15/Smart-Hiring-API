import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { DashboardPage } from './pages/DashboardPage';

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

describe('Live Leaderboard & SSE Dashboard (#34)', () => {
  it('filters candidates by min score, decision, and skill', () => {
    renderDashboard();
    expect(screen.getByText('Mona Fathy')).toBeInTheDocument();
    expect(screen.getByText('Sara Ali')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Min Score'), { target: { value: '90' } });
    expect(screen.queryByText('Sara Ali')).not.toBeInTheDocument();
    expect(screen.getByText('Mona Fathy')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Filter by Decision'), {
      target: { value: 'SHORTLISTED' },
    });
    expect(screen.getByText('Karim Nabil')).toBeInTheDocument();
    expect(screen.queryByText('Mona Fathy')).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Filter by Decision'), { target: { value: 'ALL' } });
    fireEvent.change(screen.getByLabelText('Min Score'), { target: { value: '' } });
    fireEvent.change(screen.getByLabelText('Filter by Skill'), { target: { value: 'kafka' } });
    expect(screen.getByText('Mona Fathy')).toBeInTheDocument();
    expect(screen.queryByText('Sara Ali')).not.toBeInTheDocument();
  });

  it('toggles knocked-out candidates into the leaderboard', () => {
    renderDashboard();
    expect(screen.queryByText('Tarek Adel')).not.toBeInTheDocument();

    fireEvent.click(screen.getByLabelText('Include Knocked-Out'));
    expect(screen.getByText('Tarek Adel')).toBeInTheDocument();
  });

  it('updates recruiter decision inline and logs a change event', async () => {
    renderDashboard();
    const select = screen.getByLabelText('Decision for Mona Fathy');
    fireEvent.change(select, { target: { value: 'HIRED' } });

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent(/HIRED/);
    });
  });
});
