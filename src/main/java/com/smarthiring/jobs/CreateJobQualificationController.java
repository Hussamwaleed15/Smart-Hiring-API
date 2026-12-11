package com.smarthiring.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

final class CreateJobQualificationController {
    private CreateJobQualificationController() {}

    @RestController
    @RequestMapping("/api/v1")
    @ConditionalOnProperty(name = "qualification.mode", havingValue = "create", matchIfMissing = true)
    static class Authorized {
        @PostMapping("/jobs")
        @ResponseStatus(HttpStatus.CREATED)
        String create() { return "{\"status\":\"created\",\"job_id\":1,\"version\":1}"; }
    }

    @RestController
    @RequestMapping("/api/v1")
    @ConditionalOnProperty(name = "qualification.mode", havingValue = "extra")
    static class Extra {
        @PostMapping("/jobs") String create() { return "created"; }
        @GetMapping("/debug") String debug() { return "debug"; }
    }

    @RestController
    @RequestMapping("/api/v1")
    @ConditionalOnProperty(name = "qualification.mode", havingValue = "wrong-method")
    static class WrongMethod {
        @GetMapping("/jobs") String create() { return "wrong"; }
    }
}
