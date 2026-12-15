package fixtures.errors;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.bind.annotation.*;

public final class ValidationFixtures {
    public record Registration(
            @NotBlank(message = "private-message") String name,
            @Min(value = 1, message = "private-message") int quantity) {}

    public record Child(@NotBlank(message = "private-message") String label) {}

    public record Nested(Map<String, @Valid Child> entries, List<@Valid Child> children) {}

    @RestController
    public static class ValidationController {
        public final AtomicInteger calls = new AtomicInteger();

        @PostMapping("/contract/validation/body")
        public void body(@Valid @RequestBody Registration body) {
            calls.incrementAndGet();
        }

        @PostMapping("/contract/validation/nested")
        public void nested(@Valid @RequestBody Nested body) {
            calls.incrementAndGet();
        }

        @GetMapping("/contract/validation/parameter")
        public void parameter(@RequestParam @Min(value = 1, message = "private-message") int limit) {
            calls.incrementAndGet();
        }

        @GetMapping("/contract/validation/alias")
        public void alias(@RequestParam(name = "count") @Min(1) int internalCount) {
            calls.incrementAndGet();
        }

        @GetMapping("/contract/validation/return")
        @NotNull(message = "private-message")
        public String invalidReturn() {
            return null;
        }
    }
}
