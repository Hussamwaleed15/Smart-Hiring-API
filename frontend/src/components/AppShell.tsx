import { useState, type FormEvent, type ReactNode } from 'react';
import { NavLink } from 'react-router-dom';
import { getRecruiterApiKey, setRecruiterApiKey } from '../api/client';
import { useNotifications } from '../ui/notifications';
import { usePreferences } from '../ui/preferences';

interface AppShellProps {
  children: ReactNode;
}

function ApiKeyControl() {
  const { t } = usePreferences();
  const [saved, setSaved] = useState<boolean>(() => Boolean(getRecruiterApiKey()));
  const [open, setOpen] = useState(false);
  const [value, setValue] = useState('');

  function submit(event: FormEvent) {
    event.preventDefault();
    setRecruiterApiKey(value);
    setSaved(Boolean(value.trim()));
    setValue('');
    setOpen(false);
  }

  if (!open) {
    return (
      <button type="button" className="btn btn-secondary sidebar-btn" onClick={() => setOpen(true)}>
        🔑 {saved ? t('apiKeySet') : t('apiKey')}
      </button>
    );
  }
  return (
    <form onSubmit={submit} className="sidebar-form" aria-label={t('apiKey')}>
      <input
        type="password"
        aria-label={t('apiKeyValue')}
        autoComplete="off"
        placeholder={t('apiKeyHint')}
        value={value}
        onChange={(e) => setValue(e.target.value)}
      />
      <div className="row-actions">
        <button type="submit" className="btn btn-primary">
          {value.trim() ? t('save') : t('clear')}
        </button>
        <button type="button" className="btn btn-secondary" onClick={() => setOpen(false)}>
          {t('cancel')}
        </button>
      </div>
    </form>
  );
}

function NotificationBell() {
  const { items, markAllRead, clear } = useNotifications();
  const { t } = usePreferences();
  const [open, setOpen] = useState(false);
  const unread = items.filter((i) => !i.read).length;
  return (
    <div className="bell-wrap">
      <button
        type="button"
        className="btn btn-secondary sidebar-btn"
        aria-expanded={open}
        aria-label={`${t('notifications')} (${unread} unread)`}
        onClick={() => {
          setOpen((v) => !v);
          markAllRead();
        }}
      >
        🔔 {t('notifications')} {unread > 0 && <span className="bell-count">{unread}</span>}
      </button>
      {open && (
        <div className="bell-panel" role="region" aria-label={t('notifications')}>
          {items.length === 0 ? (
            <p className="muted">{t('noNotifications')}</p>
          ) : (
            <ul>
              {items.map((i) => (
                <li key={i.id} className={`bell-item tone-${i.tone}`}>
                  <span>{i.message}</span>
                  <time>{new Date(i.at).toLocaleTimeString()}</time>
                </li>
              ))}
            </ul>
          )}
          {items.length > 0 && (
            <button type="button" className="btn btn-secondary" onClick={clear}>
              {t('clear')}
            </button>
          )}
        </div>
      )}
    </div>
  );
}

export function AppShell({ children }: AppShellProps) {
  const { t, theme, toggleTheme, toggleLang } = usePreferences();
  const link = ({ isActive }: { isActive: boolean }) => `nav-link${isActive ? ' active' : ''}`;
  return (
    <div className="shell">
      <a className="skip-link" href="#main-content">
        {t('skip')}
      </a>
      <aside className="sidebar" aria-label="Application">
        <div className="brand-mark">
          <span className="brand-dot" aria-hidden="true" />
          <div>
            <div>{t('brand')}</div>
            <div className="brand-tagline">{t('tagline')}</div>
          </div>
        </div>
        <nav className="nav-links" aria-label="Primary navigation">
          <NavLink to="/" end className={link}>
            💼 {t('navJobs')}
          </NavLink>
          <NavLink to="/apply" className={link}>
            📄 {t('navApply')}
          </NavLink>
          <NavLink to="/monitoring" className={link}>
            📈 {t('navMonitoring')}
          </NavLink>
        </nav>
        <div className="sidebar-footer">
          <NotificationBell />
          <button type="button" className="btn btn-secondary sidebar-btn" onClick={toggleTheme}>
            {theme === 'dark' ? `☀️ ${t('themeLight')}` : `🌙 ${t('themeDark')}`}
          </button>
          <button type="button" className="btn btn-secondary sidebar-btn" onClick={toggleLang} lang={t('language') === 'English' ? 'en' : 'ar'}>
            🌐 {t('language')}
          </button>
          <ApiKeyControl />
        </div>
      </aside>
      {/* Only the shell is translated; page content stays English, so it keeps LTR order even in Arabic mode
          (otherwise units, times and punctuation are reordered, e.g. "6 min" → "min 6"). */}
      <main id="main-content" className="app-main" dir="ltr" lang="en">
        {children}
      </main>
    </div>
  );
}
