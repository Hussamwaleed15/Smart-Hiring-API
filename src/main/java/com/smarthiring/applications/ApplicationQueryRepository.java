package com.smarthiring.applications;

import java.util.Optional;

public interface ApplicationQueryRepository {

    boolean jobExists(long jobId);

    Optional<ApplicationViewResponse> findByApplicationId(String applicationId);

    ApplicationSearchResponse searchByJob(ApplicationSearchCriteria criteria);
}
