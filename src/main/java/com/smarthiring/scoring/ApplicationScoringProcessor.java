package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationProfileResolutionService;
import com.smarthiring.applications.ApplicationSubmissionRequest;
import com.smarthiring.applications.CandidateDto;
import com.smarthiring.applications.ResolvedApplicationProfile;
import com.smarthiring.messaging.ApplicationMessage;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

public class ApplicationScoringProcessor {
    private final JobScoringProfileLoader jobProfileLoader;
    private final ApplicationProfileResolutionService profileResolutionService;
    private final CandidateScoringEngine scoringEngine;
    private final ScoringResultSink resultSink;

    public ApplicationScoringProcessor(
            JobScoringProfileLoader jobProfileLoader,
            ApplicationProfileResolutionService profileResolutionService,
            CandidateScoringEngine scoringEngine,
            ScoringResultSink resultSink
    ) {
        this.jobProfileLoader = jobProfileLoader;
        this.profileResolutionService = profileResolutionService;
        this.scoringEngine = scoringEngine;
        this.resultSink = resultSink;
    }

    public boolean process(ApplicationMessage message) {
        if (message == null) {
            return false;
        }
        Optional<JobScoringProfile> maybeJob = jobProfileLoader.load(message.jobId());
        if (maybeJob.isEmpty()) {
            return false;
        }
        JobScoringProfile job = maybeJob.get();
        if (resultSink.shouldSkipVersion(message.applicationId(), job.version())) {
            return false;
        }

        ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                message.applicationId(),
                new CandidateDto(
                        message.candidate().name(),
                        message.candidate().email(),
                        message.candidate().phone(),
                        message.candidate().location()
                ),
                message.cvText(),
                message.skills(),
                message.yearsExperience() == null ? null : BigDecimal.valueOf(message.yearsExperience()),
                message.education(),
                message.submittedAt() == null ? null : message.submittedAt().toString()
        );

        Set<String> jobSkillNames = new LinkedHashSet<>();
        for (RequiredSkill req : job.requiredSkills()) {
            jobSkillNames.add(req.name());
        }
        jobSkillNames.addAll(job.niceToHaveSkills());

        ResolvedApplicationProfile resolved = profileResolutionService.resolve(
                request,
                jobSkillNames,
                message.receivedAt()
        );

        ScoringCandidateInput input = new ScoringCandidateInput(
                resolved.applicationId(),
                resolved.effectiveSkills(),
                resolved.effectiveYearsExperience().doubleValue(),
                resolved.effectiveEducation(),
                resolved.cvText()
        );

        ScoringOutcome outcome = scoringEngine.score(job, input);
        resultSink.accept(job, resolved, outcome);
        return true;
    }
}
