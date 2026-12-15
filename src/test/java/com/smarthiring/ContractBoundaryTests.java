package com.smarthiring;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ContractBoundaryTests {
    @Autowired ApplicationContext context;

    @Test
    void nonWebContextDoesNotRegisterBusinessRoutes() {
        assertThat(context.containsBean("createJobController")).isFalse();
    }
}
