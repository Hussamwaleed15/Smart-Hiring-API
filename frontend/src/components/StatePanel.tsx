interface StatePanelProps {
  variant: 'loading' | 'error' | 'empty';
  title: string;
  description?: string;
  onRetry?: () => void;
}

export function StatePanel({ variant, title, description, onRetry }: StatePanelProps) {
  const role = variant === 'error' ? 'alert' : 'status';
  return (
    <div className={`state-panel ${variant}`} role={role}>
      <h2 style={{ margin: '0 0 8px', fontSize: '1.05rem' }}>{title}</h2>
      {description && <p style={{ margin: '0 0 16px', color: 'var(--text-secondary)' }}>{description}</p>}
      {onRetry && (
        <button type="button" className="btn btn-primary" onClick={onRetry}>
          Retry
        </button>
      )}
    </div>
  );
}
