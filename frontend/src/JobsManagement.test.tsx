import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { JobsOverviewPage } from './pages/JobsOverviewPage';

function renderJobsPage() {
  return render(
    <MemoryRouter>
      <JobsOverviewPage />
    </MemoryRouter>
  );
}

describe('Jobs Management UI (#32)', () => {
  it('filters jobs by status and search text', () => {
    renderJobsPage();
    expect(screen.getByText('Senior Backend Engineer')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Closed' }));
    expect(screen.getByText('No matching jobs')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'All' }));
    fireEvent.change(screen.getByLabelText('Search jobs'), { target: { value: '2001' } });
    expect(screen.getByText('Senior Backend Engineer')).toBeInTheDocument();
  });

  it('validates scoring weights and creates a new job', async () => {
    renderJobsPage();
    fireEvent.click(screen.getByRole('button', { name: '+ New Job' }));

    fireEvent.change(screen.getByLabelText('Job Title'), {
      target: { value: 'Platform Engineer' },
    });
    fireEvent.change(screen.getByLabelText('Description'), {
      target: { value: 'Own Kubernetes and Kafka clusters' },
    });
    fireEvent.change(screen.getByLabelText('Skill name 1'), {
      target: { value: 'kubernetes' },
    });
    fireEvent.change(screen.getByLabelText('Skills'), {
      target: { value: '0.9' },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Create Job' }));
    expect(screen.getByRole('alert')).toHaveTextContent(/sum to 1.000/i);

    fireEvent.change(screen.getByLabelText('Skills'), {
      target: { value: '0.5' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Create Job' }));

    await waitFor(() => {
      expect(screen.getByText('Platform Engineer')).toBeInTheDocument();
    });
  });

  it('closes and deletes a job from the table', async () => {
    renderJobsPage();
    fireEvent.click(screen.getByRole('button', { name: 'Close' }));
    await waitFor(() => {
      expect(screen.getByText('CLOSED')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Delete' }));
    await waitFor(() => {
      expect(screen.queryByText('Senior Backend Engineer')).not.toBeInTheDocument();
    });
  });
});
