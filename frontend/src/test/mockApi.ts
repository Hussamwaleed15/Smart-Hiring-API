import { vi } from 'vitest';
import type {
  ApplicationDetailResponse,
  JobStatsResponse,
  JobView,
  LeaderboardEntry,
  LeaderboardResponse,
} from '../api/types';

/** Test-only data shaped exactly like the backend DTOs. Never imported by production code. */
export function makeJob(overrides: Partial<JobView> = {}): JobView {
  return {
    job_id: 2001,
    title: 'Senior Backend Engineer',
    description: 'Build ingestion and ranking services',
    location: 'Cairo',
    remote: true,
    required_skills: [
      { name: 'java', weight: 0.6, must_have: true },
      { name: 'kafka', weight: 0.4, must_have: false },
    ],
    nice_to_have_skills: ['redis'],
    min_years_experience: 3,
    min_education: 'BACHELOR',
    weights: { skills: 0.5, experience: 0.2, education: 0.1, text_similarity: 0.2 },
    top_n: 10,
    blind_review: false,
    closes_at: null,
    status: 'OPEN',
    version: 1,
    counters: { received: 3, scored: 3, knocked_out: 1, shortlisted: 1 },
    change_seq: 7,
    created_at: '2026-12-01T10:00:00Z',
    updated_at: '2026-12-01T10:00:00Z',
    ...overrides,
  };
}

export const ENTRIES: LeaderboardEntry[] = [
  { rank: 1, application_id: 'a-1', name: 'Mona Fathy', score: 96, decision: 'NEW', scored_version: 1 },
  { rank: 2, application_id: 'a-2', name: 'Karim Nabil', score: 91.5, decision: 'SHORTLISTED', scored_version: 1 },
];

export function makeLeaderboard(overrides: Partial<LeaderboardResponse> = {}): LeaderboardResponse {
  return {
    job_id: 2001,
    job_version: 1,
    change_seq: 7,
    generated_at: '2026-12-01T10:00:00Z',
    total_received: 3,
    total_scored: 3,
    total_ranked: 2,
    limit: 20,
    offset: 0,
    entries: ENTRIES,
    ...overrides,
  };
}

export function makeStats(): JobStatsResponse {
  return {
    job_id: 2001,
    funnel: { received: 3, queued: 0, scored: 3, failed: 0, knocked_out: 1, shortlisted: 1, rejected: 0, hired: 0 },
    score_histogram: { '0-10': 0, '80-90': 1, '90-100': 2 },
    score: { avg: 80.5, p50: 91.5, p90: 96, max: 96 },
    skill_coverage: [{ skill: 'java', candidates: 3, fraction: 1 }],
    most_missing_required: [{ skill: 'kafka', missing: 1 }],
    applications_per_minute: 1,
    scored_per_sec: 0.2,
  };
}

export function makeApplication(overrides: Partial<ApplicationDetailResponse> = {}): ApplicationDetailResponse {
  return {
    application_id: 'a-1',
    job_id: 2001,
    candidate: { name: 'Mona Fathy', email: 'mona@example.com' },
    skills: ['java', 'kafka'],
    years_experience: 6,
    education: 'MASTER',
    processing_status: 'SCORED',
    score: 96,
    rank: 1,
    breakdown: { skills: 100, experience: 90, education: 100, text_similarity: 80 },
    matched_skills: ['java', 'kafka'],
    missing_skills: [],
    knocked_out: false,
    decision: 'NEW',
    job_version: 1,
    scored_version: 1,
    applied_at: '2026-12-01T10:00:00Z',
    scored_at: '2026-12-01T10:00:01Z',
    ...overrides,
  };
}

export interface RecordedCall {
  method: string;
  path: string;
  body: unknown;
}

type Handler = (call: RecordedCall) => { status?: number; body: unknown } | 'network-error';

/**
 * Installs a fetch stub. Routes are matched as "METHOD /path" prefixes (query string ignored
 * unless included). Unmatched requests fail the test loudly instead of silently returning data.
 */
export function mockApi(routes: Record<string, Handler>) {
  const calls: RecordedCall[] = [];
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = new URL(String(input), 'http://localhost');
    const path = url.pathname.replace(/^\/api\/v1/, '') + url.search;
    const method = (init.method ?? 'GET').toUpperCase();
    let body: unknown = init.body;
    if (typeof init.body === 'string') body = JSON.parse(init.body);
    const call = { method, path, body };
    calls.push(call);
    if (init.signal?.aborted) throw new DOMException('Aborted', 'AbortError');
    const key = Object.keys(routes)
      .filter((k) => {
        const [m, p] = k.split(' ');
        return m === method && path.startsWith(p);
      })
      .sort((a, b) => b.length - a.length)[0];
    if (!key) throw new Error(`Unmocked request: ${method} ${path}`);
    const result = routes[key](call);
    if (result === 'network-error') throw new TypeError('Failed to fetch');
    const status = result.status ?? 200;
    return new Response(JSON.stringify(result.body), {
      status,
      headers: { 'Content-Type': 'application/json' },
    });
  });
  vi.stubGlobal('fetch', fetchMock);
  return { calls, fetchMock };
}
