interface ScoreBarProps {
  score: number;
}

export function ScoreBar({ score }: ScoreBarProps) {
  const clamped = Math.max(0, Math.min(100, score));
  return (
    <span aria-label={`Score ${clamped.toFixed(1)} out of 100`}>
      <span className="score-bar-track" aria-hidden="true">
        <span className="score-bar-fill" style={{ width: `${clamped}%` }} />
      </span>
      <strong>{clamped.toFixed(1)}</strong>
    </span>
  );
}
