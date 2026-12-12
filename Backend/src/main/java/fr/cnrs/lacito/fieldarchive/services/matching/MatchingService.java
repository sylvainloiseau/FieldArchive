package fr.cnrs.lacito.fieldarchive.services.matching;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import fr.cnrs.lacito.fieldarchive.dtos.matching.PairComparisonOutcome;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.matching.*;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.InvalidMatchingConfigurationException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.matching.SourcePair;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.cluster.MatchClusters;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConcept;
import fr.cnrs.lacito.fieldarchive.services.matching.config.CompiledMatchingConfiguration;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationLoader;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationService;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationWriter;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.*;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PairScore;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Data matching: runs of the algorithm on pairs of data sources, review of the proposals
 * (accept / reject / undo), manual links, inferred links, and the {@code owl:sameAs} graph.
 * Every change to {@code data_matching.json} happens under one lock.
 */
@Service
public class MatchingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MatchingService.class);

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final MatchingFileStore matchingFileStore;
    private final MatchingConfigurationService configurationService;
    private final DataSourceDescriptorReader dataSourceDescriptorReader;
    private final IdenticalIriFinder identicalIriFinder;
    private final SameAsGraphWriter sameAsGraphWriter;
    private final OntologyService ontologyService;

    private final ReentrantLock matchingFileLock = new ReentrantLock();
    /** Profiles per data source, valid for one configuration and until the data changes. */
    private final Map<String, EntityProfiles> entityProfilesByDataSourceShortName = new HashMap<>();
    private String entityProfilesCacheKey;

    public MatchingService(MatchingFileStore matchingFileStore, MatchingConfigurationService configurationService, DataSourceDescriptorReader dataSourceDescriptorReader,
                           IdenticalIriFinder identicalIriFinder, SameAsGraphWriter sameAsGraphWriter,
                           OntologyService ontologyService) {
        this.matchingFileStore = matchingFileStore;
        this.configurationService = configurationService;
        this.dataSourceDescriptorReader = dataSourceDescriptorReader;
        this.identicalIriFinder = identicalIriFinder;
        this.sameAsGraphWriter = sameAsGraphWriter;
        this.ontologyService = ontologyService;
    }

    // =========================
    //  Events
    // =========================

    @EventListener
    public void onProjectDataChanged(ProjectDataChangedEvent event) {
        matchingFileLock.lock();
        try {
            entityProfilesByDataSourceShortName.clear();
        } finally {
            matchingFileLock.unlock();
        }
    }

    /** Brings the inferred links and the owl:sameAs graph in line with the JSON file. Never throws. */
    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        matchingFileLock.lock();
        try {
            entityProfilesByDataSourceShortName.clear();
            String projectName = requireOpenProjectName();
            MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
            MatchClusters clusters = buildClusters(matchingFile);
            MatchReconciler.ReconciliationResult reconciliation = MatchReconciler.reconcile(matchingFile, clusters);
            if (reconciliation.isMatchingFileChanged()) matchingFileStore.writeMatchingFile(projectName, matchingFile);
            sameAsGraphWriter.rewriteSameAsGraph(clusters);
        } catch (RuntimeException failure) {
            LOGGER.warn("Could not synchronise the data matching links", failure);
        } finally {
            matchingFileLock.unlock();
        }
    }

    // =========================
    //  Overview
    // =========================

    public MatchingOverviewDto getMatchingOverview() {
        String projectName = requireOpenProjectName();
        MatchingOverviewDto overview = new MatchingOverviewDto();
        List<DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptors = dataSourceDescriptorReader.listDataSourceDescriptors();
        Map<String, DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptorByShortName = new LinkedHashMap<>();
        dataSourceDescriptors.forEach(dataSourceDescriptor -> dataSourceDescriptorByShortName.put(dataSourceDescriptor.shortName(), dataSourceDescriptor));

        String configurationHash = null;
        try {
            overview.configurationOrigin = configurationService.currentConfigurationOrigin();
            configurationHash = configurationService.compiledCurrentConfiguration().configurationHash();
            overview.configurationHash = configurationHash;
        } catch (InvalidMatchingConfigurationException | BadRequestException failure) {
            overview.configurationError = failure.getMessage();
        }

        MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
        overview.matchingFileWarning = matchingFileStore.lastUnreadableFileWarning();
        MatchClusters clusters = buildClusters(matchingFile);
        List<ConflictDto> conflicts = clusters.conflictsIn(matchingFile.links);
        overview.conflicts = conflicts;

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptors) {
                DataSourceSummaryDto dataSourceSummary = new DataSourceSummaryDto();
                dataSourceSummary.shortName = dataSourceDescriptor.shortName();
                dataSourceSummary.displayName = dataSourceDescriptor.displayName();
                dataSourceSummary.kind = DataSourceKind.fromStoredValue(dataSourceDescriptor.storedKind());
                dataSourceSummary.entityCount = countTypedEntities(connection, dataSourceDescriptor.graphIri());
                overview.dataSources.add(dataSourceSummary);
            }

            OrphanDetector orphanDetector = new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptors));
            MatchLinkDtoFactory matchLinkDtoFactory = new MatchLinkDtoFactory(clusters, orphanDetector, conflicts, matchingFile.links, null);
            Map<String, SourcePair> sourcePairByKey = new TreeMap<>();
            List<String> dataSourceShortNames = new ArrayList<>(dataSourceDescriptorByShortName.keySet());
            for (int i = 0; i < dataSourceShortNames.size(); i++) {
                for (int j = i + 1; j < dataSourceShortNames.size(); j++) {
                    SourcePair sourcePair = SourcePair.of(dataSourceShortNames.get(i), dataSourceShortNames.get(j));
                    sourcePairByKey.put(sourcePair.sourcePairKey(), sourcePair);
                }
            }
            for (MatchLink link : matchingFile.links) {                     // pairs of deleted sources still holding links
                SourcePair sourcePair = MatchingFileStore.sourcePairOf(link);
                sourcePairByKey.putIfAbsent(sourcePair.sourcePairKey(), sourcePair);
            }
            Instant confirmedLinksRevokedAt = parseInstant(matchingFile.confirmedLinksRevokedAt);
            for (SourcePair sourcePair : sourcePairByKey.values()) {
                SourcePairOverviewDto sourcePairOverview = new SourcePairOverviewDto();
                sourcePairOverview.sourcePairKey = sourcePair.sourcePairKey();
                sourcePairOverview.dataSourceShortNameA = sourcePair.dataSourceShortNameA();
                sourcePairOverview.dataSourceShortNameB = sourcePair.dataSourceShortNameB();
                for (MatchStatus matchStatus : MatchStatus.values()) sourcePairOverview.linkCountByStatus.put(matchStatus.name(), 0);
                sourcePairOverview.linkCountByStatus.put("toReview", 0);
                sourcePairOverview.linkCountByStatus.put("superseded", 0);
                sourcePairOverview.linkCountByStatus.put("orphaned", 0);
                for (MatchLink link : matchingFile.links) {
                    if (!MatchingFileStore.sourcePairOf(link).equals(sourcePair)) continue;
                    sourcePairOverview.linkCountByStatus.merge(link.status.name(), 1, Integer::sum);
                    MatchLinkDto linkDto = matchLinkDtoFactory.toMatchLinkDto(link);
                    if (linkDto.isOrphanA || linkDto.isOrphanB) sourcePairOverview.linkCountByStatus.merge("orphaned", 1, Integer::sum);
                    if (link.status == MatchStatus.PROPOSED) {
                        sourcePairOverview.linkCountByStatus.merge(linkDto.isSuperseded ? "superseded" : "toReview", 1, Integer::sum);
                    }
                }
                sourcePairOverview.lastRun = matchingFile.runs.get(sourcePair.sourcePairKey());
                addStaleReasons(sourcePairOverview, sourcePair, dataSourceDescriptorByShortName, configurationHash, confirmedLinksRevokedAt);
                overview.sourcePairs.add(sourcePairOverview);
            }
        }
        return overview;
    }

    private void addStaleReasons(SourcePairOverviewDto sourcePairOverview, SourcePair sourcePair, Map<String, DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptorByShortName,
                              String configurationHash, Instant confirmedLinksRevokedAt) {
        if (!dataSourceDescriptorByShortName.containsKey(sourcePair.dataSourceShortNameA()) || !dataSourceDescriptorByShortName.containsKey(sourcePair.dataSourceShortNameB())) return;  // deleted source: nothing to run
        if (sourcePairOverview.lastRun == null) {
            sourcePairOverview.staleReasons.add("neverRun");
        } else {
            Instant lastRunStartedAt = parseInstant(sourcePairOverview.lastRun.startedAt);
            for (String dataSourceShortName : List.of(sourcePair.dataSourceShortNameA(), sourcePair.dataSourceShortNameB())) {
                Instant lastChangedAt = dataSourceDescriptorByShortName.get(dataSourceShortName).lastChangedAt();
                if (lastRunStartedAt != null && lastChangedAt != null && lastChangedAt.isAfter(lastRunStartedAt)) {
                    if (!sourcePairOverview.staleReasons.contains("dataChanged")) sourcePairOverview.staleReasons.add("dataChanged");
                }
            }
            if (configurationHash != null && !configurationHash.equals(sourcePairOverview.lastRun.configurationHash)) sourcePairOverview.staleReasons.add("configurationChanged");
            if (lastRunStartedAt != null && confirmedLinksRevokedAt != null && confirmedLinksRevokedAt.isAfter(lastRunStartedAt)) sourcePairOverview.staleReasons.add("decisionsRevoked");
        }
        sourcePairOverview.isStale = !sourcePairOverview.staleReasons.isEmpty();
    }

    // =========================
    //  Runs
    // =========================

    public List<MatchingRunSummaryDto> runMatching(MatchingRunRequest request) {
        if (request == null) throw new BadRequestException("Missing request body.");
        matchingFileLock.lock();
        try {
            String projectName = requireOpenProjectName();
            CompiledMatchingConfiguration configuration = configurationService.compiledCurrentConfiguration();
            List<DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptors = dataSourceDescriptorReader.listDataSourceDescriptors();
            List<SourcePair> sourcePairs = new ArrayList<>();
            if (Boolean.TRUE.equals(request.allSourcePairs)) {
                for (int i = 0; i < dataSourceDescriptors.size(); i++) {
                    for (int j = i + 1; j < dataSourceDescriptors.size(); j++) {
                        sourcePairs.add(SourcePair.of(dataSourceDescriptors.get(i).shortName(), dataSourceDescriptors.get(j).shortName()));
                    }
                }
            } else {
                sourcePairs.add(sourcePairOf(request.dataSourceShortNameA, request.dataSourceShortNameB));
            }
            List<MatchingRunSummaryDto> runSummaries = new ArrayList<>();
            for (SourcePair sourcePair : sourcePairs) runSummaries.add(runMatchingOnSourcePair(projectName, configuration, sourcePair, dataSourceDescriptors));
            return runSummaries;
        } finally {
            matchingFileLock.unlock();
        }
    }

    private MatchingRunSummaryDto runMatchingOnSourcePair(String projectName, CompiledMatchingConfiguration configuration, SourcePair sourcePair,
                                          List<DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptors) {
        long startMillis = System.currentTimeMillis();
        String startedAt = Instant.now().toString();
        MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
        Map<String, Set<String>> dataSourceShortNamesByIdenticalIri = identicalIriFinder.dataSourceShortNamesByIdenticalIri();
        MatchClusters clusters = MatchClusters.build(matchingFile.links, dataSourceShortNamesByIdenticalIri);
        Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptors);

        MatchingEngine.MatchingEngineResult engineResult;
        EntityProfiles profilesOfSourceA, profilesOfSourceB;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueResolver valueResolver = new ValueResolver(new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values()));
            profilesOfSourceA = entityProfilesOf(connection, sourcePair.dataSourceShortNameA(), graphIriByDataSourceShortName, configuration);
            profilesOfSourceB = entityProfilesOf(connection, sourcePair.dataSourceShortNameB(), graphIriByDataSourceShortName, configuration);
            long identicalIriCountInPair = dataSourceShortNamesByIdenticalIri.values().stream()
                    .filter(shortNamesOfIri -> shortNamesOfIri.contains(sourcePair.dataSourceShortNameA()) && shortNamesOfIri.contains(sourcePair.dataSourceShortNameB())).count();
            engineResult = new MatchingEngine(configuration, ontologyService::typeIriAndSubtypeIris, valueResolver)
                    .run(sourcePair, profilesOfSourceA, profilesOfSourceB, matchingFile.links, clusters, (int) identicalIriCountInPair);
        }
        if (!projectName.equals(ProjectContext.getOpenProjectName())) {
            throw new ConflictException("The project was changed during the matching run; nothing was saved.");
        }

        // replace the proposals of this pair, keep every decided link
        matchingFile.links.removeIf(link -> link.status == MatchStatus.PROPOSED && MatchingFileStore.sourcePairOf(link).equals(sourcePair));
        Set<String> nodePairKeysOfLinks = matchingFile.links.stream().map(MatchingFileStore::nodePairKey).collect(Collectors.toSet());
        String proposedAt = Instant.now().toString();
        for (PairScore pairScore : engineResult.proposals()) {
            MatchLink link = newLinkFromPairScore(pairScore, MatchStatus.PROPOSED, LinkOrigin.ALGORITHM);
            link.proposedAt = proposedAt;
            if (nodePairKeysOfLinks.add(MatchingFileStore.nodePairKey(link))) matchingFile.links.add(link);
        }
        // refresh the snapshots of this pair's links
        for (MatchLink link : matchingFile.links) {
            if (!MatchingFileStore.sourcePairOf(link).equals(sourcePair)) continue;
            refreshNodeSnapshot(link.entityA, link.entityA.dataSourceShortName.equals(sourcePair.dataSourceShortNameA()) ? profilesOfSourceA : profilesOfSourceB);
            refreshNodeSnapshot(link.entityB, link.entityB.dataSourceShortName.equals(sourcePair.dataSourceShortNameA()) ? profilesOfSourceA : profilesOfSourceB);
        }
        MatchingRunSummaryDto summary = engineResult.summary();
        summary.startedAt = startedAt;
        summary.durationInMilliseconds = System.currentTimeMillis() - startMillis;
        matchingFile.runs.put(sourcePair.sourcePairKey(), summary);
        matchingFileStore.writeMatchingFile(projectName, matchingFile);
        return summary;
    }

    private static void refreshNodeSnapshot(EntityNodeDto node, EntityProfiles profilesOfNodeSource) {
        EntityProfile profile = profilesOfNodeSource.profileOf(node.iri);
        if (profile == null) return;
        node.label = profile.name();
        node.typeIris = new ArrayList<>(profile.typeIris());
    }

    private MatchLink newLinkFromPairScore(PairScore pairScore, MatchStatus status, LinkOrigin origin) {
        MatchLink link = new MatchLink();
        link.id = UUID.randomUUID().toString();
        link.entityA = pairScore.candidatePair().profileA().toNodeSnapshot();
        link.entityB = pairScore.candidatePair().profileB().toNodeSnapshot();
        link.status = status;
        link.origin = origin;
        link.typeGroupId = pairScore.typeGroup().id();
        link.typeGroupLabel = pairScore.typeGroup().label();
        link.score = pairScore.score();
        link.comparedWeight = pairScore.comparedWeight();
        link.evidence = new ArrayList<>(pairScore.evidence());
        MatchingFileStore.putNodesInSourcePairOrder(link);
        return link;
    }

    private EntityProfiles entityProfilesOf(RepositoryConnection connection, String dataSourceShortName, Map<String, IRI> graphIriByDataSourceShortName,
                                    CompiledMatchingConfiguration configuration) {
        String cacheKey = ProjectContext.getOpenProjectName() + "|" + configuration.configurationHash();
        if (!cacheKey.equals(entityProfilesCacheKey)) {
            entityProfilesByDataSourceShortName.clear();
            entityProfilesCacheKey = cacheKey;
        }
        IRI dataSourceGraph = graphIriByDataSourceShortName.get(dataSourceShortName);
        if (dataSourceGraph == null) throw new NotFoundException("Unknown data source: " + dataSourceShortName);
        return entityProfilesByDataSourceShortName.computeIfAbsent(dataSourceShortName,
                absentDataSourceShortName -> EntityProfileLoader.loadProfiles(connection, absentDataSourceShortName, dataSourceGraph, configuration));
    }

    // =========================
    //  Links: listing
    // =========================

    public MatchLinkPageDto listLinks(String dataSourceShortNameA, String dataSourceShortNameB, List<MatchStatus> statuses, String typeGroupId,
                                      Double minimumScore, String searchText, boolean includeSuperseded, boolean includeOrphaned,
                                      int offset, int limit) {
        String projectName = requireOpenProjectName();
        SourcePair sourcePair = dataSourceShortNameA != null || dataSourceShortNameB != null ? sourcePairOf(dataSourceShortNameA, dataSourceShortNameB) : null;
        MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
        MatchClusters clusters = buildClusters(matchingFile);
        String foldedSearchText = searchText == null || searchText.isBlank() ? null : TextNormalizer.fold(searchText.trim());
        List<MatchLinkDto> linkDtos = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            MatchLinkDtoFactory matchLinkDtoFactory = new MatchLinkDtoFactory(clusters, new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors())),
                    clusters.conflictsIn(matchingFile.links), matchingFile.links, typeGroupResolverOrNull());
            for (MatchLink link : matchingFile.links) {
                if (sourcePair != null && !MatchingFileStore.sourcePairOf(link).equals(sourcePair)) continue;
                if (statuses != null && !statuses.isEmpty() && !statuses.contains(link.status)) continue;
                if (typeGroupId != null && !typeGroupId.isBlank() && !typeGroupId.equals(link.typeGroupId)) continue;
                if (minimumScore != null && link.status == MatchStatus.PROPOSED && (link.score == null || link.score < minimumScore)) continue;
                if (foldedSearchText != null && !linkMatchesSearchText(link, foldedSearchText)) continue;
                MatchLinkDto linkDto = matchLinkDtoFactory.toMatchLinkDto(link);
                if (!includeSuperseded && linkDto.isSuperseded) continue;
                if (!includeOrphaned && (linkDto.isOrphanA || linkDto.isOrphanB)) continue;
                linkDtos.add(linkDto);
            }
        }
        linkDtos.sort(Comparator
                .comparing((MatchLinkDto linkDto) -> linkDto.score == null ? -1.0 : linkDto.score, Comparator.reverseOrder())
                .thenComparing(linkDto -> linkDto.entityA.label == null ? linkDto.entityA.iri : linkDto.entityA.label)
                .thenComparing(linkDto -> linkDto.entityB.iri));
        MatchLinkPageDto linkPage = new MatchLinkPageDto();
        linkPage.totalCount = linkDtos.size();
        int pageStart = Math.max(0, Math.min(offset, linkDtos.size()));
        int pageEnd = Math.min(linkDtos.size(), pageStart + Math.max(1, limit));
        linkPage.links = new ArrayList<>(linkDtos.subList(pageStart, pageEnd));
        return linkPage;
    }

    private static boolean linkMatchesSearchText(MatchLink link, String foldedSearchText) {
        for (String searchedText : new String[]{link.entityA.label, link.entityB.label, link.entityA.iri, link.entityB.iri}) {
            if (searchedText != null && TextNormalizer.fold(searchedText).contains(foldedSearchText)) return true;
        }
        return false;
    }

    // =========================
    //  Links: changes
    // =========================

    /** A change applied to the loaded file; returns the links it changed. */
    @FunctionalInterface
    private interface LinkChange {
        List<MatchLink> apply(MatchingFile file, MatchClusters clusters, List<String> warnings);
    }

    public LinkChangeResultDto applyLinkAction(String linkId, LinkAction linkAction, String note, boolean isDryRun) {
        if (linkAction == null) throw new BadRequestException("Missing action.");
        return applyLinkChange(isDryRun, (file, clusters, warnings) -> {
            MatchLink link = MatchingFileStore.findLinkById(file, linkId).orElseThrow(() -> new NotFoundException("Link not found: " + linkId));
            if (note != null) link.note = note.isBlank() ? null : note;
            List<MatchLink> changedLinks = applyActionToLink(file, clusters, link, linkAction);
            return changedLinks;
        });
    }

    public LinkChangeResultDto applyLinkActionToLinks(List<String> linkIds, LinkAction linkAction, boolean isDryRun) {
        if (linkAction == null) throw new BadRequestException("Missing action.");
        if (linkIds == null || linkIds.isEmpty()) throw new BadRequestException("No link selected.");
        return applyLinkChange(isDryRun, (file, clusters, warnings) -> {
            List<MatchLink> changedLinks = new ArrayList<>();
            MatchClusters currentClusters = clusters;
            for (String linkId : linkIds) {
                Optional<MatchLink> link = MatchingFileStore.findLinkById(file, linkId);
                if (link.isEmpty()) {
                    warnings.add("Link not found: " + linkId);
                    continue;
                }
                try {
                    changedLinks.addAll(applyActionToLink(file, currentClusters, link.get(), linkAction));
                    currentClusters = buildClusters(file);
                } catch (ConflictException conflict) {
                    warnings.add(describeLink(link.get()) + ": " + conflict.getMessage());
                }
            }
            return changedLinks;
        });
    }

    public LinkChangeResultDto updateLinkNote(String linkId, String note) {
        return applyLinkChange(false, (file, clusters, warnings) -> {
            MatchLink link = MatchingFileStore.findLinkById(file, linkId).orElseThrow(() -> new NotFoundException("Link not found: " + linkId));
            link.note = note == null || note.isBlank() ? null : note;
            return List.of(link);
        });
    }

    private List<MatchLink> applyActionToLink(MatchingFile matchingFile, MatchClusters clusters, MatchLink link, LinkAction linkAction) {
        String now = Instant.now().toString();
        if (link.status == MatchStatus.INFERRED) {
            throw new ConflictException("This link is inferred from other links (" + describeInferencePathOf(matchingFile, clusters, link)
                    + "); undo one of them instead.");
        }
        switch (linkAction) {
            case ACCEPT -> {
                if (link.status.isConfirmed()) return List.of();
                List<String> violations = clusters.invariantViolationsOfLinking(EntityNode.of(link.entityA), EntityNode.of(link.entityB), matchingFile.links, link.id);
                if (!violations.isEmpty()) throw new ConflictException(String.join(" ", violations));
                link.status = link.origin == LinkOrigin.USER ? MatchStatus.MANUAL : MatchStatus.ACCEPTED;
                link.decidedAt = now;
                return List.of(link);
            }
            case REJECT -> {
                if (link.status == MatchStatus.REJECTED) return List.of();
                MatchStatus statusBefore = link.status;
                link.status = MatchStatus.REJECTED;
                if (statusBefore.isConfirmed()) {
                    MatchClusters clustersAfterRejection = buildClusters(matchingFile);
                    if (clustersAfterRejection.areInSameCluster(EntityNode.of(link.entityA), EntityNode.of(link.entityB))) {
                        link.status = statusBefore;
                        throw new ConflictException("These entities would remain linked through "
                                + describePath(matchingFile, clustersAfterRejection.shortestPath(EntityNode.of(link.entityA), EntityNode.of(link.entityB)))
                                + "; undo one of those links first.");
                    }
                    matchingFile.confirmedLinksRevokedAt = now;
                }
                link.decidedAt = now;
                return List.of(link);
            }
            case UNDO -> {
                if (link.status == MatchStatus.PROPOSED) throw new ConflictException("This proposal has not been reviewed: nothing to undo.");
                if (link.status.isConfirmed()) matchingFile.confirmedLinksRevokedAt = now;
                if (link.origin == LinkOrigin.USER) {
                    matchingFile.links.remove(link);
                } else {
                    link.status = MatchStatus.PROPOSED;
                    link.origin = LinkOrigin.ALGORITHM;
                    link.decidedAt = null;
                }
                return List.of(link);
            }
        }
        return List.of();
    }

    public LinkChangeResultDto createManualLink(CreateManualMatchRequest request, boolean isDryRun) {
        if (request == null || request.entityA == null || request.entityB == null
                || request.entityA.iri == null || request.entityB.iri == null) {
            throw new BadRequestException("Two entities (data source and IRI) are required.");
        }
        Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors());
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (EntityNodeDto requestedNode : List.of(request.entityA, request.entityB)) {
                IRI dataSourceGraph = graphIriByDataSourceShortName.get(requestedNode.dataSourceShortName);
                if (dataSourceGraph == null) throw new BadRequestException("Unknown data source: " + requestedNode.dataSourceShortName);
                if (!connection.hasStatement(VALUE_FACTORY.createIRI(requestedNode.iri), null, null, false, dataSourceGraph)) {
                    throw new BadRequestException(requestedNode.iri + " has no statement in the data source " + requestedNode.dataSourceShortName + ".");
                }
            }
        }
        if (request.entityA.dataSourceShortName.equals(request.entityB.dataSourceShortName)) {
            throw new BadRequestException("A link joins entities of two different data sources.");
        }
        PairComparisonDto comparison = null;
        try {
            comparison = comparePair(request.entityA.dataSourceShortName, request.entityA.iri, request.entityB.dataSourceShortName, request.entityB.iri);
        } catch (InvalidMatchingConfigurationException invalidConfiguration) {
            // no score without a usable configuration; the link can still be made
        }
        PairComparisonDto scoredComparison = comparison;
        return applyLinkChange(isDryRun, (file, clusters, warnings) -> {
            EntityNode nodeA = new EntityNode(request.entityA.dataSourceShortName, request.entityA.iri);
            EntityNode nodeB = new EntityNode(request.entityB.dataSourceShortName, request.entityB.iri);
            Optional<MatchLink> existingLink = MatchingFileStore.findLinkByNodes(file, nodeA, nodeB);
            String now = Instant.now().toString();
            if (existingLink.isPresent()) {
                MatchLink link = existingLink.get();
                if (request.note != null && !request.note.isBlank()) link.note = request.note;
                switch (link.status) {
                    case ACCEPTED, MANUAL -> throw new ConflictException("These entities are already linked.");
                    case INFERRED -> throw new ConflictException("These entities are already linked by inference ("
                            + describeInferencePathOf(file, clusters, link) + ").");
                    case PROPOSED -> {
                        return applyActionToLink(file, clusters, link, LinkAction.ACCEPT);
                    }
                    case REJECTED -> {
                        List<String> violations = clusters.invariantViolationsOfLinking(nodeA, nodeB, file.links, link.id);
                        if (!violations.isEmpty()) throw new ConflictException(String.join(" ", violations));
                        link.status = MatchStatus.MANUAL;
                        link.origin = LinkOrigin.USER;
                        link.decidedAt = now;
                        return List.of(link);
                    }
                }
            }
            List<String> violations = clusters.invariantViolationsOfLinking(nodeA, nodeB, file.links, null);
            if (!violations.isEmpty()) throw new ConflictException(String.join(" ", violations));
            MatchLink link = new MatchLink();
            link.id = UUID.randomUUID().toString();
            link.entityA = scoredComparison != null ? scoredComparison.entityA.node : new EntityNodeDto(request.entityA.dataSourceShortName, request.entityA.iri);
            link.entityB = scoredComparison != null ? scoredComparison.entityB.node : new EntityNodeDto(request.entityB.dataSourceShortName, request.entityB.iri);
            link.status = MatchStatus.MANUAL;
            link.origin = LinkOrigin.USER;
            if (scoredComparison != null) {
                link.typeGroupId = scoredComparison.typeGroupId;
                link.typeGroupLabel = scoredComparison.typeGroupLabel;
                link.score = scoredComparison.score;
                link.comparedWeight = scoredComparison.comparedWeight;
                link.evidence = scoredComparison.evidence;
            }
            link.decidedAt = now;
            link.note = request.note == null || request.note.isBlank() ? null : request.note;
            MatchingFileStore.putNodesInSourcePairOrder(link);
            file.links.add(link);
            return List.of(link);
        });
    }

    public LinkChangeResultDto removeOrphanedLinks(String sourcePairKey, String dataSourceShortName, boolean isDryRun) {
        SourcePair sourcePair = sourcePairKey == null || sourcePairKey.isBlank() ? null : SourcePair.fromSourcePairKey(sourcePairKey);
        return applyLinkChange(isDryRun, (file, clusters, warnings) -> {
            List<MatchLink> removedLinks = new ArrayList<>();
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                OrphanDetector orphanDetector = new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors()));
                Iterator<MatchLink> linkIterator = file.links.iterator();
                while (linkIterator.hasNext()) {
                    MatchLink link = linkIterator.next();
                    if (link.status == MatchStatus.INFERRED) continue;      // the reconciliation handles them
                    if (sourcePair != null && !MatchingFileStore.sourcePairOf(link).equals(sourcePair)) continue;
                    if (dataSourceShortName != null && !dataSourceShortName.isBlank()
                            && !dataSourceShortName.equals(link.entityA.dataSourceShortName) && !dataSourceShortName.equals(link.entityB.dataSourceShortName)) continue;
                    if (orphanDetector.isOrphan(EntityNode.of(link.entityA)) || orphanDetector.isOrphan(EntityNode.of(link.entityB))) {
                        linkIterator.remove();
                        removedLinks.add(link);
                        if (link.status.isConfirmed()) file.confirmedLinksRevokedAt = Instant.now().toString();
                    }
                }
            }
            return removedLinks;
        });
    }

    private LinkChangeResultDto applyLinkChange(boolean isDryRun, LinkChange linkChange) {
        matchingFileLock.lock();
        try {
            String projectName = requireOpenProjectName();
            MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
            Map<String, Set<String>> dataSourceShortNamesByIdenticalIri = identicalIriFinder.dataSourceShortNamesByIdenticalIri();
            List<String> warnings = new ArrayList<>();
            List<MatchLink> changedLinks = linkChange.apply(matchingFile, MatchClusters.build(matchingFile.links, dataSourceShortNamesByIdenticalIri), warnings);

            MatchClusters clustersAfterChange = MatchClusters.build(matchingFile.links, dataSourceShortNamesByIdenticalIri);
            MatchReconciler.ReconciliationResult reconciliation = MatchReconciler.reconcile(matchingFile, clustersAfterChange);
            fillMissingNodeSnapshots(reconciliation.inferredLinksAddedOrPromoted());

            LinkChangeResultDto linkChangeResult = new LinkChangeResultDto();
            linkChangeResult.warnings = warnings;
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                List<ConflictDto> conflicts = clustersAfterChange.conflictsIn(matchingFile.links);
                MatchLinkDtoFactory matchLinkDtoFactory = new MatchLinkDtoFactory(clustersAfterChange, new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors())),
                        conflicts, matchingFile.links, typeGroupResolverOrNull());
                for (MatchLink link : changedLinks) linkChangeResult.links.add(matchLinkDtoFactory.toMatchLinkDto(link));
                for (MatchLink link : reconciliation.inferredLinksAddedOrPromoted()) linkChangeResult.inferredAdded.add(matchLinkDtoFactory.toMatchLinkDto(link));
                for (MatchLink link : reconciliation.inferredLinksRemoved()) linkChangeResult.inferredRemoved.add(matchLinkDtoFactory.toMatchLinkDto(link));
                for (MatchLinkDto linkDto : linkChangeResult.links) {
                    if (linkDto.hasTypeMismatch) warnings.add(describeLink(linkDto) + ": the two entities share no type group.");
                }
                if (!conflicts.isEmpty()) warnings.add(conflicts.size() + " conflict(s) between the links remain.");
            }
            if (!isDryRun) {
                matchingFileStore.writeMatchingFile(projectName, matchingFile);
                sameAsGraphWriter.rewriteSameAsGraph(clustersAfterChange);
            }
            linkChangeResult.wasApplied = !isDryRun;
            return linkChangeResult;
        } finally {
            matchingFileLock.unlock();
        }
    }

    private void fillMissingNodeSnapshots(List<MatchLink> links) {
        if (links.isEmpty()) return;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors());
            RdfLinkedValueLookup linkedValueLookup = new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values());
            for (MatchLink link : links) {
                for (EntityNodeDto nodeSnapshot : List.of(link.entityA, link.entityB)) {
                    if (nodeSnapshot.label == null) nodeSnapshot.label = linkedValueLookup.textOf(nodeSnapshot.iri).orElse(null);
                    if ((nodeSnapshot.typeIris == null || nodeSnapshot.typeIris.isEmpty()) && graphIriByDataSourceShortName.containsKey(nodeSnapshot.dataSourceShortName)) {
                        nodeSnapshot.typeIris = new ArrayList<>();
                        try (RepositoryResult<Statement> typeStatements = connection.getStatements(VALUE_FACTORY.createIRI(nodeSnapshot.iri),
                                org.eclipse.rdf4j.model.vocabulary.RDF.TYPE, null, false, graphIriByDataSourceShortName.get(nodeSnapshot.dataSourceShortName))) {
                            for (Statement typeStatement : typeStatements) nodeSnapshot.typeIris.add(typeStatement.getObject().stringValue());
                        }
                    }
                }
            }
        }
    }

    // =========================
    //  Comparison, search, clusters
    // =========================

    public PairComparisonDto comparePair(String dataSourceShortNameA, String iriA, String dataSourceShortNameB, String iriB) {
        String projectName = requireOpenProjectName();
        if (iriA == null || iriB == null) throw new BadRequestException("Two IRIs are required.");
        List<DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptors = dataSourceDescriptorReader.listDataSourceDescriptors();
        Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptors);
        if (!graphIriByDataSourceShortName.containsKey(dataSourceShortNameA)) throw new NotFoundException("Unknown data source: " + dataSourceShortNameA);
        if (!graphIriByDataSourceShortName.containsKey(dataSourceShortNameB)) throw new NotFoundException("Unknown data source: " + dataSourceShortNameB);

        CompiledMatchingConfiguration configuration = configurationService.compiledCurrentConfiguration();
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>(MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX);
        namespaceByPrefix.putAll(configuration.configurationDto().prefixes);
        MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
        MatchClusters clusters = buildClusters(matchingFile);
        PairComparisonDto comparison = new PairComparisonDto();

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            RdfLinkedValueLookup linkedValueLookup = new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values());
            EntityProfile profileA = EntityProfileLoader.loadProfile(connection, dataSourceShortNameA, graphIriByDataSourceShortName.get(dataSourceShortNameA), iriA, configuration);
            EntityProfile profileB = EntityProfileLoader.loadProfile(connection, dataSourceShortNameB, graphIriByDataSourceShortName.get(dataSourceShortNameB), iriB, configuration);
            if (profileA == null) throw new NotFoundException(iriA + " has no statement in " + dataSourceShortNameA + ".");
            if (profileB == null) throw new NotFoundException(iriB + " has no statement in " + dataSourceShortNameB + ".");
            comparison.entityA = toEntitySideDto(connection, profileA, graphIriByDataSourceShortName.get(dataSourceShortNameA), namespaceByPrefix, linkedValueLookup);
            comparison.entityB = toEntitySideDto(connection, profileB, graphIriByDataSourceShortName.get(dataSourceShortNameB), namespaceByPrefix, linkedValueLookup);

            if (!dataSourceShortNameA.equals(dataSourceShortNameB)) {
                ValueResolver valueResolver = new ValueResolver(linkedValueLookup);
                MatchingEngine matchingEngine = new MatchingEngine(configuration, ontologyService::typeIriAndSubtypeIris, valueResolver);
                Optional<TypeGroup> comparisonTypeGroup = matchingEngine.typeGroupResolver().comparisonTypeGroupOf(profileA.typeIris(), profileB.typeIris());
                if (comparisonTypeGroup.isPresent()) {
                    boolean isAFirstOfSourcePair = dataSourceShortNameA.compareTo(dataSourceShortNameB) < 0;
                    EntityProfile profileOfSourceA = isAFirstOfSourcePair ? profileA : profileB, profileOfSourceB = isAFirstOfSourcePair ? profileB : profileA;
                    PairScore pairScore = matchingEngine.newPairScorer(clusters).scorePair(
                            new fr.cnrs.lacito.fieldarchive.services.matching.candidate.CandidatePair(profileOfSourceA, profileOfSourceB, comparisonTypeGroup.get()));
                    comparison.typeGroupId = comparisonTypeGroup.get().id();
                    comparison.typeGroupLabel = comparisonTypeGroup.get().label();
                    comparison.score = pairScore.score();
                    comparison.comparedWeight = pairScore.comparedWeight();
                    comparison.outcome = PairComparisonOutcome.valueOf(pairScore.outcome().name());
                    comparison.isProposable = pairScore.isProposable();
                    comparison.evidence = new ArrayList<>(pairScore.evidence());
                    if (!isAFirstOfSourcePair) {                              // evidence values in the order A, B of the request
                        for (ConceptEvidenceDto conceptEvidence : comparison.evidence) {
                            String swappedValue = conceptEvidence.valueA;
                            conceptEvidence.valueA = conceptEvidence.valueB;
                            conceptEvidence.valueB = swappedValue;
                        }
                    }
                    for (MatchingConcept concept : comparisonTypeGroup.get().concepts()) {
                        List<String> predicateIrisWithValueInA = concept.predicateIris().stream().filter(predicateIri -> !profileA.valuesOf(predicateIri).isEmpty()).toList();
                        List<String> predicateIrisWithValueInB = concept.predicateIris().stream().filter(predicateIri -> !profileB.valuesOf(predicateIri).isEmpty()).toList();
                        if (!predicateIrisWithValueInA.isEmpty() || !predicateIrisWithValueInB.isEmpty()) comparison.predicateIrisOfAAndBByConcept.put(concept.conceptName(), List.of(predicateIrisWithValueInA, predicateIrisWithValueInB));
                    }
                } else {
                    comparison.outcome = PairComparisonOutcome.NO_SHARED_GROUP;
                }
            }
        }

        EntityNode nodeA = new EntityNode(dataSourceShortNameA, iriA), nodeB = new EntityNode(dataSourceShortNameB, iriB);
        if (dataSourceShortNameA.equals(dataSourceShortNameB)) {
            comparison.blockingReasons.add("Both entities belong to the data source \"" + dataSourceShortNameA + "\".");
        } else {
            Optional<MatchLink> existingLink = MatchingFileStore.findLinkByNodes(matchingFile, nodeA, nodeB);
            existingLink.ifPresent(link -> comparison.existingLink = new MatchLinkDtoFactory(clusters, null, List.of(), matchingFile.links, null).toMatchLinkDto(link));
            if (existingLink.isPresent() && (existingLink.get().status.isConfirmed() || existingLink.get().status == MatchStatus.INFERRED)) {
                comparison.blockingReasons.add("These entities are already linked (" + existingLink.get().status.name().toLowerCase() + ").");
            } else {
                comparison.blockingReasons.addAll(clusters.invariantViolationsOfLinking(nodeA, nodeB, matchingFile.links, existingLink.map(link -> link.id).orElse(null)));
            }
        }
        return comparison;
    }

    private static EntitySideDto toEntitySideDto(RepositoryConnection connection, EntityProfile profile, IRI dataSourceGraph, Map<String, String> namespaceByPrefix,
                                      RdfLinkedValueLookup linkedValueLookup) {
        EntitySideDto entitySide = new EntitySideDto();
        entitySide.node = profile.toNodeSnapshot();
        Map<String, PropertyValuesDto> propertyValuesByPredicateIri = new LinkedHashMap<>();
        try (RepositoryResult<Statement> statements = connection.getStatements(VALUE_FACTORY.createIRI(profile.iri()), null, null, false, dataSourceGraph)) {
            for (Statement statement : statements) {
                String predicateIri = statement.getPredicate().stringValue();
                PropertyValuesDto propertyValues = propertyValuesByPredicateIri.computeIfAbsent(predicateIri, absentPredicateIri -> {
                    PropertyValuesDto newPropertyValues = new PropertyValuesDto();
                    newPropertyValues.predicateIri = absentPredicateIri;
                    newPropertyValues.curie = MatchingConfigurationWriter.compactToCurie(absentPredicateIri, namespaceByPrefix);
                    return newPropertyValues;
                });
                propertyValues.values.add(displayTextOf(statement.getObject(), namespaceByPrefix, linkedValueLookup));
            }
        }
        entitySide.propertyValues = new ArrayList<>(propertyValuesByPredicateIri.values());
        return entitySide;
    }

    private static String displayTextOf(Value value, Map<String, String> namespaceByPrefix, RdfLinkedValueLookup linkedValueLookup) {
        if (value instanceof Literal literal) return literal.getLabel();
        if (value instanceof IRI iri) {
            String compactIri = MatchingConfigurationWriter.compactToCurie(iri.stringValue(), namespaceByPrefix);
            return linkedValueLookup.textOf(iri.stringValue()).map(linkedText -> linkedText + " <" + compactIri + ">").orElse(compactIri);
        }
        return value.stringValue();
    }

    public List<MatchableEntityDto> searchMatchableEntities(String dataSourceShortName, String searchText, String typeGroupId, String unmatchedWithDataSourceShortName,
                                                   int limit) {
        matchingFileLock.lock();
        try {
            String projectName = requireOpenProjectName();
            CompiledMatchingConfiguration configuration = configurationService.compiledCurrentConfiguration();
            Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors());
            if (!graphIriByDataSourceShortName.containsKey(dataSourceShortName)) throw new NotFoundException("Unknown data source: " + dataSourceShortName);
            Map<String, String> namespaceByPrefix = new LinkedHashMap<>(MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX);
            namespaceByPrefix.putAll(configuration.configurationDto().prefixes);
            MatchClusters clusters = buildClusters(matchingFileStore.readMatchingFile(projectName));
            TypeGroupResolver typeGroupResolver = new TypeGroupResolver(configuration, ontologyService::typeIriAndSubtypeIris);
            Optional<TypeGroup> typeGroup = typeGroupId == null || typeGroupId.isBlank() ? Optional.empty() : configuration.typeGroup(typeGroupId);
            String foldedSearchText = searchText == null || searchText.isBlank() ? null : TextNormalizer.fold(searchText.trim());
            List<MatchableEntityDto> matchableEntities = new ArrayList<>();
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                for (EntityProfile profile : entityProfilesOf(connection, dataSourceShortName, graphIriByDataSourceShortName, configuration).allProfiles()) {
                    if (typeGroup.isPresent() && !typeGroupResolver.typeGroupsOf(profile.typeIris()).contains(typeGroup.get())) continue;
                    if (foldedSearchText != null && !TextNormalizer.fold(profile.nameOrIri()).contains(foldedSearchText)
                            && !TextNormalizer.fold(profile.iri()).contains(foldedSearchText)) continue;
                    if (unmatchedWithDataSourceShortName != null && !unmatchedWithDataSourceShortName.isBlank()
                            && clusters.nodeOfSameClusterIn(profile.node(), unmatchedWithDataSourceShortName).isPresent()) continue;
                    MatchableEntityDto matchableEntity = new MatchableEntityDto();
                    matchableEntity.node = profile.toNodeSnapshot();
                    for (String typeIri : profile.typeIris()) matchableEntity.typeCuries.add(MatchingConfigurationWriter.compactToCurie(typeIri, namespaceByPrefix));
                    for (EntityNode clusterNode : clusters.clusterOf(profile.node())) {
                        if (!clusterNode.equals(profile.node())) matchableEntity.matchedWith.add(clusterNode.toDto());
                    }
                    matchableEntities.add(matchableEntity);
                }
            }
            matchableEntities.sort(Comparator.comparing((MatchableEntityDto matchableEntity) -> matchableEntity.node.label == null ? "￿" : TextNormalizer.fold(matchableEntity.node.label))
                    .thenComparing(matchableEntity -> matchableEntity.node.iri));
            return matchableEntities.size() > limit ? new ArrayList<>(matchableEntities.subList(0, limit)) : matchableEntities;
        } finally {
            matchingFileLock.unlock();
        }
    }

    public List<MatchClusterDto> getClusters(int minimumClusterSize) {
        String projectName = requireOpenProjectName();
        MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
        MatchClusters clusters = buildClusters(matchingFile);
        List<ConflictDto> conflicts = clusters.conflictsIn(matchingFile.links);
        Map<EntityNode, EntityNodeDto> nodeSnapshotByNode = nodeSnapshotByNodeOf(matchingFile);
        List<MatchClusterDto> clusterDtos = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            MatchLinkDtoFactory matchLinkDtoFactory = new MatchLinkDtoFactory(clusters, new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors())), conflicts,
                    matchingFile.links, null);
            for (Set<EntityNode> cluster : clusters.clustersOfMinimumSize(Math.max(2, minimumClusterSize))) {
                MatchClusterDto clusterDto = new MatchClusterDto();
                List<EntityNode> sortedNodes = new ArrayList<>(cluster);
                sortedNodes.sort(Comparator.comparing(EntityNode::dataSourceShortName).thenComparing(EntityNode::iri));
                clusterDto.id = sortedNodes.get(0).toString();
                for (EntityNode node : sortedNodes) clusterDto.nodes.add(nodeSnapshotByNode.getOrDefault(node, node.toDto()));
                for (MatchLink link : matchingFile.links) {
                    if (cluster.contains(EntityNode.of(link.entityA)) && cluster.contains(EntityNode.of(link.entityB))) {
                        MatchLinkDto linkDto = matchLinkDtoFactory.toMatchLinkDto(link);
                        clusterDto.links.add(linkDto);
                        clusterDto.hasConflict |= linkDto.isInConflict;
                    }
                }
                clusterDtos.add(clusterDto);
            }
        }
        clusterDtos.sort(Comparator.comparing((MatchClusterDto clusterDto) -> !clusterDto.hasConflict).thenComparing(clusterDto -> -clusterDto.nodes.size()));
        return clusterDtos;
    }

    // =========================
    //  Read-time flags
    // =========================

    /** Computes the derived flags of links against one snapshot of the clusters. */
    private final class MatchLinkDtoFactory {
        private final MatchClusters clusters;
        private final OrphanDetector orphanDetector;
        private final Set<String> conflictLinkIds = new HashSet<>();
        private final List<MatchLink> rejectedLinks;
        private final Map<String, MatchLink> linkById = new HashMap<>();
        private final Map<EntityNode, EntityNodeDto> nodeSnapshotByNode;
        private final TypeGroupResolver typeGroupResolver;

        MatchLinkDtoFactory(MatchClusters clusters, OrphanDetector orphanDetector, List<ConflictDto> conflicts, List<MatchLink> links,
                  TypeGroupResolver typeGroupResolver) {
            this.clusters = clusters;
            this.orphanDetector = orphanDetector;
            this.typeGroupResolver = typeGroupResolver;
            for (ConflictDto conflict : conflicts) conflictLinkIds.addAll(conflict.linkIds);
            this.rejectedLinks = links.stream().filter(link -> link.status == MatchStatus.REJECTED).toList();
            for (MatchLink link : links) linkById.put(link.id, link);
            MatchingFile matchingFile = new MatchingFile();
            matchingFile.links = links;
            this.nodeSnapshotByNode = nodeSnapshotByNodeOf(matchingFile);
        }

        MatchLinkDto toMatchLinkDto(MatchLink link) {
            MatchLinkDto linkDto = MatchLinkDto.copyOf(link);
            EntityNode nodeA = EntityNode.of(link.entityA), nodeB = EntityNode.of(link.entityB);
            if (link.status == MatchStatus.PROPOSED) {
                linkDto.isSuperseded = clusters.nodeOfSameClusterIn(nodeA, nodeB.dataSourceShortName()).filter(clusterNode -> !clusterNode.equals(nodeB)).isPresent()
                        || clusters.nodeOfSameClusterIn(nodeB, nodeA.dataSourceShortName()).filter(clusterNode -> !clusterNode.equals(nodeA)).isPresent()
                        || (clusters.clusterOf(nodeA).size() > 1 || clusters.clusterOf(nodeB).size() > 1)
                        && !clusters.invariantViolationsOfLinking(nodeA, nodeB, rejectedLinks, null).isEmpty();
            }
            if (orphanDetector != null) {
                linkDto.isOrphanA = orphanDetector.isOrphan(nodeA);
                linkDto.isOrphanB = orphanDetector.isOrphan(nodeB);
            }
            if (typeGroupResolver != null && link.status.isConfirmed() && link.entityA.typeIris != null && link.entityB.typeIris != null
                    && !link.entityA.typeIris.isEmpty() && !link.entityB.typeIris.isEmpty()) {
                linkDto.hasTypeMismatch = typeGroupResolver.comparisonTypeGroupOf(new HashSet<>(link.entityA.typeIris), new HashSet<>(link.entityB.typeIris)).isEmpty();
            }
            linkDto.isInConflict = conflictLinkIds.contains(link.id);
            if (link.status == MatchStatus.INFERRED) {
                for (MatchClusters.PathStep pathStep : clusters.shortestPath(nodeA, nodeB)) {
                    MatchLinkDto.InferenceStepDto inferenceStep = new MatchLinkDto.InferenceStepDto();
                    inferenceStep.kind = pathStep.isIdenticalIriEdge() ? MatchLinkDto.InferenceStepKind.IDENTICAL : MatchLinkDto.InferenceStepKind.LINK;
                    if (!pathStep.isIdenticalIriEdge()) {
                        inferenceStep.linkId = pathStep.edgeId();
                        MatchLink linkOfStep = linkById.get(pathStep.edgeId());
                        inferenceStep.status = linkOfStep != null ? linkOfStep.status : null;
                    }
                    inferenceStep.from = nodeSnapshotByNode.getOrDefault(pathStep.fromNode(), pathStep.fromNode().toDto());
                    inferenceStep.to = nodeSnapshotByNode.getOrDefault(pathStep.toNode(), pathStep.toNode().toDto());
                    linkDto.inferenceSteps.add(inferenceStep);
                }
            }
            return linkDto;
        }
    }

    // =========================
    //  Helpers
    // =========================

    private String describeInferencePathOf(MatchingFile matchingFile, MatchClusters clusters, MatchLink link) {
        return describePath(matchingFile, clusters.shortestPath(EntityNode.of(link.entityA), EntityNode.of(link.entityB)));
    }

    private static String describePath(MatchingFile matchingFile, List<MatchClusters.PathStep> pathSteps) {
        Map<EntityNode, EntityNodeDto> nodeSnapshotByNode = nodeSnapshotByNodeOf(matchingFile);
        StringBuilder description = new StringBuilder();
        for (MatchClusters.PathStep pathStep : pathSteps) {
            if (description.length() == 0) description.append(nodeDisplayName(nodeSnapshotByNode, pathStep.fromNode()));
            description.append(pathStep.isIdenticalIriEdge() ? " = " : " ≡ ").append(nodeDisplayName(nodeSnapshotByNode, pathStep.toNode()));
        }
        return description.toString();
    }

    private static String nodeDisplayName(Map<EntityNode, EntityNodeDto> nodeSnapshotByNode, EntityNode node) {
        EntityNodeDto nodeSnapshot = nodeSnapshotByNode.get(node);
        return node.dataSourceShortName() + ":" + (nodeSnapshot != null && nodeSnapshot.label != null ? nodeSnapshot.label : node.iri());
    }

    private static String describeLink(MatchLink link) {
        return (link.entityA.label != null ? link.entityA.label : link.entityA.iri) + " / " + (link.entityB.label != null ? link.entityB.label : link.entityB.iri);
    }

    private static Map<EntityNode, EntityNodeDto> nodeSnapshotByNodeOf(MatchingFile matchingFile) {
        Map<EntityNode, EntityNodeDto> nodeSnapshotByNode = new HashMap<>();
        for (MatchLink link : matchingFile.links) {
            nodeSnapshotByNode.merge(EntityNode.of(link.entityA), link.entityA, (snapshotX, snapshotY) -> snapshotX.label != null ? snapshotX : snapshotY);
            nodeSnapshotByNode.merge(EntityNode.of(link.entityB), link.entityB, (snapshotX, snapshotY) -> snapshotX.label != null ? snapshotX : snapshotY);
        }
        return nodeSnapshotByNode;
    }

    private MatchClusters buildClusters(MatchingFile matchingFile) {
        return MatchClusters.build(matchingFile.links, identicalIriFinder.dataSourceShortNamesByIdenticalIri());
    }

    private TypeGroupResolver typeGroupResolverOrNull() {
        try {
            return new TypeGroupResolver(configurationService.compiledCurrentConfiguration(), ontologyService::typeIriAndSubtypeIris);
        } catch (RuntimeException invalidConfiguration) {
            return null;
        }
    }

    private SourcePair sourcePairOf(String dataSourceShortNameA, String dataSourceShortNameB) {
        if (dataSourceShortNameA == null || dataSourceShortNameB == null || dataSourceShortNameA.isBlank() || dataSourceShortNameB.isBlank()) {
            throw new BadRequestException("Two data sources are required.");
        }
        if (dataSourceShortNameA.equals(dataSourceShortNameB)) throw new BadRequestException("A data source is not matched against itself.");
        return SourcePair.of(dataSourceShortNameA, dataSourceShortNameB);
    }

    private static Map<String, IRI> graphIriByDataSourceShortNameOf(List<DataSourceDescriptorReader.DataSourceDescriptor> dataSourceDescriptors) {
        Map<String, IRI> graphIriByDataSourceShortName = new LinkedHashMap<>();
        for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptors) graphIriByDataSourceShortName.put(dataSourceDescriptor.shortName(), dataSourceDescriptor.graphIri());
        return graphIriByDataSourceShortName;
    }

    private static int countTypedEntities(RepositoryConnection connection, IRI dataSourceGraph) {
        String query = "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { GRAPH <" + dataSourceGraph.stringValue() + "> { ?s a ?t } FILTER(isIRI(?s)) }";
        try (TupleQueryResult queryResult = connection.prepareTupleQuery(query).evaluate()) {
            if (queryResult.hasNext()) {
                BindingSet bindingSet = queryResult.next();
                return bindingSet.getValue("n") instanceof Literal literal ? literal.intValue() : 0;
            }
        }
        return 0;
    }

    private static Instant parseInstant(String isoText) {
        if (isoText == null) return null;
        try {
            return Instant.parse(isoText);
        } catch (RuntimeException unparsable) {
            return null;
        }
    }

    private static String requireOpenProjectName() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        return ProjectContext.getOpenProjectName();
    }
}
