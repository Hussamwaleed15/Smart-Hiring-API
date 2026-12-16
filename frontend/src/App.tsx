import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AppShell } from './components/AppShell';
import { StatePanel } from './components/StatePanel';
import { ApplyPage } from './pages/ApplyPage';
import { DashboardPage } from './pages/DashboardPage';
import { JobsOverviewPage } from './pages/JobsOverviewPage';

export function App() {
  return (
    <BrowserRouter>
      <AppShell>
        <Routes>
          <Route path="/" element={<JobsOverviewPage />} />
          <Route path="/apply" element={<ApplyPage />} />
          <Route path="/apply/:jobId" element={<ApplyPage />} />
          <Route path="/dashboard/:jobId" element={<DashboardPage />} />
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
    </BrowserRouter>
  );
}

export default App;
