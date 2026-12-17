import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { describeApiError, smartHiringApi } from '../api/client';
import type { Webhook, WebhookDelivery } from '../api/types';
import { StatePanel } from './StatePanel';

const EVENTS = ['TOP_CHANGED', 'APPLICATION_SCORED', 'DECISION_CHANGED', 'JOB_UPDATED', 'RESCORE_COMPLETED', 'JOB_CLOSED'];

/** Register, list and delete webhooks for a job and inspect their recorded deliveries. */
export function WebhooksPanel({ jobId }: { jobId: number }) {
  const [hooks, setHooks] = useState<Webhook[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [url, setUrl] = useState('');
  const [events, setEvents] = useState<string[]>(['TOP_CHANGED', 'DECISION_CHANGED']);
  const [secret, setSecret] = useState<string | null>(null);
  const [open, setOpen] = useState<string | null>(null);
  const [deliveries, setDeliveries] = useState<WebhookDelivery[]>([]);

  const load = useCallback(async () => {
    try {
      setHooks((await smartHiringApi.listWebhooks(jobId)).webhooks);
      setError(null);
    } catch (err) {
      setError(describeApiError(err, 'Could not load webhooks.'));
    }
  }, [jobId]);

  useEffect(() => {
    void load();
  }, [load]);

  async function register(e: FormEvent) {
    e.preventDefault();
    setSecret(null);
    try {
      const created = await smartHiringApi.registerWebhook(jobId, url.trim(), events);
      setSecret(created.signing_secret ?? null);
      setUrl('');
      await load();
    } catch (err) {
      setError(describeApiError(err, 'Could not register the webhook.'));
    }
  }

  async function showDeliveries(id: string) {
    setOpen(id);
    try {
      setDeliveries((await smartHiringApi.listWebhookDeliveries(jobId, id)).deliveries);
    } catch (err) {
      setError(describeApiError(err, 'Could not load deliveries.'));
    }
  }

  return (
    <div className="analytics-stack">
      <div className="card">
        <h2 style={{ marginTop: 0, fontSize: '1.1rem' }}>Register webhook</h2>
        <p className="muted" style={{ fontSize: '0.85rem' }}>
          Events are POSTed as JSON with an <code>X-SmartHiring-Signature: sha256=…</code> HMAC header. Only public
          http(s) hosts are accepted (private, loopback and link-local addresses are refused).
        </p>
        {error && (
          <div className="form-alert" role="alert">
            {error}
          </div>
        )}
        {secret && (
          <div className="feedback-banner" role="status">
            Signing secret (shown once — store it now): <code>{secret}</code>
          </div>
        )}
        <form className="modal-form" onSubmit={register}>
          <label className="form-field">
            <span>Callback URL</span>
            <input type="url" required placeholder="https://example.com/hooks/smart-hiring" value={url} onChange={(e) => setUrl(e.target.value)} />
          </label>
          <fieldset className="filter-toggles" style={{ border: 0, padding: 0 }}>
            <legend className="kpi-label">Events</legend>
            {EVENTS.map((ev) => (
              <label key={ev} className="checkbox-label">
                <input
                  type="checkbox"
                  checked={events.includes(ev)}
                  onChange={(e) => setEvents((prev) => (e.target.checked ? [...prev, ev] : prev.filter((x) => x !== ev)))}
                />
                <span>{ev}</span>
              </label>
            ))}
          </fieldset>
          <div>
            <button type="submit" className="btn btn-primary" disabled={events.length === 0}>
              Register
            </button>
          </div>
        </form>
      </div>

      <div className="card">
        <h2 style={{ marginTop: 0, fontSize: '1.1rem' }}>Subscriptions</h2>
        {hooks === null ? (
          <StatePanel variant="loading" title="Loading webhooks..." />
        ) : hooks.length === 0 ? (
          <p className="muted">No webhooks registered for this job.</p>
        ) : (
          <table className="data-table">
            <thead>
              <tr>
                <th>URL</th>
                <th>Events</th>
                <th>Created</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {hooks.map((h) => (
                <tr key={h.webhook_id}>
                  <td style={{ wordBreak: 'break-all' }}>{h.url}</td>
                  <td>{h.events.join(', ')}</td>
                  <td>{new Date(h.created_at).toLocaleString()}</td>
                  <td>
                    <div className="row-actions">
                      <button type="button" className="btn btn-secondary" onClick={() => void showDeliveries(h.webhook_id)}>
                        Deliveries
                      </button>
                      <button
                        type="button"
                        className="btn btn-danger"
                        onClick={async () => {
                          await smartHiringApi.deleteWebhook(jobId, h.webhook_id).catch((err) => setError(describeApiError(err)));
                          await load();
                        }}
                      >
                        Delete
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {open && (
          <div style={{ marginTop: 16 }}>
            <h3 style={{ fontSize: '1rem' }}>Recent deliveries — {open}</h3>
            {deliveries.length === 0 ? (
              <p className="muted">No deliveries recorded yet.</p>
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Time</th>
                    <th>Event</th>
                    <th>Seq</th>
                    <th>Attempts</th>
                    <th>Result</th>
                  </tr>
                </thead>
                <tbody>
                  {deliveries.map((d) => (
                    <tr key={d.delivery_id}>
                      <td>{new Date(d.delivered_at).toLocaleTimeString()}</td>
                      <td>{d.event_type}</td>
                      <td>{d.event_seq ?? '—'}</td>
                      <td>{d.attempts}</td>
                      <td>{d.succeeded ? `✓ ${d.status_code}` : `✕ ${d.error ?? d.status_code ?? ''}`}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
