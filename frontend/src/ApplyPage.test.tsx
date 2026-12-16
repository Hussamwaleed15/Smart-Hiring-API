import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { ApplyPage } from './pages/ApplyPage';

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

describe('Candidate Application & CV Upload UI (#33)', () => {
  it('rejects unsupported file extensions on CV upload', () => {
    renderApplyPage();
    const input = screen.getByLabelText('Upload CV file');
    const badFile = new File(['binary'], 'photo.png', { type: 'image/png' });
    fireEvent.change(input, { target: { files: [badFile] } });

    expect(screen.getByRole('alert')).toHaveTextContent(/PDF, DOCX, or TXT/i);
  });

  it('accepts a valid PDF CV upload and displays application confirmation', async () => {
    renderApplyPage();
    fireEvent.change(screen.getByLabelText('Full Name'), { target: { value: 'Sara Ali' } });
    fireEvent.change(screen.getByLabelText('Email Address'), {
      target: { value: 'sara.ali@example.com' },
    });
    const pdfFile = new File(['%PDF-1.4 resume'], 'sara-cv.pdf', { type: 'application/pdf' });
    fireEvent.change(screen.getByLabelText('Upload CV file'), { target: { files: [pdfFile] } });

    expect(screen.getByText('sara-cv.pdf')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));

    await waitFor(() => {
      expect(screen.getByText('Application Accepted')).toBeInTheDocument();
      expect(screen.getByRole('link', { name: /View Live Ranking Dashboard/i })).toBeInTheDocument();
    });
  });

  it('switches to JSON CV text mode and submits cleanly', async () => {
    renderApplyPage();
    fireEvent.click(screen.getByRole('tab', { name: /Paste CV Text/i }));
    fireEvent.change(screen.getByLabelText('Full Name'), { target: { value: 'Omar Hassan' } });
    fireEvent.change(screen.getByLabelText('Email Address'), {
      target: { value: 'omar@example.com' },
    });
    fireEvent.change(screen.getByPlaceholderText(/Backend engineer, 5 years/i), {
      target: { value: 'Java and Kafka engineer with 6 years experience and BSc CS.' },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Submit Application' }));

    await waitFor(() => {
      expect(screen.getByText('Application Accepted')).toBeInTheDocument();
    });
  });
});
