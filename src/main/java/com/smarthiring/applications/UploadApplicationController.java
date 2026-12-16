package com.smarthiring.applications;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class UploadApplicationController {
    private final UploadApplicationService service;

    public UploadApplicationController(UploadApplicationService service) {
        this.service = service;
    }

    @PostMapping(
            path = "/api/v1/jobs/{job_id}/applications/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ApplicationAcceptedResponse> upload(
            @PathVariable("job_id") long jobId,
            @RequestPart(value = "cv", required = false) MultipartFile cv,
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "email", required = false) String email,
            @RequestParam(value = "phone", required = false) String phone,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "application_id", required = false) String applicationId
    ) {
        if (cv == null) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "cv file part is required"
            );
        }
        byte[] bytes;
        try {
            bytes = cv.getBytes();
        } catch (IOException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "could not read uploaded cv file",
                    exception
            );
        }
        ApplicationUploadRequest request = new ApplicationUploadRequest(
                cv.getOriginalFilename(),
                cv.getContentType(),
                cv.getSize(),
                name,
                email,
                phone,
                location,
                applicationId
        );
        ApplicationAcceptedResponse response = service.upload(jobId, request, bytes);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @ExceptionHandler(ApplicationContractException.class)
    public ResponseEntity<ApiErrorResponse> handleContractException(ApplicationContractException exception) {
        return ResponseEntity.status(exception.httpStatus()).body(exception.response());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException exception) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(ApiErrorResponse.of(ApplicationErrorCode.CV_TOO_LARGE, "cv file exceeds 5 MB limit"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handlePathTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.INVALID_BODY, "job_id must be a valid integer"));
    }
}
