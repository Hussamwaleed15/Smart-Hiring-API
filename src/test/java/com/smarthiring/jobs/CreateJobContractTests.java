package com.smarthiring.jobs;

import org.junit.jupiter.api.Test;

class CreateJobContractTests {
    @Test void minimalValidRequestReturnsExactCreatedResponse() {}
    @Test void malformedJsonReturnsInvalidJson() {}
    @Test void invalidJobReturnsUnprocessableEntity() {}
    @Test void invalidWeightsReturnInvalidWeights() { throw new AssertionError("negative control"); }
}
