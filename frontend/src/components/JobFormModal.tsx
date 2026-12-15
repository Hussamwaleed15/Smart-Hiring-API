import { useState, type FormEvent } from 'react';
import type {
  CreateJobPayload,
  EducationLevel,
  JobView,
  RequiredSkill,
  ScoringWeights,
} from '../api/types';

interface JobFormModalProps {
  mode: 'create' | 'edit';
  initialJob?: JobView;
  suggestedJobId: number;
  submitting: boolean;
  onClose: () => void;
  onSubmit: (payload: CreateJobPayload) => Promise<void>;
}

const EDUCATION_LEVELS: EducationLevel[] = ['NONE', 'HIGH_SCHOOL', 'BACHELOR', 'MASTER', 'PHD'];

const DEFAULT_WEIGHTS: ScoringWeights = {
  skills: 0.5,
  experience: 0.2,
  education: 0.1,
  text_similarity: 0.2,
};

export function JobFormModal({
  mode,
  initialJob,
  suggestedJobId,
  submitting,
  onClose,
  onSubmit,
}: JobFormModalProps) {
  const [jobId, setJobId] = useState<string>(
    String(initialJob ? initialJob.job_id : suggestedJobId)
  );
  const [title, setTitle] = useState<string>(initialJob?.title ?? '');
  const [description, setDescription] = useState<string>(initialJob?.description ?? '');
  const [location, setLocation] = useState<string>(initialJob?.location ?? '');
  const [remote, setRemote] = useState<boolean>(initialJob?.remote ?? true);
  const [skills, setSkills] = useState<RequiredSkill[]>(
    initialJob?.required_skills.length
      ? initialJob.required_skills.map((s) => ({ ...s }))
      : [{ name: '', weight: 3, must_have: true }]
  );
  const [niceToHave, setNiceToHave] = useState<string>(
    initialJob?.nice_to_have_skills.join(', ') ?? ''
  );
  const [minYears, setMinYears] = useState<string>(
    String(initialJob?.min_years_experience ?? 0)
  );
  const [minEducation, setMinEducation] = useState<EducationLevel>(
    initialJob?.min_education ?? 'NONE'
  );
  const [weights, setWeights] = useState<ScoringWeights>(
    initialJob ? { ...initialJob.weights } : { ...DEFAULT_WEIGHTS }
  );
  const [topN, setTopN] = useState<string>(String(initialJob?.top_n ?? 10));
  const [blindReview, setBlindReview] = useState<boolean>(initialJob?.blind_review ?? false);
  const [closesAt, setClosesAt] = useState<string>(initialJob?.closes_at ?? '');
  const [error, setError] = useState<string | null>(null);

  const weightsSum =
    weights.skills + weights.experience + weights.education + weights.text_similarity;
  const weightsValid =
    weights.skills >= 0 &&
    weights.skills <= 1 &&
    weights.experience >= 0 &&
    weights.experience <= 1 &&
    weights.education >= 0 &&
    weights.education <= 1 &&
    weights.text_similarity >= 0 &&
    weights.text_similarity <= 1 &&
    Math.abs(weightsSum - 1) <= 0.001;

  function updateSkill(index: number, patch: Partial<RequiredSkill>) {
    setSkills((prev) => prev.map((item, idx) => (idx === index ? { ...item, ...patch } : item)));
  }

  function addSkillRow() {
    if (skills.length >= 30) return;
    setSkills((prev) => [...prev, { name: '', weight: 2, must_have: false }]);
  }

  function removeSkillRow(index: number) {
    if (skills.length <= 1) return;
    setSkills((prev) => prev.filter((_, idx) => idx !== index));
  }

  function updateWeight(field: keyof ScoringWeights, raw: string) {
    const parsed = Number.parseFloat(raw);
    setWeights((prev) => ({ ...prev, [field]: Number.isFinite(parsed) ? parsed : 0 }));
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setError(null);

    const parsedJobId = Number.parseInt(jobId, 10);
    if (!Number.isFinite(parsedJobId)) {
      setError('Job ID must be a valid integer.');
      return;
    }
    const trimmedTitle = title.trim();
    if (!trimmedTitle || trimmedTitle.length > 200) {
      setError('Title is required and must be at most 200 characters.');
      return;
    }
    const trimmedDesc = description.trim();
    if (!trimmedDesc) {
      setError('Description is required.');
      return;
    }
    const cleanedSkills = skills
      .map((skill) => ({
        name: skill.name.trim(),
        weight: Math.min(5, Math.max(1, Math.round(skill.weight))),
        must_have: skill.must_have,
      }))
      .filter((skill) => skill.name.length > 0);
    if (cleanedSkills.length === 0 || cleanedSkills.length > 30) {
      setError('Provide between 1 and 30 required skills.');
      return;
    }
    if (!weightsValid) {
      setError('Scoring weights must each be between 0 and 1 and sum to 1.000 (±0.001).');
      return;
    }
    const parsedTopN = Number.parseInt(topN, 10);
    if (!Number.isFinite(parsedTopN) || parsedTopN < 1 || parsedTopN > 100) {
      setError('Top N must be between 1 and 100.');
      return;
    }
    const parsedMinYears = Number.parseInt(minYears, 10);
    if (!Number.isFinite(parsedMinYears) || parsedMinYears < 0 || parsedMinYears > 50) {
      setError('Minimum years of experience must be between 0 and 50.');
      return;
    }

    const parsedNice = niceToHave
      .split(',')
      .map((item) => item.trim())
      .filter((item) => item.length > 0)
      .slice(0, 30);

    const payload: CreateJobPayload = {
      job_id: parsedJobId,
      title: trimmedTitle,
      description: trimmedDesc,
      location: location.trim() ? location.trim() : null,
      remote,
      required_skills: cleanedSkills,
      nice_to_have_skills: parsedNice,
      min_years_experience: parsedMinYears,
      min_education: minEducation,
      weights,
      top_n: parsedTopN,
      blind_review: blindReview,
      closes_at: closesAt.trim() ? closesAt.trim() : null,
    };

    try {
      await onSubmit(payload);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to save job.');
    }
  }

  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div
        className="modal-panel"
        role="dialog"
        aria-modal="true"
        aria-labelledby="job-modal-title"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="modal-header">
          <h2 id="job-modal-title" style={{ margin: 0, fontSize: '1.25rem' }}>
            {mode === 'create' ? 'Create New Job' : `Edit Job #${initialJob?.job_id}`}
          </h2>
          <button type="button" className="btn btn-secondary" onClick={onClose}>
            Close
          </button>
        </div>

        <form onSubmit={handleSubmit} className="modal-form">
          {error && (
            <div className="form-alert" role="alert">
              {error}
            </div>
          )}

          <div className="form-grid">
            <label className="form-field">
              <span>Job ID</span>
              <input
                type="number"
                value={jobId}
                onChange={(e) => setJobId(e.target.value)}
                disabled={mode === 'edit'}
                required
              />
            </label>
            <label className="form-field">
              <span>Job Title</span>
              <input
                type="text"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="Senior Backend Engineer"
                maxLength={200}
                required
              />
            </label>
          </div>

          <label className="form-field">
            <span>Description</span>
            <textarea
              rows={3}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Describe core responsibilities and tech stack"
              required
            />
          </label>

          <div className="form-grid">
            <label className="form-field">
              <span>Location</span>
              <input
                type="text"
                value={location}
                onChange={(e) => setLocation(e.target.value)}
                placeholder="Cairo"
              />
            </label>
            <label className="form-field">
              <span>Minimum Education</span>
              <select
                value={minEducation}
                onChange={(e) => setMinEducation(e.target.value as EducationLevel)}
              >
                {EDUCATION_LEVELS.map((level) => (
                  <option key={level} value={level}>
                    {level}
                  </option>
                ))}
              </select>
            </label>
          </div>

          <div className="form-grid-3">
            <label className="form-field">
              <span>Min Years Experience</span>
              <input
                type="number"
                min={0}
                max={50}
                value={minYears}
                onChange={(e) => setMinYears(e.target.value)}
              />
            </label>
            <label className="form-field">
              <span>Top N Leaderboard</span>
              <input
                type="number"
                min={1}
                max={100}
                value={topN}
                onChange={(e) => setTopN(e.target.value)}
              />
            </label>
            <label className="form-field">
              <span>Closes At (ISO UTC)</span>
              <input
                type="text"
                value={closesAt}
                onChange={(e) => setClosesAt(e.target.value)}
                placeholder="2027-03-01T20:00:00Z"
              />
            </label>
          </div>

          <div className="checkbox-row">
            <label className="checkbox-label">
              <input
                type="checkbox"
                checked={remote}
                onChange={(e) => setRemote(e.target.checked)}
              />
              <span>Remote friendly</span>
            </label>
            <label className="checkbox-label">
              <input
                type="checkbox"
                checked={blindReview}
                onChange={(e) => setBlindReview(e.target.checked)}
              />
              <span>Blind review mode</span>
            </label>
          </div>

          <div className="form-section">
            <div className="form-section-header">
              <strong>Required Skills ({skills.length}/30)</strong>
              <button type="button" className="btn btn-secondary" onClick={addSkillRow}>
                + Add Skill
              </button>
            </div>
            <div className="skill-rows">
              {skills.map((skill, index) => (
                <div key={index} className="skill-row">
                  <input
                    type="text"
                    aria-label={`Skill name ${index + 1}`}
                    placeholder="e.g. java"
                    value={skill.name}
                    onChange={(e) => updateSkill(index, { name: e.target.value })}
                  />
                  <input
                    type="number"
                    aria-label={`Skill weight ${index + 1}`}
                    min={1}
                    max={5}
                    value={skill.weight}
                    onChange={(e) =>
                      updateSkill(index, { weight: Number.parseInt(e.target.value, 10) || 1 })
                    }
                  />
                  <label className="checkbox-label">
                    <input
                      type="checkbox"
                      checked={skill.must_have}
                      onChange={(e) => updateSkill(index, { must_have: e.target.checked })}
                    />
                    <span>Must-have</span>
                  </label>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => removeSkillRow(index)}
                    disabled={skills.length <= 1}
                  >
                    Remove
                  </button>
                </div>
              ))}
            </div>
          </div>

          <label className="form-field">
            <span>Nice-to-have Skills (comma separated)</span>
            <input
              type="text"
              value={niceToHave}
              onChange={(e) => setNiceToHave(e.target.value)}
              placeholder="kubernetes, graphql, aws"
            />
          </label>

          <div className="form-section">
            <div className="form-section-header">
              <strong>Scoring Weights</strong>
              <span className={`badge ${weightsValid ? 'badge-open' : 'badge-closed'}`}>
                Sum: {weightsSum.toFixed(3)}
              </span>
            </div>
            <div className="weights-grid">
              <label className="form-field">
                <span>Skills</span>
                <input
                  type="number"
                  step="0.05"
                  min={0}
                  max={1}
                  value={weights.skills}
                  onChange={(e) => updateWeight('skills', e.target.value)}
                />
              </label>
              <label className="form-field">
                <span>Experience</span>
                <input
                  type="number"
                  step="0.05"
                  min={0}
                  max={1}
                  value={weights.experience}
                  onChange={(e) => updateWeight('experience', e.target.value)}
                />
              </label>
              <label className="form-field">
                <span>Education</span>
                <input
                  type="number"
                  step="0.05"
                  min={0}
                  max={1}
                  value={weights.education}
                  onChange={(e) => updateWeight('education', e.target.value)}
                />
              </label>
              <label className="form-field">
                <span>Text Similarity</span>
                <input
                  type="number"
                  step="0.05"
                  min={0}
                  max={1}
                  value={weights.text_similarity}
                  onChange={(e) => updateWeight('text_similarity', e.target.value)}
                />
              </label>
            </div>
          </div>

          <div className="modal-footer">
            <button type="button" className="btn btn-secondary" onClick={onClose}>
              Cancel
            </button>
            <button type="submit" className="btn btn-primary" disabled={submitting}>
              {submitting
                ? 'Saving...'
                : mode === 'create'
                  ? 'Create Job'
                  : 'Save & Trigger Rescore'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
