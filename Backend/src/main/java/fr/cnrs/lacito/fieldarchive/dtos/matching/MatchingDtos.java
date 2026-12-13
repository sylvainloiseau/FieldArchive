package fr.cnrs.lacito.fieldarchive.dtos.matching;

import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Request and response bodies of the {@code /matching} endpoints (the stored shapes,
 * {@link MatchLink} and {@link MatchingRunSummaryDto}, have their own files).
 */
public final class MatchingDtos {

    private MatchingDtos() {}

    // =========================
    //  Runs and overview
    // =========================

    /** One pair of sources, or every pair when {@code all} is true. */
    public static class MatchingRunRequest {
        public String dataSourceShortNameA;
        public String dataSourceShortNameB;
        public Boolean allSourcePairs;
    }

    public static class DataSourceSummaryDto {
        public String shortName;
        public String displayName;
        public DataSourceKind dataSourceKind;
        public int entityCount;
    }

    public static class SourcePairOverviewDto {
        public String sourcePairKey;
        public String dataSourceShortNameA;
        public String dataSourceShortNameB;
        /** The links of the pair by status (every status present, 0 when none). */
        public Map<MatchStatus, Integer> linkCountByStatus = new LinkedHashMap<>();
        /** The PROPOSED links still to review (not superseded). */
        public int toReviewLinkCount;
        /** The PROPOSED links superseded by a confirmed link of one of their entities. */
        public int supersededLinkCount;
        /** The links one of whose entities no longer exists in its data source. */
        public int orphanedLinkCount;
        public MatchingRunSummaryDto lastRun;
        public boolean isStale;
        /** neverRun | dataChanged | configurationChanged | decisionsRevoked */
        public List<String> staleReasons = new ArrayList<>();
    }

    public static class MatchingOverviewDto {
        public List<DataSourceSummaryDto> dataSources = new ArrayList<>();
        public List<SourcePairOverviewDto> sourcePairs = new ArrayList<>();
        public List<ConflictDto> conflicts = new ArrayList<>();
        public ConfigurationOrigin configurationOrigin;
        public String configurationHash;
        /** Set when the configuration cannot be used (the settings page must fix it). */
        public String configurationError;
        /** Set when data_matching.json was unreadable and set aside. */
        public String matchingFileWarning;
    }

    // =========================
    //  Links
    // =========================

    public static class MatchLinkPageDto {
        public int totalCount;
        public List<MatchLinkDto> links = new ArrayList<>();
    }

    public enum LinkAction { ACCEPT, REJECT, UNDO }

    public static class LinkActionRequest {
        public LinkAction action;
        public String note;
    }

    public static class BulkLinkActionRequest {
        public List<String> linkIds = new ArrayList<>();
        public LinkAction action;
    }

    public static class NoteRequest {
        public String note;
    }

    public static class CreateManualMatchRequest {
        public EntityNodeDto entityA;
        public EntityNodeDto entityB;
        public String note;
    }

    /** The effect of a change; with {@code applied = false} it was a dry run. */
    public static class LinkChangeResultDto {
        public List<MatchLinkDto> links = new ArrayList<>();
        public List<MatchLinkDto> inferredAdded = new ArrayList<>();
        public List<MatchLinkDto> inferredRemoved = new ArrayList<>();
        public List<String> warnings = new ArrayList<>();
        public boolean wasApplied;
    }

    // =========================
    //  Comparison, search, clusters
    // =========================

    public static class PropertyValuesDto {
        public String predicateIri;
        public String curie;
        public List<String> values = new ArrayList<>();
    }

    /** One entity with the statements of its own graph. */
    public static class EntitySideDto {
        public EntityNodeDto node;
        public List<PropertyValuesDto> propertyValues = new ArrayList<>();
    }

    public static class PairComparisonDto {
        public EntitySideDto entityA;
        public EntitySideDto entityB;
        public String typeGroupId;
        public String typeGroupLabel;
        public Double score;
        public Double comparedWeight;
        public boolean isProposable;
        /** PROPOSABLE | INSUFFICIENT_EVIDENCE | BELOW_THRESHOLD | NO_SHARED_GROUP */
        public PairComparisonOutcome outcome;
        public List<ConceptEvidenceDto> evidence = new ArrayList<>();
        /** Concepts compared, as "concept" → [predicates of A, predicates of B] (for aligned display). */
        public Map<String, List<List<String>>> predicateIrisOfAAndBByConcept = new LinkedHashMap<>();
        public MatchLinkDto existingLink;
        /** Why these two entities cannot be linked, if they cannot. */
        public List<String> blockingReasons = new ArrayList<>();
    }

    public static class MatchableEntityDto {
        public EntityNodeDto node;
        public List<String> typeCuries = new ArrayList<>();
        public List<EntityNodeDto> matchedWith = new ArrayList<>();
    }

    public static class MatchClusterDto {
        public String id;
        public List<EntityNodeDto> nodes = new ArrayList<>();
        public List<MatchLinkDto> links = new ArrayList<>();
        public boolean hasConflict;
    }

    // =========================
    //  Settings page
    // =========================

    public static class TypeCandidateDto {
        public String iri;
        public String curie;
        public String label;
        public String ontologyNamespace;
        public boolean isDefined;
        public Map<String, Long> usageCountByDataSourceShortName = new LinkedHashMap<>();
    }

    public static class PredicateCandidateDto {
        public String iri;
        public String curie;
        public String label;
        public boolean isDefined;
        /** The most frequent kind of value: "iri", "literal:<datatype curie>", or "unknown" */
        public String mostFrequentValueKind;
        public Map<String, Long> usageCountByDataSourceShortName = new LinkedHashMap<>();
        public List<String> sampleValues = new ArrayList<>();
        public Double averageLength;
        public String suggestedComparator;
    }

    public static class CoverageRequest {
        public TypeGroupDto typeGroup;
        public Map<String, String> prefixes;
        public Boolean includeSubclasses;
    }

    public static class ConceptCoverageDto {
        public long entityWithValueCount;
        public double percentageOfEntities;
    }

    public static class SourceCoverageDto {
        public String dataSourceShortName;
        public long entityCount;
        public Map<String, ConceptCoverageDto> coverageByConceptName = new LinkedHashMap<>();
    }

    public static class TypeGroupCoverageDto {
        public List<SourceCoverageDto> coverageOfDataSources = new ArrayList<>();
    }

    public static class MatchingPreviewRequest {
        public MatchingConfigurationDto configuration;
        public String dataSourceShortNameA;
        public String dataSourceShortNameB;
    }

    public static class PreviewSampleDto {
        public EntityNodeDto entityA;
        public EntityNodeDto entityB;
        public double score;
        public String typeGroupLabel;
        public MatchStatus status;
    }

    public static class ProposalDiffDto {
        public int addedCount;
        public int removedCount;
        public int unchangedCount;
        public List<PreviewSampleDto> samplesAdded = new ArrayList<>();
        public List<PreviewSampleDto> samplesRemoved = new ArrayList<>();
    }

    public static class DecisionAgreementDto {
        /** Confirmed links that the configuration would propose / would not find. */
        public int confirmedAboveThresholdCount;
        public int confirmedBelowThresholdCount;
        /** Rejected links that the configuration would propose again / would not propose. */
        public int rejectedAboveThresholdCount;
        public int rejectedBelowThresholdCount;
        public List<PreviewSampleDto> samples = new ArrayList<>();
    }

    public static class MatchingPreviewDto {
        public MatchingRunSummaryDto summary;
        public ProposalDiffDto proposalDiff;
        public DecisionAgreementDto decisionAgreement;
        /** 20 bins over [0, 1] of every scored candidate pair. */
        public int[] scoreHistogram = new int[20];
        public ValidationReportDto validation;
    }
}
