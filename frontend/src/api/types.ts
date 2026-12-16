export type JobStatus = 'OPEN' | 'CLOSED';
export type ProcessingStatus = 'QUEUED' | 'SCORED' | 'FAILED';
export type Decision = 'NEW' | 'SHORTLISTED' | 'REJECTED' | 'HIRED';
export type EducationLevel = 'NONE' | 'HIGH_SCHOOL' | 'BACHELOR' | 'MASTER' | 'PHD';
export type ChangeEventType =
  | 'RANK_UPDATED'
  | 'TOP_CHANGED'
  | 'KNOCKED_OUT'
  | 'DECISION_CHANGED'
  | 'RESCORE_STARTED'
  | 'RESCORE_DONE'
  | 'JOB_CLOSED';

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

export interface CreateJobPayload {
  job_id: number;
  title: string;
  description: string;
  location?: string | null;
  remote: boolean;
  required_skills: RequiredSkill[];
  nice_to_have_skills: string[];
  min_years_experience: number;
  min_education: EducationLevel;
  weights: ScoringWeights;
  top_n: number;
  blind_review: boolean;
  closes_at?: string | null;
}

export interface UpdateJobPayload {
  title?: string;
  description?: string;
  location?: string | null;
  remote?: boolean;
  required_skills?: RequiredSkill[];
  nice_to_have_skills?: string[];
  min_years_experience?: number;
  min_education?: EducationLevel;
  weights?: ScoringWeights;
  top_n?: number;
  blind_review?: boolean;
  closes_at?: string | null;
}

export interface JobListResponse {
  total: number;
  limit: number;
  offset: number;
  jobs: JobView[];
}

export interface CreateJobResponse {
  status: 'created';
  job_id: number;
  version: number;
}

export interface UpdateJobResponse {
  status: 'updated';
  job_id: number;
  version: number;
  rescoring: boolean;
}

export interface CloseJobResponse {
  status: 'closed';
  job_id: number;
  closed_at: string;
}

export interface DeleteJobResponse {
  status: 'deleted';
  job_id: number;
}

export interface CandidateInput {
  name: string;
  email: string;
  phone?: string;
  location?: string;
}

export interface ApplicationSubmissionPayload {
  application_id?: string;
  candidate: CandidateInput;
  cv_text: string;
  skills?: string[];
  years_experience?: number;
  education?: EducationLevel;
}

export interface ApplicationAcceptedResponse {
  status: 'accepted';
  application_id: string;
  duplicate?: boolean;
}

export interface ApplicationDetailResponse {
  application_id: string;
  job_id: number;
  candidate: CandidateInput;
  cv_text: string;
  skills: string[];
  years_experience: number;
  education: EducationLevel;
  score: number;
  rank: number | null;
  knocked_out: boolean;
  knockout_reasons: string[];
  breakdown: ScoringWeights;
  matched_skills: string[];
  missing_skills: string[];
  decision: Decision;
  notes?: string;
  processing_status: ProcessingStatus;
  scored_version: number;
  applied_at: string;
  scored_at?: string | null;
}

export interface JobSkillStat {
  skill: string;
  count: number;
}

export interface JobStatsResponse {
  job_id: number;
  version: number;
  total_received: number;
  total_scored: number;
  total_knocked_out: number;
  average_score: number;
  median_score: number;
  p90_score: number;
  score_histogram: Record<string, number>;
  top_skills: JobSkillStat[];
  decisions: Record<Decision, number>;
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

export interface LeaderboardQueryParams {
  limit?: number;
  offset?: number;
  min_score?: number;
  decision?: Decision | 'ALL';
  skill?: string;
  include_knocked_out?: boolean;
  include_breakdown?: boolean;
}

export interface ChangeEvent {
  seq: number;
  type: ChangeEventType;
  job_id: number;
  application_id?: string;
  name?: string;
  score?: number;
  old_rank?: number | null;
  new_rank?: number | null;
  decision?: Decision;
  timestamp: string;
}

export interface ChangeFeedResponse {
  job_id: number;
  after_seq: number;
  latest_seq: number;
  events: ChangeEvent[];
}

export interface DecisionUpdateResponse {
  status: 'updated';
  application_id: string;
  decision: Decision;
  notes?: string;
}

export interface ApiErrorBody {
  status: 'error';
  code: string;
  message: string;
}
