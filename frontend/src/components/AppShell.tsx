import type { ReactNode } from 'react';
import { NavLink } from 'react-router-dom';

interface AppShellProps {
  children: ReactNode;
}

export function AppShell({ children }: AppShellProps) {
  return (
    <>
      <a className="skip-link" href="#main-content">Skip to main content</a>
      <header className="app-header">
        <div className="app-header-inner">
          <div className="brand-mark">
            <span className="brand-dot" aria-hidden="true" />
            <span>Smart Hiring</span>
          </div>
          <nav className="nav-links" aria-label="Primary navigation">
            <NavLink to="/" end className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>
              Jobs
            </NavLink>
            <NavLink to="/apply" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>
              Apply / Submit CV
            </NavLink>
            <NavLink to="/dashboard/2001" className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}>
              Live Dashboard
            </NavLink>
          </nav>
        </div>
      </header>
      <main id="main-content" className="app-main">
        {children}
      </main>
    </>
  );
}
