interface StatusBadgeProps {
  label: string;
}

export function StatusBadge({ label }: StatusBadgeProps) {
  const normalized = label.toLowerCase().replace(/[^a-z]/g, '');
  return <span className={`badge badge-${normalized}`}>{label}</span>;
}
