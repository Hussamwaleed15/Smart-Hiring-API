import { useEffect, useMemo, useRef, useState, type DragEvent, type FormEvent } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiClientError, smartHiringApi } from '../api/client';
import { MOCK_JOBS } from '../api/mockFixtures';
import type {
  ApplicationAcceptedResponse,
  EducationLevel,
  JobView,
} from '../api/types';
import { StatusBadge } from '../components/StatusBadge';

type SubmissionMode = 'upload' | 'json';

const MAX_CV_BYTES = 5 * 1024 * 1024;
const MAX_CV_CHARS = 100_000;
const ALLOWED_EXTENSIONS = ['.pdf', '.docx', '.txt'];
const EDUCATION_OPTIONS: EducationLevel[] = ['NONE', 'HIGH_SCHOOL', 'BACHELOR', 'MASTER', 'PHD'];

function hasSupportedExtension(fileName: string): boolean {
  const lower = fileName.toLowerCase();
  return ALLOWED_EXTENSIONS.some((ext) => lower.endsWith(ext));
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

function mapApiErrorMessage(err: ApiClientError): string {
  switch (err.code) {
    case 'DUPLICATE_APPLICATION':
      return 'An application with this email has already been submitted for this job.';
    case 'JOB_CLOSED':
      return 'This job is closed and is no longer accepting applications.';
    case 'CV_TOO_LARGE':
      return 'The CV exceeds the maximum allowed size (5 MB file or 100,000 characters).';
    case 'UNSUPPORTED_CV_TYPE':
      return 'Unsupported file type. Upload a PDF, DOCX, or TXT file.';
    case 'RATE_LIMITED':
      return 'Too many submissions from your IP. Wait a moment and try again.';
    default:
      return `${err.code}: ${err.message}`;
  }
}

export function ApplyPage() {
  const { jobId: paramJobId } = useParams();
  const [jobs, setJobs] = useState<JobView[]>(MOCK_JOBS);
  const [selectedJobId, setSelectedJobId] = useState<number>(() => {
    const parsed = Number.parseInt(paramJobId ?? '', 10);
    return Number.isFinite(parsed) ? parsed : MOCK_JOBS[0].job_id;
  });
  const [mode, setMode] = useState<SubmissionMode>('upload');
  const [liveMode, setLiveMode] = useState<boolean>(false);

  const [name, setName] = useState<string>('');
  const [email, setEmail] = useState<string>('');
  const [phone, setPhone] = useState<string>('');
  const [location, setLocation] = useState<string>('');
  const [cvText, setCvText] = useState<string>('');
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [dragActive, setDragActive] = useState<boolean>(false);
  const [skillsInput, setSkillsInput] = useState<string>('');
  const [yearsExperience, setYearsExperience] = useState<string>('');
  const [education, setEducation] = useState<EducationLevel | ''>('');

  const [submitting, setSubmitting] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);
  const [receipt, setReceipt] = useState<
    (ApplicationAcceptedResponse & { offlinePreview?: boolean }) | null
  >(null);

  const fileInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    let active = true;
    smartHiringApi
      .listJobs('open', 100, 0)
      .then((response) => {
        if (!active) return;
        if (Array.isArray(response.jobs) && response.jobs.length > 0) {
          setJobs(response.jobs);
          setLiveMode(true);
          if (!paramJobId) {
            setSelectedJobId(response.jobs[0].job_id);
          }
        }
      })
      .catch(() => {
        if (active) setLiveMode(false);
      });
    return () => {
      active = false;
    };
  }, [paramJobId]);

  const selectedJob = useMemo(
    () => jobs.find((job) => job.job_id === selectedJobId) ?? jobs[0],
    [jobs, selectedJobId]
  );

  const parsedSkillTags = useMemo(
    () =>
      skillsInput
        .split(',')
        .map((s) => s.trim())
        .filter((s) => s.length > 0),
    [skillsInput]
  );

  function validateAndSelectFile(file: File | null) {
    setError(null);
    if (!file) {
      setSelectedFile(null);
      return;
    }
    if (!hasSupportedExtension(file.name)) {
      setSelectedFile(null);
      setError('Unsupported file format. Please upload a PDF, DOCX, or TXT file.');
      return;
    }
    if (file.size > MAX_CV_BYTES) {
      setSelectedFile(null);
      setError('CV file exceeds the 5 MB limit.');
      return;
    }
    setSelectedFile(file);
  }

  function handleDrop(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    setDragActive(false);
    const dropped = event.dataTransfer.files?.[0] ?? null;
    validateAndSelectFile(dropped);
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setReceipt(null);

    const trimmedName = name.trim();
    const trimmedEmail = email.trim();
    if (!trimmedName) {
      setError('Candidate full name is required.');
      return;
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      setError('Enter a valid email address.');
      return;
    }

    if (mode === 'upload') {
      if (!selectedFile) {
        setError('Attach a CV file (PDF, DOCX, or TXT) before submitting.');
        return;
      }
    } else {
      const trimmedCv = cvText.trim();
      if (!trimmedCv) {
        setError('Paste your CV text before submitting.');
        return;
      }
      if (trimmedCv.length > MAX_CV_CHARS) {
        setError('CV text exceeds the 100,000 character limit.');
        return;
      }
    }

    const parsedYears = yearsExperience.trim()
      ? Number.parseInt(yearsExperience, 10)
      : undefined;
    if (
      parsedYears !== undefined &&
      (!Number.isFinite(parsedYears) || parsedYears < 0 || parsedYears > 50)
    ) {
      setError('Years of experience must be between 0 and 50.');
      return;
    }

    setSubmitting(true);
    try {
      if (!liveMode) {
        const previewId = `preview-${selectedJobId}-${Date.now().toString().slice(-6)}`;
        setReceipt({
          status: 'accepted',
          application_id: previewId,
          offlinePreview: true,
        });
        return;
      }

      let response: ApplicationAcceptedResponse;
      if (mode === 'upload' && selectedFile) {
        const formData = new FormData();
        formData.append('file', selectedFile);
        formData.append('name', trimmedName);
        formData.append('email', trimmedEmail);
        if (phone.trim()) formData.append('phone', phone.trim());
        if (location.trim()) formData.append('location', location.trim());
        if (parsedSkillTags.length > 0) formData.append('skills', parsedSkillTags.join(','));
        if (parsedYears !== undefined) formData.append('years_experience', String(parsedYears));
        if (education) formData.append('education', education);
        response = await smartHiringApi.uploadCvApplication(selectedJobId, formData);
      } else {
        response = await smartHiringApi.submitApplication(selectedJobId, {
          candidate: {
            name: trimmedName,
            email: trimmedEmail,
            phone: phone.trim() || undefined,
            location: location.trim() || undefined,
          },
          cv_text: cvText.trim(),
          skills: parsedSkillTags.length > 0 ? parsedSkillTags : undefined,
          years_experience: parsedYears,
          education: education || undefined,
        });
      }
      setReceipt(response);
    } catch (err) {
      if (err instanceof ApiClientError) {
        setError(mapApiErrorMessage(err));
      } else {
        setError('Could not submit application. Check your connection and try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <section aria-labelledby="apply-heading">
      <div className="page-header-row">
        <div>
          <h1 id="apply-heading" style={{ margin: 0, fontSize: '1.5rem' }}>
            Submit Candidate Application
          </h1>
          <p style={{ margin: '4px 0 0', color: 'var(--text-secondary)' }}>
            Upload a PDF, DOCX, or TXT resume or paste structured CV text for instant scoring.
          </p>
        </div>
        <span className={`badge ${liveMode ? 'badge-open' : 'badge-queued'}`}>
          {liveMode ? 'Live API Connected' : 'Offline Preview'}
        </span>
      </div>

      <div className="apply-layout">
        <div className="card">
          <div className="tab-switcher" role="tablist" aria-label="Application submission mode">
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'upload'}
              className={`tab-btn ${mode === 'upload' ? 'active' : ''}`}
              onClick={() => {
                setMode('upload');
                setError(null);
              }}
            >
              Upload CV File (PDF / DOCX / TXT)
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'json'}
              className={`tab-btn ${mode === 'json' ? 'active' : ''}`}
              onClick={() => {
                setMode('json');
                setError(null);
              }}
            >
              Paste CV Text (JSON)
            </button>
          </div>

          {receipt && (
            <div className="success-card" role="status">
              <div className="success-card-header">
                <strong>Application Accepted</strong>
                <StatusBadge label={receipt.duplicate ? 'DUPLICATE' : 'QUEUED'} />
              </div>
              <p style={{ margin: '6px 0 12px', fontSize: '0.9rem' }}>
                Application ID: <code>{receipt.application_id}</code>
                {receipt.offlinePreview ? ' (Offline Preview Mode)' : ''}
              </p>
              <div className="row-actions">
                <Link className="btn btn-primary" to={`/dashboard/${selectedJobId}`}>
                  View Live Ranking Dashboard
                </Link>
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => {
                    setReceipt(null);
                    setName('');
                    setEmail('');
                    setPhone('');
                    setCvText('');
                    setSelectedFile(null);
                  }}
                >
                  Submit Another
                </button>
              </div>
            </div>
          )}

          <form onSubmit={handleSubmit} className="modal-form">
            {error && (
              <div className="form-alert" role="alert">
                {error}
              </div>
            )}

            <label className="form-field">
              <span>Target Position</span>
              <select
                aria-label="Target Position"
                value={selectedJobId}
                onChange={(e) => setSelectedJobId(Number.parseInt(e.target.value, 10))}
              >
                {jobs.map((job) => (
                  <option key={job.job_id} value={job.job_id}>
                    #{job.job_id} — {job.title} ({job.status})
                  </option>
                ))}
              </select>
            </label>

            <div className="form-grid">
              <label className="form-field">
                <span>Full Name</span>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Sara Ali"
                  required
                />
              </label>
              <label className="form-field">
                <span>Email Address</span>
                <input
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="sara.ali@example.com"
                  required
                />
              </label>
            </div>

            <div className="form-grid">
              <label className="form-field">
                <span>Phone (Optional)</span>
                <input
                  type="tel"
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                  placeholder="+20 100 000 0000"
                />
              </label>
              <label className="form-field">
                <span>Location (Optional)</span>
                <input
                  type="text"
                  value={location}
                  onChange={(e) => setLocation(e.target.value)}
                  placeholder="Cairo"
                />
              </label>
            </div>

            {mode === 'upload' ? (
              <div className="form-field">
                <span>Resume File (PDF, DOCX, or TXT — max 5 MB)</span>
                <div
                  className={`dropzone ${dragActive ? 'drag-over' : ''}`}
                  onDragOver={(e) => {
                    e.preventDefault();
                    setDragActive(true);
                  }}
                  onDragLeave={() => setDragActive(false)}
                  onDrop={handleDrop}
                >
                  <input
                    ref={fileInputRef}
                    type="file"
                    aria-label="Upload CV file"
                    accept=".pdf,.docx,.txt"
                    className="sr-only-input"
                    onChange={(e) => validateAndSelectFile(e.target.files?.[0] ?? null)}
                  />
                  {selectedFile ? (
                    <div className="file-pill">
                      <div>
                        <strong>{selectedFile.name}</strong>
                        <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                          {formatBytes(selectedFile.size)}
                        </div>
                      </div>
                      <button
                        type="button"
                        className="btn btn-secondary"
                        onClick={() => {
                          setSelectedFile(null);
                          if (fileInputRef.current) fileInputRef.current.value = '';
                        }}
                      >
                        Remove
                      </button>
                    </div>
                  ) : (
                    <div className="dropzone-empty">
                      <p style={{ margin: '0 0 8px', fontWeight: 600 }}>
                        Drag & drop your CV here, or browse files
                      </p>
                      <button
                        type="button"
                        className="btn btn-secondary"
                        onClick={() => fileInputRef.current?.click()}
                      >
                        Choose File
                      </button>
                    </div>
                  )}
                </div>
              </div>
            ) : (
              <label className="form-field">
                <div className="form-section-header">
                  <span>CV Text</span>
                  <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                    {cvText.length.toLocaleString()} / {MAX_CV_CHARS.toLocaleString()}
                  </span>
                </div>
                <textarea
                  rows={7}
                  value={cvText}
                  onChange={(e) => setCvText(e.target.value)}
                  placeholder="Backend engineer, 5 years experience with Java, Kafka, Redis, Docker, PostgreSQL..."
                />
              </label>
            )}

            <div className="form-section">
              <strong>Optional Structured Profile Overrides</strong>
              <label className="form-field">
                <span>Skills (comma separated)</span>
                <input
                  type="text"
                  value={skillsInput}
                  onChange={(e) => setSkillsInput(e.target.value)}
                  placeholder="java, spring boot, kafka, redis"
                />
              </label>
              {parsedSkillTags.length > 0 && (
                <div className="skill-chips">
                  {parsedSkillTags.map((tag) => (
                    <span key={tag} className="skill-chip">
                      {tag}
                    </span>
                  ))}
                </div>
              )}
              <div className="form-grid">
                <label className="form-field">
                  <span>Years of Experience</span>
                  <input
                    type="number"
                    min={0}
                    max={50}
                    value={yearsExperience}
                    onChange={(e) => setYearsExperience(e.target.value)}
                    placeholder="Auto-extracted from CV"
                  />
                </label>
                <label className="form-field">
                  <span>Education Level</span>
                  <select
                    aria-label="Education Level"
                    value={education}
                    onChange={(e) => setEducation(e.target.value as EducationLevel | '')}
                  >
                    <option value="">Auto-extracted from CV</option>
                    {EDUCATION_OPTIONS.map((level) => (
                      <option key={level} value={level}>
                        {level}
                      </option>
                    ))}
                  </select>
                </label>
              </div>
            </div>

            <div className="modal-footer">
              <Link className="btn btn-secondary" to="/">
                Back to Jobs
              </Link>
              <button type="submit" className="btn btn-primary" disabled={submitting}>
                {submitting ? 'Submitting...' : 'Submit Application'}
              </button>
            </div>
          </form>
        </div>

        {selectedJob && (
          <aside className="card job-summary-aside" aria-label="Selected job summary">
            <div className="form-section-header" style={{ marginBottom: 10 }}>
              <span style={{ fontSize: '0.82rem', color: 'var(--text-muted)', fontWeight: 600 }}>
                JOB #{selectedJob.job_id} · v{selectedJob.version}
              </span>
              <StatusBadge label={selectedJob.status} />
            </div>
            <h2 style={{ margin: '0 0 6px', fontSize: '1.15rem' }}>{selectedJob.title}</h2>
            <p style={{ margin: '0 0 14px', fontSize: '0.88rem', color: 'var(--text-secondary)' }}>
              {selectedJob.location ?? 'Anywhere'}
              {selectedJob.remote ? ' · Remote' : ''}
              {selectedJob.blind_review ? ' · Blind Review' : ''}
            </p>
            <p style={{ margin: '0 0 16px', fontSize: '0.9rem' }}>{selectedJob.description}</p>

            <div style={{ marginBottom: 14 }}>
              <div className="kpi-label" style={{ marginBottom: 6 }}>
                Required Skills (* must-have)
              </div>
              <div className="skill-chips">
                {selectedJob.required_skills.map((skill) => (
                  <span
                    key={skill.name}
                    className={`skill-chip ${skill.must_have ? 'skill-chip-must' : ''}`}
                  >
                    {skill.name} (w{skill.weight}){skill.must_have ? '*' : ''}
                  </span>
                ))}
              </div>
            </div>

            <div style={{ marginBottom: 14, fontSize: '0.88rem', color: 'var(--text-secondary)' }}>
              <div>Min Experience: {selectedJob.min_years_experience} years</div>
              <div>Min Education: {selectedJob.min_education}</div>
            </div>

            <div>
              <div className="kpi-label" style={{ marginBottom: 8 }}>
                Scoring Weights
              </div>
              <div className="weight-summary-list">
                <div className="weight-summary-row">
                  <span>Skills</span>
                  <strong>{Math.round(selectedJob.weights.skills * 100)}%</strong>
                </div>
                <div className="weight-summary-row">
                  <span>Experience</span>
                  <strong>{Math.round(selectedJob.weights.experience * 100)}%</strong>
                </div>
                <div className="weight-summary-row">
                  <span>Education</span>
                  <strong>{Math.round(selectedJob.weights.education * 100)}%</strong>
                </div>
                <div className="weight-summary-row">
                  <span>Text Similarity</span>
                  <strong>{Math.round(selectedJob.weights.text_similarity * 100)}%</strong>
                </div>
              </div>
            </div>
          </aside>
        )}
      </div>
    </section>
  );
}
