export type JobStatus = 'OPEN' | 'CLOSED';
export type ProcessingStatus = 'QUEUED' | 'SCORED' | 'FAILED';
export type Decision = 'NEW' | 'SHORTLISTED' | 'REJECTED' | 'HIRED';
export type EducationLevel = 'NONE' | 'HIGH_SCHOOL' | 'BACHELOR' | 'MASTER' | 'PHD';
/** Change types defined by the API contract (route 13/14). */
export const CHANGE_EVENT_TYPES = [
  'APPLICATION_SCORED',
  'TOP_CHANGED',
  'DECISION_CHANGED',
  'JOB_UPDATED',
  'RESCORE_COMPLETED',
  'JOB_CLOSED',
] as const;

export type ChangeEventType = (typeof CHANGE_EVENT_TYPES)[number];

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

/** Route 9. Scoring fields are null while QUEUED or FAILED. */
export interface ApplicationDetailResponse {
  application_id: string;
  job_id: number;
  candidate: CandidateInput;
  skills: string[];
  years_experience: number | null;
  education: EducationLevel | null;
  processing_status: ProcessingStatus;
  score: number | null;
  rank: number | null;
  breakdown: ScoringWeights | null;
  matched_skills: string[] | null;
  missing_skills: string[] | null;
  knocked_out: boolean;
  decision: Decision;
  job_version: number;
  scored_version: number | null;
  applied_at: string;
  scored_at: string | null;
}

/** Route 15, mirrors backend JobStatsResponse. */
export interface JobStatsResponse {
  job_id: number;
  funnel: {
    received: number;
    queued: number;
    scored: number;
    failed: number;
    knocked_out: number;
    shortlisted: number;
    rejected: number;
    hired: number;
  };
  score_histogram: Record<string, number>;
  score: { avg: number; p50: number; p90: number; max: number };
  skill_coverage: { skill: string; candidates: number; fraction: number }[];
  most_missing_required: { skill: string; missing: number }[];
  applications_per_minute: number;
  scored_per_sec: number;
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

export interface TopEntry {
  rank: number;
  application_id: string;
  name: string;
  score: number;
}

export interface ChangeEvent {
  seq: number;
  type: ChangeEventType;
  ts: string;
  application_id?: string;
  name?: string;
  score?: number;
  rank?: number | null;
  knocked_out?: boolean;
  decision?: Decision;
  version?: number;
  rescored?: number;
  top?: TopEntry[];
}

/** STATS SSE event: sent every second, not stored in the feed and has no seq. */
export interface StreamStats {
  received: number;
  scored: number;
  queued: number;
  per_sec: number;
}

export interface ChangeFeedResponse {
  job_id: number;
  next_seq: number;
  truncated: boolean;
  changes: ChangeEvent[];
}

export interface DecisionUpdateResponse {
  status: 'updated';
  application_id: string;
  decision: Decision;
}

export interface ApiErrorBody {
  status: 'error';
  code: string;
  message: string;
}

/** Route 19. */
export interface SystemStats {
  applications_received: number;
  applications_scored: number;
  applications_duplicate: number;
  applications_rejected: number;
  applications_failed: number;
  queue_lag: number;
  applications_per_sec: number;
  scored_per_sec: number;
  requests: number;
  jobs: number;
  sse_clients: number;
  uptime_sec: number;
}

export interface Interview {
  interview_id: string;
  application_id: string;
  interviewer: string;
  scheduled_at: string;
  meeting_link: string;
  notes: string;
  status: 'SCHEDULED' | 'COMPLETED' | 'CANCELLED';
  created_at: string;
}

export interface JobInterviewRow {
  interview_id: string;
  application_id: string;
  candidate: string;
  interviewer: string;
  scheduled_at: string;
  meeting_link: string;
  status: Interview['status'];
}

export interface Webhook {
  webhook_id: string;
  job_id: number;
  url: string;
  events: string[];
  created_at: string;
  signing_secret?: string;
}

export interface WebhookDelivery {
  delivery_id: number;
  event_type: string;
  event_seq: number | null;
  attempts: number;
  status_code: number | null;
  succeeded: boolean;
  error: string | null;
  delivered_at: string;
}

export interface TrackingView {
  application_id: string;
  job_title: string;
  job_status: string;
  stage: string;
  timeline: { key: string; label: string; done: boolean; at: string | null }[];
  interviews: { scheduled_at: string; status: string; meeting_link: string }[];
  checked_at: string;
}
