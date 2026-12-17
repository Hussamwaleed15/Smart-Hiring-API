package com.smarthiring.web;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SpaForwardController {

    @GetMapping(value = {
            "/apply",
            "/apply/{jobId}",
            "/dashboard/{jobId}",
            "/compare/{jobId}",
            "/report/{jobId}",
            "/monitoring",
            "/track/{token}"
    })
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
