import type {
  ApiErrorBody,
  ApplicationAcceptedResponse,
  ApplicationDetailResponse,
  ApplicationSubmissionPayload,
  ChangeFeedResponse,
  CloseJobResponse,
  CreateJobPayload,
  CreateJobResponse,
  Decision,
  DecisionUpdateResponse,
  DeleteJobResponse,
  JobListResponse,
  JobStatsResponse,
  JobView,
  LeaderboardQueryParams,
  LeaderboardResponse,
  UpdateJobPayload,
  UpdateJobResponse,
} from './types';

export class ApiClientError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiClientError';
    this.status = status;
    this.code = code;
  }
}

export const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '/api/v1';

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (!headers.has('Content-Type') && !(init.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json');
  }
  const apiKey = import.meta.env.VITE_API_KEY;
  if (apiKey) {
    headers.set('X-API-Key', apiKey);
  }

  const response = await fetch(`${API_BASE}${path}`, { ...init, headers });
  if (!response.ok) {
    let code = `HTTP_${response.status}`;
    let message = response.statusText || 'Request failed';
    try {
      const body = (await response.json()) as Partial<ApiErrorBody>;
      if (body.code) code = body.code;
      if (body.message) message = body.message;
    } catch {
      code = `HTTP_${response.status}`;
    }
    throw new ApiClientError(response.status, code, message);
  }
  return (await response.json()) as T;
}

export function buildLeaderboardQuery(params: LeaderboardQueryParams = {}): string {
  const search = new URLSearchParams();
  if (params.limit !== undefined) search.set('limit', String(params.limit));
  if (params.offset !== undefined) search.set('offset', String(params.offset));
  if (params.min_score !== undefined && params.min_score > 0) {
    search.set('min_score', String(params.min_score));
  }
  if (params.decision && params.decision !== 'ALL') {
    search.set('decision', params.decision);
  }
  if (params.skill && params.skill.trim().length > 0) {
    search.set('skill', params.skill.trim().toLowerCase());
  }
  if (params.include_knocked_out) {
    search.set('include_knocked_out', 'true');
  }
  if (params.include_breakdown) {
    search.set('include', 'breakdown');
  }
  const serialized = search.toString();
  return serialized ? `?${serialized}` : '';
}

export const smartHiringApi = {
  listJobs: (status: 'all' | 'open' | 'closed' = 'all', limit = 20, offset = 0) =>
    apiRequest<JobListResponse>(`/jobs?status=${status}&limit=${limit}&offset=${offset}`),
  getJob: (jobId: number) => apiRequest<JobView>(`/jobs/${jobId}`),
  getJobStats: (jobId: number) => apiRequest<JobStatsResponse>(`/jobs/${jobId}/stats`),
  createJob: (payload: CreateJobPayload) =>
    apiRequest<CreateJobResponse>('/jobs', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  updateJob: (jobId: number, payload: UpdateJobPayload) =>
    apiRequest<UpdateJobResponse>(`/jobs/${jobId}`, {
      method: 'PATCH',
      body: JSON.stringify(payload),
    }),
  closeJob: (jobId: number) =>
    apiRequest<CloseJobResponse>(`/jobs/${jobId}/close`, {
      method: 'POST',
    }),
  deleteJob: (jobId: number) =>
    apiRequest<DeleteJobResponse>(`/jobs/${jobId}`, {
      method: 'DELETE',
    }),
  triggerRescore: (jobId: number) =>
    apiRequest<{ status: string; job_id: number; version: number; applications_queued: number }>(
      `/jobs/${jobId}/rescore`,
      { method: 'POST' }
    ),
  submitApplication: (jobId: number, payload: ApplicationSubmissionPayload) =>
    apiRequest<ApplicationAcceptedResponse>(`/jobs/${jobId}/applications`, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  uploadCvApplication: (jobId: number, formData: FormData) =>
    apiRequest<ApplicationAcceptedResponse>(`/jobs/${jobId}/applications/upload`, {
      method: 'POST',
      body: formData,
    }),
  getApplication: (applicationId: string) =>
    apiRequest<ApplicationDetailResponse>(`/applications/${encodeURIComponent(applicationId)}`),
  getLeaderboard: (jobId: number, params: LeaderboardQueryParams = { limit: 20, include_breakdown: true }) =>
    apiRequest<LeaderboardResponse>(`/jobs/${jobId}/leaderboard${buildLeaderboardQuery(params)}`),
  updateDecision: (applicationId: string, decision: Decision, notes?: string) =>
    apiRequest<DecisionUpdateResponse>(`/applications/${encodeURIComponent(applicationId)}/decision`, {
      method: 'PATCH',
      body: JSON.stringify(notes ? { decision, notes } : { decision }),
    }),
  getChanges: (jobId: number, afterSeq = 0, limit = 50) =>
    apiRequest<ChangeFeedResponse>(`/jobs/${jobId}/changes?after_seq=${afterSeq}&limit=${limit}`),
  buildStreamUrl: (jobId: number, afterSeq = 0) =>
    `${API_BASE}/jobs/${jobId}/stream?after_seq=${afterSeq}`,
  health: () => apiRequest<{ status: string; time: string }>('/health'),
};
