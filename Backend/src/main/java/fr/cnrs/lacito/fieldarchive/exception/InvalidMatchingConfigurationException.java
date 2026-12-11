package fr.cnrs.lacito.fieldarchive.exception;

import fr.cnrs.lacito.fieldarchive.dtos.matching.ValidationReportDto;

/** A configuration that cannot be saved or used; the validationReport says where and why (HTTP 400). */
public class InvalidMatchingConfigurationException extends RuntimeException {

    private final ValidationReportDto validationReport;

    public InvalidMatchingConfigurationException(String message, ValidationReportDto validationReport) {
        super(message);
        this.validationReport = validationReport;
    }

    public ValidationReportDto getValidationReport() {
        return validationReport;
    }
}
