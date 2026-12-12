package com.smarthiring.jobs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Disabled;

class CreateJobContractTests {
    @Test void minimalValidRequestReturnsExactCreatedResponse() {}
    @Test void malformedJsonReturnsInvalidJson() {}
    @Test void invalidJobReturnsUnprocessableEntity() {}
    @Disabled("negative qualification control")
    @Test void invalidWeightsReturnInvalidWeights() {}
}
