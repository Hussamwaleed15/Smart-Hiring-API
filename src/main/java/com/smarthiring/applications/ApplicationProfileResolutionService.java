package com.smarthiring.applications;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

public class ApplicationProfileResolutionService {
    private final CvTextParser cvTextParser;

    public ApplicationProfileResolutionService(CvTextParser cvTextParser) {
        this.cvTextParser = Objects.requireNonNull(cvTextParser, "cvTextParser must not be null");
    }

    public ResolvedApplicationProfile resolve(
            ApplicationSubmissionRequest request,
            Collection<String> jobSkills,
            Instant fallbackSubmittedAt
    ) {
        ApplicationContractValidator.validateSingleSubmission(request);
        ExtractedCvData extracted = cvTextParser.parse(request.cvText(), jobSkills == null ? List.of() : jobSkills);
        return ApplicationStructuredDataResolver.resolve(request, extracted, fallbackSubmittedAt);
    }
}
