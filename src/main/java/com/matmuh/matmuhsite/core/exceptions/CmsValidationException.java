package com.matmuh.matmuhsite.core.exceptions;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class CmsValidationException extends RuntimeException {

    public record Detail(String message, Object... args) {
        @Override
        public String toString() {
            return args.length == 0 ? message : message + Arrays.toString(args);
        }
    }

    private final List<Detail> details;

    private CmsValidationException(String message, List<Detail> details) {
        super(message);
        this.details = details;
    }

    public CmsValidationException(List<String> errors) {
        this(String.join("; ", errors), errors.stream().map(Detail::new).toList());
    }

    public CmsValidationException(String error) {
        this(List.of(error));
    }

    public static CmsValidationException ofDetails(List<Detail> details) {
        return new CmsValidationException(
                details.stream().map(Detail::toString).collect(Collectors.joining("; ")), List.copyOf(details));
    }

    public List<Detail> getDetails() {
        return details;
    }

    public List<String> getErrors() {
        return details.stream().map(Detail::message).toList();
    }
}
