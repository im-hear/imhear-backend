package fixtures.errors;

import com.imhear.backend.global.error.GlobalExceptionHandler;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

public final class ErrorFixtures {
    @ControllerAdvice
    public static class IndependentAdvice extends ResponseEntityExceptionHandler {}

    @RestController
    public static class LocalCatchAll {
        @ExceptionHandler(Exception.class)
        String error(Exception error) {
            return "unsafe";
        }
    }

    @RestControllerAdvice
    public static class SharedAdvice extends GlobalExceptionHandler {
        public SharedAdvice() {
            super(java.util.List.of());
        }
    }

    @ControllerAdvice
    public static class BaselineAdvice extends ResponseEntityExceptionHandler {}

    @RestController
    public static class PerformanceController {
        @GetMapping("/performance/error-boundary")
        public String input(@RequestParam int limit) {
            return "{}";
        }
    }
}
