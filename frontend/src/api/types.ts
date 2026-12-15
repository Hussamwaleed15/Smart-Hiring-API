export type JobStatus = 'OPEN' | 'CLOSED';
export type ProcessingStatus = 'QUEUED' | 'SCORED' | 'FAILED';
export type Decision = 'NEW' | 'SHORTLISTED' | 'REJECTED' | 'HIRED';
export type EducationLevel = 'NONE' | 'HIGH_SCHOOL' | 'BACHELOR' | 'MASTER' | 'PHD';

export interface RequiredSkill {
  name: string;
  weight: number;
  must_have: boolean;
}

export interface ScoringWeights {
  skills: number;
  experience: number;
  education: number;
  text_similarity: number;
}

export interface JobCounters {
  received: number;
  scored: number;
  knocked_out: number;
  shortlisted: number;
}

export interface JobView {
  job_id: number;
  title: string;
  description: string;
  location: string | null;
  remote: boolean;
  required_skills: RequiredSkill[];
  nice_to_have_skills: string[];
  min_years_experience: number;
  min_education: EducationLevel;
  weights: ScoringWeights;
  top_n: number;
  blind_review: boolean;
  closes_at: string | null;
  status: JobStatus;
  version: number;
  counters: JobCounters;
  change_seq: number;
  created_at: string;
  updated_at: string;
}

export interface LeaderboardEntry {
  rank: number | null;
  application_id: string;
  name: string;
  score: number;
  decision: Decision;
  scored_version: number;
  breakdown?: ScoringWeights;
  matched_skills?: string[];
  missing_skills?: string[];
}

export interface LeaderboardResponse {
  job_id: number;
  job_version: number;
  change_seq: number;
  generated_at: string;
  total_received: number;
  total_scored: number;
  total_ranked: number;
  limit: number;
  offset: number;
  entries: LeaderboardEntry[];
}

export interface ApiErrorBody {
  status: 'error';
  code: string;
  message: string;
}
