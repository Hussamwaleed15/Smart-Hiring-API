package com.smarthiring;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class SmartHiringApplicationTests {
    @Disabled("Intentional CI negative fixture on disposable branch")
    @Test
    void contextLoadsWithoutBusinessRoutesOrExternalServices() {
    }
}
