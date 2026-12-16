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

describe('Candidate Details Drawer & Job Analytics (#35)', () => {
  it('opens candidate details drawer with CV text and saves recruiter decision', async () => {
    renderDashboard();
    const detailButtons = screen.getAllByRole('button', { name: 'Details' });
    fireEvent.click(detailButtons[0]);

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(screen.getByText('mona.fathy@example.com')).toBeInTheDocument();
    expect(screen.getByText(/Staff Backend Engineer/i)).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Drawer Decision'), {
      target: { value: 'SHORTLISTED' },
    });
    fireEvent.change(screen.getByLabelText('Recruiter Notes'), {
      target: { value: 'Ready for final interview' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save Decision' }));

    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent(/SHORTLISTED/);
    });
  });

  it('switches to Job Analytics tab and renders histogram and top skills', () => {
    renderDashboard();
    fireEvent.click(screen.getByRole('tab', { name: /Job Analytics & Histogram/i }));

    expect(screen.getByText('Score Distribution Histogram')).toBeInTheDocument();
    expect(screen.getByText('Top Candidate Skills')).toBeInTheDocument();
    expect(screen.getByText('Recruiter Decisions')).toBeInTheDocument();
    expect(screen.getByText('68.4')).toBeInTheDocument();
  });
});
