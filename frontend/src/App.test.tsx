import { render, screen, fireEvent } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { StatePanel } from './components/StatePanel';

describe('Smart Hiring Frontend Foundation (#31)', () => {
  it('renders the jobs overview with accessible skip link and navigation', () => {
    window.history.pushState({}, '', '/');
    render(<App />);
    expect(screen.getByText('Skip to main content')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /Open Positions/i })).toBeInTheDocument();
    expect(screen.getByText('Senior Backend Engineer')).toBeInTheDocument();
  });

  it('renders the official /dashboard/:jobId route with top ranked candidates', () => {
    window.history.pushState({}, '', '/dashboard/2001');
    render(<App />);
    expect(screen.getByRole('heading', { name: /Live Ranking Dashboard — Job #2001/i })).toBeInTheDocument();
    expect(screen.getByText('Mona Fathy')).toBeInTheDocument();
  });

  it('renders accessible error state and invokes retry handler', () => {
    const onRetry = vi.fn();
    render(<StatePanel variant="error" title="API unavailable" description="503 UNAVAILABLE" onRetry={onRetry} />);
    expect(screen.getByRole('alert')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Retry/i }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });
});
