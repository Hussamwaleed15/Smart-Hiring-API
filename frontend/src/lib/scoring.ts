import type { ApplicationDetailResponse, JobView, ScoringWeights } from '../api/types';

export const COMPONENTS: { key: keyof ScoringWeights; label: string }[] = [
  { key: 'skills', label: 'Skills' },
  { key: 'experience', label: 'Experience' },
  { key: 'education', label: 'Education' },
  { key: 'text_similarity', label: 'Text similarity' },
];

/** Breakdown components come as 0–1 fractions (contract) or 0–100; normalise to 0–100. */
export function componentPercent(value: number | null | undefined, all: ScoringWeights | null | undefined): number | null {
  if (typeof value !== 'number') return null;
  const fractional = all ? Object.values(all).every((v) => typeof v === 'number' && v <= 1) : value <= 1;
  return fractional ? value * 100 : value;
}

/** Points each component contributes to the overall score: weight × component (score = Σ weight·component). */
export function contributions(app: ApplicationDetailResponse, job: JobView) {
  return COMPONENTS.map(({ key, label }) => {
    const pct = componentPercent(app.breakdown?.[key], app.breakdown);
    const weight = job.weights[key];
    return { key, label, weight, percent: pct, points: pct === null ? null : pct * weight };
  });
}

/** Knock-out reasons derivable from the API: required must-have skills reported as missing. */
export function knockoutReasons(app: ApplicationDetailResponse, job: JobView): string[] {
  if (!app.knocked_out) return [];
  const missing = new Set((app.missing_skills ?? []).map((s) => s.toLowerCase()));
  const reasons = job.required_skills
    .filter((s) => s.must_have && missing.has(s.name.toLowerCase()))
    .map((s) => `Missing must-have skill: ${s.name}`);
  return reasons.length > 0 ? reasons : ['Did not meet a must-have requirement'];
}

export function displayName(app: { application_id: string; candidate?: { name: string }; name?: string }, blind: boolean) {
  return blind ? `Candidate ${app.application_id}` : (app.candidate?.name ?? app.name ?? app.application_id);
}
