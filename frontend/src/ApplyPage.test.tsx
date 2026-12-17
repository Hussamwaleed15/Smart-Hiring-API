import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { ApplyPage } from './pages/ApplyPage';
import { makeJob, mockApi } from './test/mockApi';

function renderApplyPage(initialRoute = '/apply/2001') {
  return render(
    <MemoryRouter initialEntries={[initialRoute]}>
      <Routes>
        <Route path="/apply" element={<ApplyPage />} />
        <Route path="/apply/:jobId" element={<ApplyPage />} />
        <Route path="/dashboard/:jobId" element={<div>Dashboard Target</div>} />
      </Routes>
    </MemoryRouter>
  );
}

const openJobs = () => ({ body: { total: 1, limit: 100, offset: 0, jobs: [makeJob()] } });

async function fillUpload() {
  fireEvent.change(await screen.findByLabelText('Full Name'), { target: { value: 'Sara Ali' } });
  fireEvent.change(screen.getByLabelText('Email Address'), { target: { value: 'sara.ali@example.com' } });
  const pdfFile = new File(['%PDF-1.4 resume'], 'sara-cv.pdf', { type: 'application/pdf' });
  fireEvent.change(screen.getByLabelText('Upload CV file'), { target: { files: [pdfFile] } });
}

describe('Candidate Application & CV Upload UI (#33)', () => {
  it('rejects unsupported file extensions on CV upload', async () => {
    mockApi({ 'GET /jobs': openJobs });
    renderApplyPage();
    const input = await screen.findByLabelText('Upload CV file');
    fireEvent.change(input, { target: { files: [new File(['x'], 'photo.png', { type: 'image/png' })] } });
    expect(screen.getByRole('alert')).toHaveTextContent(/PDF, DOCX, or TXT/i);
  });

  it('uploads the file in the `cv` part (finding #4) and shows the server reference id', async () => {
    let sent: FormData | null = null;
    mockApi({
      'GET /jobs': openJobs,
      'POST /jobs/2001/applications/upload': (call) => {
        sent = call.body as FormData;
        return { status: 202, body: { status: 'accepted', application_id: 'srv-123' } };
      },
    });
    renderApplyPage();
    await fillUpload();
    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));

    await waitFor(() => expect(screen.getByText('Application Accepted')).toBeInTheDocument());
    expect(screen.getByText('srv-123')).toBeInTheDocument();
    expect(sent!.get('cv')).toBeInstanceOf(File);
    expect(sent!.get('file')).toBeNull();
    expect(String(sent!.get('application_id'))).toMatch(/^web-2001-/);
  });

  it('never shows success when the network fails, and retries with the same application_id (finding #2)', async () => {
    const ids: string[] = [];
    let fail = true;
    mockApi({
      'GET /jobs': openJobs,
      'POST /jobs/2001/applications/upload': (call) => {
        ids.push(String((call.body as FormData).get('application_id')));
        if (fail) return 'network-error';
        return { status: 202, body: { status: 'accepted', application_id: ids[ids.length - 1], duplicate: true } };
      },
    });
    renderApplyPage();
    await fillUpload();
    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent(/NOT submitted/));
    expect(screen.queryByText('Application Accepted')).not.toBeInTheDocument();

    fail = false;
    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));
    await waitFor(() => expect(screen.getByText('Application Accepted')).toBeInTheDocument());
    expect(ids).toHaveLength(2);
    expect(ids[0]).toBe(ids[1]);
  });

  it('maps duplicate and closed-job errors to clear messages', async () => {
    mockApi({
      'GET /jobs': openJobs,
      'POST /jobs/2001/applications/upload': () => ({
        status: 409,
        body: { status: 'error', code: 'DUPLICATE_APPLICATION', message: 'dup' },
      }),
    });
    renderApplyPage();
    await fillUpload();
    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent(/already been submitted/));
  });

  it('submits pasted CV text as JSON', async () => {
    const posted: unknown[] = [];
    mockApi({
      'GET /jobs': openJobs,
      'POST /jobs/2001/applications': (call) => {
        posted.push(call.body);
        return { status: 202, body: { status: 'accepted', application_id: 'srv-9' } };
      },
    });
    renderApplyPage();
    fireEvent.click(await screen.findByRole('tab', { name: /Paste CV Text/i }));
    fireEvent.change(screen.getByLabelText('Full Name'), { target: { value: 'Omar Hassan' } });
    fireEvent.change(screen.getByLabelText('Email Address'), { target: { value: 'omar@example.com' } });
    fireEvent.change(screen.getByPlaceholderText(/Backend engineer, 5 years/i), {
      target: { value: 'Java and Kafka engineer with 6 years experience and BSc CS.' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));
    await waitFor(() => expect(screen.getByText('Application Accepted')).toBeInTheDocument());
    expect(posted[0]).toMatchObject({ candidate: { name: 'Omar Hassan', email: 'omar@example.com' } });
  });

  it('shows an error state, not mock jobs, when positions cannot be loaded', async () => {
    mockApi({ 'GET /jobs': () => 'network-error' });
    renderApplyPage();
    expect(await screen.findByText('Cannot load open positions')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Submit Application' })).not.toBeInTheDocument();
  });
});
