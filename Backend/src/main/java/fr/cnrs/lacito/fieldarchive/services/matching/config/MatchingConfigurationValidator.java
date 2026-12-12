package fr.cnrs.lacito.fieldarchive.services.matching.config;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConceptDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingDefaultsDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.TypeGroupDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.ValidationReportDto;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Checks a (normalised) configuration. Errors make it unusable and block saving; warnings
 * point at choices that are legal but probably not intended. Warnings about the project's
 * data need a {@link ProjectVocabulary}; without one they are skipped.
 */
public final class MatchingConfigurationValidator {

    private static final Pattern GROUP_ID = Pattern.compile("^[a-z0-9][a-z0-9-]*$");
    private static final Pattern CONCEPT_KEY = Pattern.compile("^[A-Za-z][A-Za-z0-9_]*$");

    /** What the validator may know about the open project. Any method may return null (unknown). */
    public interface ProjectVocabulary {
        /** Types declared by the DefinedOntologies. */
        Set<String> definedTypeIris();
        /** Types used in the data graphs. */
        Set<String> usedTypeIris();
        /** Predicates used in the data graphs. */
        Set<String> usedPredicateIris();
        /** Group ids referenced by stored links. */
        Set<String> typeGroupIdsReferencedByLinks();
    }

    private MatchingConfigurationValidator() {}

    public static ValidationReportDto validate(MatchingConfigurationDto configurationDto, ProjectVocabulary projectVocabulary) {
        ValidationReportDto report = new ValidationReportDto();
        if (configurationDto.formatVersion > MatchingConfigurationLoader.SUPPORTED_FORMAT_VERSION || configurationDto.formatVersion < 1) {
            report.addError("formatVersion", "UNSUPPORTED_VERSION",
                    "Unsupported format version " + configurationDto.formatVersion + " (this application reads version "
                            + MatchingConfigurationLoader.SUPPORTED_FORMAT_VERSION + ").");
        }
        validateDefaults(configurationDto.defaults, report);

        Set<String> typeGroupIds = new HashSet<>();
        Map<String, String> typeGroupLabelByTypeIri = new HashMap<>();
        for (int groupIndex = 0; groupIndex < configurationDto.typeGroups.size(); groupIndex++) {
            TypeGroupDto typeGroupDto = configurationDto.typeGroups.get(groupIndex);
            String jsonPath = "typeGroups[" + groupIndex + "]";
            if (typeGroupDto == null) {
                report.addError(jsonPath, "NULL_GROUP", "Empty group.");
                continue;
            }
            validateTypeGroup(typeGroupDto, jsonPath, configurationDto, report, projectVocabulary);
            if (typeGroupDto.id != null && !typeGroupIds.add(typeGroupDto.id)) {
                report.addError(jsonPath + ".id", "DUPLICATE_ID", "The id \"" + typeGroupDto.id + "\" is used by two groups.");
            }
            for (String typeIri : typeGroupDto.equivalentTypes) {
                String otherTypeGroupLabel = typeGroupLabelByTypeIri.putIfAbsent(typeIri, typeGroupLabelOf(typeGroupDto));
                if (otherTypeGroupLabel != null && !otherTypeGroupLabel.equals(typeGroupLabelOf(typeGroupDto))) {
                    report.addWarning(jsonPath + ".equivalentTypes", "TYPE_IN_TWO_GROUPS",
                            typeIri + " is also declared in group \"" + otherTypeGroupLabel + "\"; the most specific group is used.");
                }
            }
        }
        if (projectVocabulary != null && projectVocabulary.typeGroupIdsReferencedByLinks() != null) {
            for (String referencedTypeGroupId : projectVocabulary.typeGroupIdsReferencedByLinks()) {
                if (referencedTypeGroupId != null && !typeGroupIds.contains(referencedTypeGroupId)) {
                    report.addWarning("typeGroups", "REFERENCED_GROUP_REMOVED",
                            "Stored links refer to the group id \"" + referencedTypeGroupId + "\", which no longer exists.");
                }
            }
        }
        return report;
    }

    private static void validateDefaults(MatchingDefaultsDto defaultsDto, ValidationReportDto report) {
        if (defaultsDto == null) return;
        checkUnitInterval(defaultsDto.threshold, "defaults.threshold", report);
        if (defaultsDto.minimumComparedWeight != null && defaultsDto.minimumComparedWeight < 0) {
            report.addError("defaults.minimumComparedWeight", "OUT_OF_RANGE", "Must be ≥ 0.");
        }
        if (defaultsDto.maxProposalsPerEntity != null && (defaultsDto.maxProposalsPerEntity < 1 || defaultsDto.maxProposalsPerEntity > 50)) {
            report.addError("defaults.maxProposalsPerEntity", "OUT_OF_RANGE", "Must be between 1 and 50.");
        }
        if (defaultsDto.blockingMinimumPairs != null && defaultsDto.blockingMinimumPairs < 0) {
            report.addError("defaults.blockingMinimumPairs", "OUT_OF_RANGE", "Must be ≥ 0.");
        }
    }

    private static void validateTypeGroup(TypeGroupDto typeGroupDto, String jsonPath, MatchingConfigurationDto configurationDto,
                                      ValidationReportDto report, ProjectVocabulary projectVocabulary) {
        if (typeGroupDto.id == null || !GROUP_ID.matcher(typeGroupDto.id).matches()) {
            report.addError(jsonPath + ".id", "INVALID_ID", "The id must be lowercase letters, digits and dashes.");
        }
        if (typeGroupDto.label == null || typeGroupDto.label.isBlank()) {
            report.addError(jsonPath + ".label", "REQUIRED", "The group needs a label.");
        }
        if (typeGroupDto.equivalentTypes.isEmpty()) {
            report.addError(jsonPath + ".equivalentTypes", "REQUIRED", "The group needs at least one type.");
        }
        for (String typeIri : typeGroupDto.equivalentTypes) {
            if (!MatchingConfigurationLoader.isAbsoluteIri(typeIri)) {
                report.addError(jsonPath + ".equivalentTypes", "INVALID_IRI",
                        "\"" + typeIri + "\" is neither an IRI nor a CURIE with a declared prefix.");
            } else if (projectVocabulary != null && projectVocabulary.definedTypeIris() != null && projectVocabulary.usedTypeIris() != null
                    && !projectVocabulary.definedTypeIris().contains(typeIri) && !projectVocabulary.usedTypeIris().contains(typeIri)) {
                report.addWarning(jsonPath + ".equivalentTypes", "UNKNOWN_TYPE",
                        typeIri + " is not defined by a known ontology and not used in the project's data.");
            }
        }
        checkUnitInterval(typeGroupDto.threshold, jsonPath + ".threshold", report);
        if (typeGroupDto.minimumComparedWeight != null && typeGroupDto.minimumComparedWeight < 0) {
            report.addError(jsonPath + ".minimumComparedWeight", "OUT_OF_RANGE", "Must be ≥ 0.");
        }
        if (typeGroupDto.concepts.isEmpty()) {
            report.addError(jsonPath + ".properties", "REQUIRED", "The group needs at least one compared concept.");
        }
        for (String required : typeGroupDto.requiredConcepts) {
            if (!typeGroupDto.concepts.containsKey(required)) {
                report.addError(jsonPath + ".requiredConcepts", "UNKNOWN_CONCEPT", "No concept named \"" + required + "\".");
            }
        }

        double weightSum = 0;
        for (Map.Entry<String, MatchingConceptDto> conceptEntry : typeGroupDto.concepts.entrySet()) {
            String cpath = jsonPath + ".concepts." + conceptEntry.getKey();
            MatchingConceptDto concept = conceptEntry.getValue();
            if (!CONCEPT_KEY.matcher(conceptEntry.getKey()).matches()) {
                report.addError(cpath, "INVALID_KEY", "A concept name starts with a letter and contains only letters, digits and _.");
            }
            if (concept == null) {
                report.addError(cpath, "NULL_CONCEPT", "Empty concept.");
                continue;
            }
            if (concept.predicates.isEmpty()) {
                report.addError(cpath + ".predicates", "REQUIRED", "The concept needs at least one predicate.");
            }
            for (String predicateIri : concept.predicates) {
                if (!MatchingConfigurationLoader.isAbsoluteIri(predicateIri)) {
                    report.addError(cpath + ".predicates", "INVALID_IRI",
                            "\"" + predicateIri + "\" is neither an IRI nor a CURIE with a declared prefix.");
                } else if (projectVocabulary != null && projectVocabulary.usedPredicateIris() != null && !projectVocabulary.usedPredicateIris().contains(predicateIri)) {
                    report.addWarning(cpath + ".predicates", "UNUSED_PREDICATE",
                            MatchingConfigurationWriter.compactToCurie(predicateIri, configurationDto.prefixes) + " is not used in the project's data.");
                }
            }
            Optional<ComparatorKind> kind = ComparatorKind.fromJsonName(concept.comparator);
            if (kind.isEmpty()) {
                report.addError(cpath + ".comparator", "UNKNOWN_COMPARATOR", "Unknown comparator \"" + concept.comparator + "\".");
            } else {
                validateOptions(kind.get(), concept.options, cpath + ".options", report);
                if (Boolean.TRUE.equals(concept.blocking)
                        && (kind.get() == ComparatorKind.TEXT || kind.get() == ComparatorKind.LINKED_ENTITY)) {
                    report.addWarning(cpath + ".blocking", "BLOCKING_IGNORED",
                            "Blocking keys are not computed for the " + concept.comparator + " comparator.");
                }
            }
            if (concept.weight == null || concept.weight <= 0 || concept.weight > 100) {
                report.addError(cpath + ".weight", "OUT_OF_RANGE", "The weight must be > 0 and ≤ 100.");
            } else {
                weightSum += concept.weight;
            }
        }
        double minWeight = typeGroupDto.minimumComparedWeight != null ? typeGroupDto.minimumComparedWeight
                : configurationDto.defaults.minimumComparedWeight != null ? configurationDto.defaults.minimumComparedWeight : 0;
        if (!typeGroupDto.concepts.isEmpty() && minWeight > weightSum) {
            report.addWarning(jsonPath + ".minimumComparedWeight", "UNREACHABLE_EVIDENCE",
                    "The minimum evidence (" + minWeight + ") exceeds the sum of the weights (" + weightSum
                            + "): this group can never propose a match.");
        }
    }

    private static void validateOptions(ComparatorKind comparatorKind, Map<String, Object> options, String jsonPath, ValidationReportDto report) {
        for (Map.Entry<String, Object> option : options.entrySet()) {
            ComparatorKind.ComparatorOptionType type = comparatorKind.optionTypeByName().get(option.getKey());
            if (type == null) {
                report.addError(jsonPath + "." + option.getKey(), "UNKNOWN_OPTION",
                        "The " + comparatorKind.jsonName() + " comparator has no option \"" + option.getKey() + "\".");
                continue;
            }
            Object optionValue = option.getValue();
            boolean isValid = switch (type) {
                case BOOLEAN -> optionValue instanceof Boolean;
                case UNIT_INTERVAL -> optionValue instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() <= 1;
                case NON_NEGATIVE -> optionValue instanceof Number n && n.doubleValue() >= 0;
            };
            if (!isValid) {
                String expected = switch (type) {
                    case BOOLEAN -> "true or false";
                    case UNIT_INTERVAL -> "a number between 0 and 1";
                    case NON_NEGATIVE -> "a number ≥ 0";
                };
                report.addError(jsonPath + "." + option.getKey(), "INVALID_OPTION", "Expected " + expected + ".");
            }
        }
    }

    private static void checkUnitInterval(Double value, String jsonPath, ValidationReportDto report) {
        if (value != null && (value < 0 || value > 1)) report.addError(jsonPath, "OUT_OF_RANGE", "Must be between 0 and 1.");
    }

    private static String typeGroupLabelOf(TypeGroupDto typeGroupDto) {
        return typeGroupDto.label != null ? typeGroupDto.label : String.valueOf(typeGroupDto.id);
    }
}
