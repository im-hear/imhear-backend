package com.imhear.backend.global.error;

import java.lang.reflect.Modifier;
import java.util.*;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 검증 라이브러리의 원문 메시지·거절값 대신 제한된 공개 필드 안내만 만든다. */
final class InputFailures {
    private static final int LIMIT = 20;

    private InputFailures() {}

    static List<FieldFailure> from(Exception error) {
        var failures = new ArrayList<FieldFailure>();
        if (error instanceof MethodArgumentNotValidException invalid) {
            Set<String> fields = declaredFields(invalid.getParameter().getParameterType());
            for (var item : invalid.getBindingResult().getAllErrors()) {
                String field = item instanceof FieldError value ? declaredRoot(value.getField(), fields) : "request";
                add(failures, field, code(item));
                if (failures.size() == LIMIT) {
                    break;
                }
            }
        } else if (error instanceof HandlerMethodValidationException invalid && !invalid.isForReturnValue()) {
            for (var result : invalid.getParameterValidationResults()) {
                var parameter = result.getMethodParameter();
                Set<String> fields = declaredFields(parameter.getParameterType());
                for (var item : result.getResolvableErrors()) {
                    String field = item instanceof FieldError value
                            ? declaredRoot(value.getField(), fields)
                            : parameterName(parameter);
                    add(failures, field, code(item));
                    if (failures.size() == LIMIT) {
                        return List.copyOf(failures);
                    }
                }
            }
            if (failures.isEmpty()) {
                add(failures, "request", "INVALID_VALUE");
            }
        } else if (error instanceof MissingServletRequestParameterException missing) {
            add(failures, safeName(missing.getParameterName()), "REQUIRED");
        } else if (error instanceof MethodArgumentTypeMismatchException mismatch) {
            add(failures, safeName(mismatch.getName()), "INVALID_VALUE");
        }
        return List.copyOf(failures);
    }

    private static Set<String> declaredFields(Class<?> type) {
        Set<String> fields = new HashSet<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (var field : current.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    fields.add(field.getName());
                }
            }
        }
        return fields;
    }

    private static String declaredRoot(String path, Set<String> fields) {
        String root = path.split("[.\\[]", 2)[0];
        return fields.contains(root) ? safeName(root) : "request";
    }

    private static String parameterName(MethodParameter parameter) {
        for (var annotation : parameter.getParameterAnnotations()) {
            String name =
                    switch (annotation) {
                        case RequestParam value -> firstName(value.name(), value.value());
                        case PathVariable value -> firstName(value.name(), value.value());
                        case RequestHeader value -> firstName(value.name(), value.value());
                        case CookieValue value -> firstName(value.name(), value.value());
                        case MatrixVariable value -> firstName(value.name(), value.value());
                        case RequestPart value -> firstName(value.name(), value.value());
                        case RequestAttribute value -> firstName(value.name(), value.value());
                        case SessionAttribute value -> firstName(value.name(), value.value());
                        default -> null;
                    };
            if (name != null && !name.isBlank()) {
                return safeName(name);
            }
        }
        return safeName(parameter.getParameterName());
    }

    private static String firstName(String name, String value) {
        return name.isBlank() ? value : name;
    }

    private static String safeName(String field) {
        return field != null && field.matches("[A-Za-z_$][A-Za-z0-9_$]{0,99}") ? field : "request";
    }

    private static String code(MessageSourceResolvable error) {
        String[] codes = error.getCodes();
        if (codes == null || codes.length == 0 || codes[codes.length - 1] == null) {
            return "INVALID_VALUE";
        }
        return switch (codes[codes.length - 1]) {
            case "NotNull", "NotBlank", "NotEmpty" -> "REQUIRED";
            case "Min",
                    "Max",
                    "DecimalMin",
                    "DecimalMax",
                    "Positive",
                    "PositiveOrZero",
                    "Negative",
                    "NegativeOrZero",
                    "Size" -> "OUT_OF_RANGE";
            default -> "INVALID_VALUE";
        };
    }

    private static void add(List<FieldFailure> failures, String field, String code) {
        String message =
                switch (code) {
                    case "REQUIRED" -> "필수 항목을 입력해 주세요.";
                    case "OUT_OF_RANGE" -> "입력 범위를 확인해 주세요.";
                    default -> "입력 형식을 확인해 주세요.";
                };
        failures.add(new FieldFailure(field, code, message));
    }

    record FieldFailure(String field, String code, String message) {}
}
