import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from 'react';

export type NotificationTone = 'info' | 'success' | 'warning' | 'danger';

export interface AppNotification {
  id: string;
  message: string;
  tone: NotificationTone;
  at: number;
  read: boolean;
}

interface NotificationsApi {
  items: AppNotification[];
  toasts: AppNotification[];
  /** `key` de-duplicates (e.g. `job:seq`), so SSE replay after a reconnect never notifies twice. */
  notify: (message: string, tone?: NotificationTone, key?: string) => void;
  dismissToast: (id: string) => void;
  markAllRead: () => void;
  clear: () => void;
}

const NotificationsContext = createContext<NotificationsApi | null>(null);
const MAX_ITEMS = 50;
const TOAST_MS = 5000;

export function NotificationsProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<AppNotification[]>([]);
  const [toasts, setToasts] = useState<AppNotification[]>([]);
  const seen = useRef<Set<string>>(new Set());

  const dismissToast = useCallback((id: string) => setToasts((prev) => prev.filter((t) => t.id !== id)), []);

  const notify = useCallback(
    (message: string, tone: NotificationTone = 'info', key?: string) => {
      const id = key ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`;
      if (seen.current.has(id)) return;
      seen.current.add(id);
      const item: AppNotification = { id, message, tone, at: Date.now(), read: false };
      setItems((prev) => [item, ...prev].slice(0, MAX_ITEMS));
      setToasts((prev) => [item, ...prev].slice(0, 4));
      setTimeout(() => dismissToast(id), TOAST_MS);
    },
    [dismissToast]
  );

  const value = useMemo(
    () => ({
      items,
      toasts,
      notify,
      dismissToast,
      markAllRead: () => setItems((prev) => prev.map((i) => ({ ...i, read: true }))),
      clear: () => setItems([]),
    }),
    [items, toasts, notify, dismissToast]
  );

  return (
    <NotificationsContext.Provider value={value}>
      {children}
      <div className="toast-stack" aria-live="polite" aria-atomic="false">
        {toasts.map((t) => (
          <div key={t.id} className={`toast toast-${t.tone}`} role="status">
            <span>{t.message}</span>
            <button type="button" className="toast-close" aria-label="Dismiss" onClick={() => dismissToast(t.id)}>
              ×
            </button>
          </div>
        ))}
      </div>
    </NotificationsContext.Provider>
  );
}

const noop: NotificationsApi = {
  items: [],
  toasts: [],
  notify: () => undefined,
  dismissToast: () => undefined,
  markAllRead: () => undefined,
  clear: () => undefined,
};

export function useNotifications(): NotificationsApi {
  return useContext(NotificationsContext) ?? noop;
}
