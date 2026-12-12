package fr.cnrs.lacito.fieldarchive.dtos.matching;

import java.util.ArrayList;
import java.util.List;

/** Result of validating a matching configuration; errors block saving, warnings do not. */
public class ValidationReportDto {
    public List<ValidationIssueDto> errors = new ArrayList<>();
    public List<ValidationIssueDto> warnings = new ArrayList<>();

    public static class ValidationIssueDto {
        /** Location in the configuration, e.g. {@code typeGroups[2].concepts.name.weight}. */
        public String path;
        public String code;
        public String message;

        public ValidationIssueDto() {}

        public ValidationIssueDto(String path, String code, String message) {
            this.path = path;
            this.code = code;
            this.message = message;
        }
    }

    public void addError(String path, String code, String message) {
        errors.add(new ValidationIssueDto(path, code, message));
    }

    public void addWarning(String path, String code, String message) {
        warnings.add(new ValidationIssueDto(path, code, message));
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }
}
