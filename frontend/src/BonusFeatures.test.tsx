import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { ComparePage } from './pages/ComparePage';
import { MonitoringPage } from './pages/MonitoringPage';
import { TrackStatusPage } from './pages/TrackStatusPage';
import { makeApplication, makeJob, mockApi } from './test/mockApi';
import { NotificationsProvider, useNotifications } from './ui/notifications';
import { PreferencesProvider, usePreferences } from './ui/preferences';

describe('Candidate comparison', () => {
  it('shows two candidates side by side with weighted score explanations and knock-out reasons', async () => {
    mockApi({
      'GET /jobs/2001': () => ({ body: makeJob() }),
      'GET /applications/a-1': () => ({
        body: makeApplication({ breakdown: { skills: 1, experience: 0.9, education: 1, text_similarity: 0.8 } }),
      }),
      'GET /applications/a-2': () => ({
        body: makeApplication({
          application_id: 'a-2',
          candidate: { name: 'Omar KO', email: 'o@example.com' },
          score: 30,
          rank: null,
          knocked_out: true,
          missing_skills: ['java'],
          matched_skills: [],
          breakdown: { skills: 0.2, experience: 0.5, education: 0.5, text_similarity: 0.3 },
        }),
      }),
    });
    render(
      <MemoryRouter initialEntries={['/compare/2001?ids=a-1,a-2']}>
        <Routes>
          <Route path="/compare/:jobId" element={<ComparePage />} />
        </Routes>
      </MemoryRouter>
    );
    expect(await screen.findByText('Omar KO')).toBeInTheDocument();
    expect(screen.getByText('Mona Fathy')).toBeInTheDocument();
    // skills weight 0.5 × 100% = 50 pts
    expect(screen.getByText('50.0 pts')).toBeInTheDocument();
    expect(screen.getByText('Missing must-have skill: java')).toBeInTheDocument();
  });

  it('hides names under blind review', async () => {
    mockApi({
      'GET /jobs/2001': () => ({ body: makeJob({ blind_review: true }) }),
      'GET /applications/a-1': () => ({ body: makeApplication() }),
      'GET /applications/a-2': () => ({ body: makeApplication({ application_id: 'a-2' }) }),
    });
    render(
      <MemoryRouter initialEntries={['/compare/2001?ids=a-1,a-2']}>
        <Routes>
          <Route path="/compare/:jobId" element={<ComparePage />} />
        </Routes>
      </MemoryRouter>
    );
    expect(await screen.findByText('Candidate a-1')).toBeInTheDocument();
    expect(screen.queryByText('Mona Fathy')).not.toBeInTheDocument();
  });
});

describe('System monitoring', () => {
  it('shows real backend counters and degraded health', async () => {
    mockApi({
      'GET /stats': () => ({
        body: {
          applications_received: 1234, applications_scored: 1200, applications_duplicate: 3, applications_rejected: 2,
          applications_failed: 1, queue_lag: 34, applications_per_sec: 5, scored_per_sec: 4.5, requests: 99,
          jobs: 3, sse_clients: 1, uptime_sec: 600,
        },
      }),
      'GET /health': () => ({ status: 503, body: { status: 'error', code: 'UNAVAILABLE', message: 'unreachable dependencies: kafka' } }),
    });
    render(<MonitoringPage />);
    expect(await screen.findByText('1,234')).toBeInTheDocument();
    expect(screen.getByText('34')).toBeInTheDocument();
    expect(await screen.findByText(/unreachable dependencies: kafka/)).toBeInTheDocument();
  });
});

describe('Candidate tracking page', () => {
  it('shows stage and timeline without score or rank', async () => {
    mockApi({
      'GET /bonus/track/tok123456789012345678901234567890': () => ({
        body: {
          application_id: 'a-1', job_title: 'Backend Engineer', job_status: 'OPEN', stage: 'Shortlisted',
          timeline: [{ key: 'RECEIVED', label: 'Application received', done: true, at: '2026-12-01T10:00:00Z' }],
          interviews: [], checked_at: '2026-12-02T10:00:00Z',
        },
      }),
    });
    render(
      <MemoryRouter initialEntries={['/track/tok123456789012345678901234567890']}>
        <Routes>
          <Route path="/track/:token" element={<TrackStatusPage />} />
        </Routes>
      </MemoryRouter>
    );
    expect(await screen.findByText('Shortlisted')).toBeInTheDocument();
    expect(screen.getByText('Application received')).toBeInTheDocument();
    expect(screen.queryByText(/score/i)).not.toBeInTheDocument();
  });

  it('explains an invalid or expired link', async () => {
    mockApi({ 'GET /bonus/track/bad': () => ({ status: 404, body: { status: 'error', code: 'TOKEN_NOT_FOUND', message: 'x' } }) });
    render(
      <MemoryRouter initialEntries={['/track/bad']}>
        <Routes>
          <Route path="/track/:token" element={<TrackStatusPage />} />
        </Routes>
      </MemoryRouter>
    );
    expect(await screen.findByText(/invalid or has expired/)).toBeInTheDocument();
  });
});

describe('Preferences and notifications', () => {
  function Probe() {
    const { theme, toggleTheme, lang, toggleLang, t } = usePreferences();
    const { notify, items } = useNotifications();
    return (
      <div>
        <span data-testid="theme">{theme}</span>
        <span data-testid="lang">{lang}</span>
        <span data-testid="nav">{t('navJobs')}</span>
        <span data-testid="count">{items.length}</span>
        <button onClick={toggleTheme}>theme</button>
        <button onClick={toggleLang}>lang</button>
        <button onClick={() => notify('hello', 'info', 'job:1:5')}>notify</button>
      </div>
    );
  }

  it('toggles dark theme, Arabic RTL, and de-duplicates notifications by key', async () => {
    render(
      <PreferencesProvider>
        <NotificationsProvider>
          <Probe />
        </NotificationsProvider>
      </PreferencesProvider>
    );
    fireEvent.click(screen.getByText('theme'));
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe(screen.getByTestId('theme').textContent));
    fireEvent.click(screen.getByText('lang'));
    await waitFor(() => expect(document.documentElement.dir).toBe('rtl'));
    expect(screen.getByTestId('nav').textContent).toBe('الوظائف');
    act(() => {
      fireEvent.click(screen.getByText('notify'));
      fireEvent.click(screen.getByText('notify'));
    });
    expect(screen.getByTestId('count').textContent).toBe('1');
  });
});
