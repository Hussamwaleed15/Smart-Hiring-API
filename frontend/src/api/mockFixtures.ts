import type { JobView, LeaderboardResponse } from './types';

export const MOCK_JOBS: JobView[] = [
  {
    job_id: 2001,
    title: 'Senior Backend Engineer',
    description: 'Build high-throughput event pipelines with Kafka and Redis.',
    location: 'Cairo',
    remote: true,
    required_skills: [
      { name: 'python', weight: 5, must_have: true },
      { name: 'kafka', weight: 3, must_have: false },
      { name: 'redis', weight: 2, must_have: false },
    ],
    nice_to_have_skills: ['docker', 'kubernetes'],
    min_years_experience: 3,
    min_education: 'BACHELOR',
    weights: { skills: 0.5, experience: 0.2, education: 0.1, text_similarity: 0.2 },
    top_n: 10,
    blind_review: false,
    closes_at: null,
    status: 'OPEN',
    version: 1,
    counters: { received: 12873, scored: 12850, knocked_out: 412, shortlisted: 5 },
    change_seq: 12911,
    created_at: '2025-02-01T09:00:00Z',
    updated_at: '2025-02-01T09:14:31Z',
  },
];

export const MOCK_LEADERBOARD: LeaderboardResponse = {
  job_id: 2001,
  job_version: 1,
  change_seq: 12911,
  generated_at: '2025-02-01T09:14:31Z',
  total_received: 12873,
  total_scored: 12850,
  total_ranked: 12438,
  limit: 20,
  offset: 0,
  entries: [
    { rank: 1, application_id: 'run1-2001-009311', name: 'Mona Fathy', score: 96.0, decision: 'NEW', scored_version: 1 },
    { rank: 2, application_id: 'run1-2001-000977', name: 'Karim Nabil', score: 95.5, decision: 'SHORTLISTED', scored_version: 1 },
    { rank: 3, application_id: 'run1-2001-000042', name: 'Sara Ali', score: 71.5, decision: 'NEW', scored_version: 1 },
  ],
};
