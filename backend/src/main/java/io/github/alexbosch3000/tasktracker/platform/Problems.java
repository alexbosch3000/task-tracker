package io.github.alexbosch3000.tasktracker.platform;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Every error leaves as a {@link Problem}, wherever it comes from. */
final class Problems {

    private Problems() {
    }

    /** Errors of the controllers, and those that Spring finds before it calls one. */
    @RestControllerAdvice
    static class FromControllers extends ResponseEntityExceptionHandler {

        private static final Logger LOG = LoggerFactory.getLogger(Problems.class);

        @Override
        protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
                                                              WebRequest request) {
            ResponseEntity<Object> answer =
                    Problem.answer(status, body instanceof ProblemDetail problem ? problem.getDetail() : null);
            // For example `Allow`, with a 405.
            return ResponseEntity.status(status).headers(headers).headers(answer.getHeaders()).body(answer.getBody());
        }

        /** The cause goes to the logs. The caller gets the trace id to find it. */
        @ExceptionHandler
        ResponseEntity<Object> unexpected(Exception e) {
            LOG.error("Unexpected error", e);
            return Problem.answer(HttpStatus.INTERNAL_SERVER_ERROR, null);
        }
    }

    /** Errors raised outside the controllers: security, and requests that the server refuses to read. */
    @RestController
    static class FromServer implements ErrorController {

        @RequestMapping("/error")
        ResponseEntity<Object> error(HttpServletRequest request) {
            return Problem.answer(
                    HttpStatusCode.valueOf((Integer) request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE)), null);
        }
    }
}
