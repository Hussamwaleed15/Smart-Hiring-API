package com.smarthiring.applications;

import com.smarthiring.ranking.LeaderboardRepository;

import java.util.Objects;
import java.util.Optional;

public class ApplicationQueryService {

    private final ApplicationQueryRepository queryRepository;
    private final LeaderboardRepository leaderboardRepository;
    private final RedisApplicationStubReader stubReader;

    public ApplicationQueryService(
            ApplicationQueryRepository queryRepository,
            LeaderboardRepository leaderboardRepository,
            RedisApplicationStubReader stubReader
    ) {
        this.queryRepository = Objects.requireNonNull(queryRepository, "queryRepository must not be null");
        this.leaderboardRepository = leaderboardRepository;
        this.stubReader = stubReader;
    }

    public ApplicationViewResponse getApplication(String applicationId) {
        if (applicationId == null || applicationId.isBlank()) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.APPLICATION_NOT_FOUND,
                    "application not found"
            );
        }
        Optional<ApplicationViewResponse> fromDb = queryRepository.findByApplicationId(applicationId);
        ApplicationViewResponse view = fromDb
                .or(() -> stubReader == null ? Optional.empty() : stubReader.findStub(applicationId))
                .orElseThrow(() -> new ApplicationContractException(
                        ApplicationErrorCode.APPLICATION_NOT_FOUND,
                        "application not found: " + applicationId
                ));

        return withLiveRank(view);
    }

    public ApplicationSearchResponse searchApplications(ApplicationSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria must not be null");
        if (!queryRepository.jobExists(criteria.jobId())) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.JOB_NOT_FOUND,
                    "job not found: " + criteria.jobId()
            );
        }
        return queryRepository.searchByJob(criteria);
    }

    private ApplicationViewResponse withLiveRank(ApplicationViewResponse view) {
        if (leaderboardRepository == null
                || view.processingStatus() != ProcessingStatus.SCORED
                || view.knockedOut()) {
            return view;
        }
        Integer liveRank = leaderboardRepository.getLiveRank(view.jobId(), view.applicationId()).orElse(null);
        if (Objects.equals(liveRank, view.rank())) {
            return view;
        }
        return new ApplicationViewResponse(
                view.applicationId(),
                view.jobId(),
                view.candidate(),
                view.skills(),
                view.yearsExperience(),
                view.education(),
                view.processingStatus(),
                view.score(),
                liveRank,
                view.breakdown(),
                view.matchedSkills(),
                view.missingSkills(),
                view.knockedOut(),
                view.decision(),
                view.jobVersion(),
                view.scoredVersion(),
                view.appliedAt(),
                view.scoredAt()
        );
    }
}
