import type { ApiErrorBody, JobView, LeaderboardResponse } from './types';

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

const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '/api/v1';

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
      // keep fallback HTTP error
    }
    throw new ApiClientError(response.status, code, message);
  }
  return (await response.json()) as T;
}

export const smartHiringApi = {
  listJobs: (status: 'all' | 'open' | 'closed' = 'all') =>
    apiRequest<{ total: number; limit: number; offset: number; jobs: JobView[] }>(
      `/jobs?status=${status}`
    ),
  getJob: (jobId: number) => apiRequest<JobView>(`/jobs/${jobId}`),
  getLeaderboard: (jobId: number, limit = 20) =>
    apiRequest<LeaderboardResponse>(`/jobs/${jobId}/leaderboard?limit=${limit}&include=breakdown`),
  health: () => apiRequest<{ status: string; time: string }>('/health'),
};
