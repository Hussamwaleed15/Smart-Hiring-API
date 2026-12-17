import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AppShell } from './components/AppShell';
import { StatePanel } from './components/StatePanel';
import { ApplyPage } from './pages/ApplyPage';
import { ComparePage } from './pages/ComparePage';
import { DashboardPage } from './pages/DashboardPage';
import { JobsOverviewPage } from './pages/JobsOverviewPage';
import { MonitoringPage } from './pages/MonitoringPage';
import { ReportPage } from './pages/ReportPage';
import { TrackStatusPage } from './pages/TrackStatusPage';
import { NotificationsProvider } from './ui/notifications';
import { PreferencesProvider } from './ui/preferences';

function RecruiterApp() {
  return (
    <AppShell>
      <Routes>
        <Route path="/" element={<JobsOverviewPage />} />
        <Route path="/apply" element={<ApplyPage />} />
        <Route path="/apply/:jobId" element={<ApplyPage />} />
        <Route path="/dashboard/:jobId" element={<DashboardPage />} />
        <Route path="/compare/:jobId" element={<ComparePage />} />
        <Route path="/report/:jobId" element={<ReportPage />} />
        <Route path="/monitoring" element={<MonitoringPage />} />
        <Route
          path="*"
          element={
            <StatePanel
              variant="empty"
              title="Page not found"
              description="Use the navigation bar to open Jobs, Apply, or a Live Dashboard."
            />
          }
        />
      </Routes>
    </AppShell>
  );
}

export function App() {
  return (
    <PreferencesProvider>
    <NotificationsProvider>
    <BrowserRouter>
      <Routes>
        {/* Candidate-facing page: no recruiter navigation, API-key control or notifications. */}
        <Route
          path="/track/:token"
          element={
            <main id="main-content" className="app-main candidate-main" dir="ltr" lang="en">
              <TrackStatusPage />
            </main>
          }
        />
        <Route path="/*" element={<RecruiterApp />} />
      </Routes>
    </BrowserRouter>
    </NotificationsProvider>
    </PreferencesProvider>
  );
}

export default App;
