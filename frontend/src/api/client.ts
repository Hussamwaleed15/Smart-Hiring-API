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
  Interview,
  JobInterviewRow,
  LeaderboardResponse,
  SystemStats,
  TrackingView,
  Webhook,
  WebhookDelivery,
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

const API_KEY_STORAGE = 'smartHiring.recruiterApiKey';

/**
 * The recruiter API key (needed only when the server runs with AUTH=1) is entered at runtime and kept
 * in sessionStorage for this tab. It is never compiled into the bundle.
 */
export function getRecruiterApiKey(): string | null {
  try {
    return sessionStorage.getItem(API_KEY_STORAGE);
  } catch {
    return null;
  }
}

export function setRecruiterApiKey(key: string | null): void {
  try {
    if (key && key.trim()) sessionStorage.setItem(API_KEY_STORAGE, key.trim());
    else sessionStorage.removeItem(API_KEY_STORAGE);
  } catch {
    // storage unavailable (private mode): the key simply is not remembered
  }
}

export const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '/api/v1';

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (!headers.has('Content-Type') && !(init.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json');
  }
  const apiKey = getRecruiterApiKey();
  if (apiKey) {
    headers.set('X-API-Key', apiKey);
  }

  let response: Response;
  try {
    response = await fetch(`${API_BASE}${path}`, { ...init, headers });
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') throw err;
    throw new ApiClientError(0, 'NETWORK_ERROR', 'Cannot reach the Smart Hiring API.');
  }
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

/** True for an aborted request (superseded by a newer one); callers should ignore it silently. */
export function isAbortError(err: unknown): boolean {
  return err instanceof DOMException && err.name === 'AbortError';
}

export function describeApiError(err: unknown, fallback = 'Request failed.'): string {
  if (err instanceof ApiClientError) {
    if (err.code === 'NETWORK_ERROR') return 'Cannot reach the Smart Hiring API. Check that the backend is running.';
    return `${err.message} (${err.code})`;
  }
  return fallback;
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
  listJobs: (status: 'all' | 'open' | 'closed' = 'all', limit = 20, offset = 0, signal?: AbortSignal) =>
    apiRequest<JobListResponse>(`/jobs?status=${status}&limit=${limit}&offset=${offset}`, { signal }),
  getJob: (jobId: number, signal?: AbortSignal) => apiRequest<JobView>(`/jobs/${jobId}`, { signal }),
  getJobStats: (jobId: number, signal?: AbortSignal) =>
    apiRequest<JobStatsResponse>(`/jobs/${jobId}/stats`, { signal }),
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
    apiRequest<{ status: string; job_id: number; version: number }>(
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
  getApplication: (applicationId: string, signal?: AbortSignal) =>
    apiRequest<ApplicationDetailResponse>(`/applications/${encodeURIComponent(applicationId)}`, { signal }),
  getLeaderboard: (
    jobId: number,
    params: LeaderboardQueryParams = { limit: 20, include_breakdown: true },
    signal?: AbortSignal
  ) =>
    apiRequest<LeaderboardResponse>(`/jobs/${jobId}/leaderboard${buildLeaderboardQuery(params)}`, { signal }),
  // Contract route 11 body field is `note` (singular); the backend ignores unknown fields.
  updateDecision: (applicationId: string, decision: Decision, note?: string) =>
    apiRequest<DecisionUpdateResponse>(`/applications/${encodeURIComponent(applicationId)}/decision`, {
      method: 'PATCH',
      body: JSON.stringify(note ? { decision, note } : { decision }),
    }),
  getChanges: (jobId: number, afterSeq = 0, limit = 50, signal?: AbortSignal) =>
    apiRequest<ChangeFeedResponse>(`/jobs/${jobId}/changes?after_seq=${afterSeq}&limit=${limit}`, { signal }),
  buildStreamUrl: (jobId: number, afterSeq = 0, streamToken?: string) =>
    `${API_BASE}/jobs/${jobId}/stream?after_seq=${afterSeq}` +
    (streamToken ? `&stream_token=${encodeURIComponent(streamToken)}` : ''),
  // EventSource cannot send X-API-Key: with AUTH=1 a short-lived, job-scoped token is used instead of the key.
  issueStreamToken: (jobId: number) =>
    apiRequest<{ job_id: number; stream_token: string; expires_in: number }>(`/jobs/${jobId}/stream-token`, {
      method: 'POST',
    }),
  health: () => apiRequest<{ status: string; time: string }>('/health'),
  systemStats: (signal?: AbortSignal) => apiRequest<SystemStats>('/stats', { signal }),

  // ---- bonus routes (/api/v1/bonus/**), backward-compatible additions ----
  listInterviews: (applicationId: string, signal?: AbortSignal) =>
    apiRequest<{ application_id: string; interviews: Interview[] }>(
      `/bonus/applications/${encodeURIComponent(applicationId)}/interviews`,
      { signal }
    ),
  listJobInterviews: (jobId: number, signal?: AbortSignal) =>
    apiRequest<{ job_id: number; interviews: JobInterviewRow[] }>(`/bonus/jobs/${jobId}/interviews`, { signal }),
  scheduleInterview: (
    applicationId: string,
    body: { interviewer: string; scheduled_at: string; meeting_link?: string; notes?: string }
  ) =>
    apiRequest<Interview>(`/bonus/applications/${encodeURIComponent(applicationId)}/interviews`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
  updateInterview: (interviewId: string, body: { status?: string; scheduled_at?: string }) =>
    apiRequest<Interview>(`/bonus/interviews/${encodeURIComponent(interviewId)}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
  issueStatusLink: (applicationId: string) =>
    apiRequest<{ token: string; application_id: string; status_url: string; issued_at: string }>(
      `/bonus/applications/${encodeURIComponent(applicationId)}/status-token`,
      { method: 'POST' }
    ),
  trackApplication: (token: string, signal?: AbortSignal) =>
    apiRequest<TrackingView>(`/bonus/track/${encodeURIComponent(token)}`, { signal }),
  listWebhooks: (jobId: number, signal?: AbortSignal) =>
    apiRequest<{ job_id: number; webhooks: Webhook[] }>(`/bonus/jobs/${jobId}/webhooks`, { signal }),
  registerWebhook: (jobId: number, url: string, events: string[]) =>
    apiRequest<Webhook>(`/bonus/jobs/${jobId}/webhooks`, { method: 'POST', body: JSON.stringify({ url, events }) }),
  deleteWebhook: (jobId: number, webhookId: string) =>
    apiRequest<{ status: string }>(`/bonus/jobs/${jobId}/webhooks/${encodeURIComponent(webhookId)}`, {
      method: 'DELETE',
    }),
  listWebhookDeliveries: (jobId: number, webhookId: string, signal?: AbortSignal) =>
    apiRequest<{ webhook_id: string; deliveries: WebhookDelivery[] }>(
      `/bonus/jobs/${jobId}/webhooks/${encodeURIComponent(webhookId)}/deliveries`,
      { signal }
    ),
};
