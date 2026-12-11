package fr.cnrs.lacito.fieldarchive.services.matching;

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
            String project = requireOpenProjectName();
            MatchingFile file = matchingFileStore.readMatchingFile(project);
            MatchClusters clusters = buildClusters(file);
            MatchReconciler.ReconciliationResult r = MatchReconciler.reconcile(file, clusters);
            if (r.isMatchingFileChanged()) matchingFileStore.writeMatchingFile(project, file);
            sameAsGraphWriter.rewriteSameAsGraph(clusters);
        } catch (RuntimeException e) {
            System.err.println("WARNING: could not synchronise the data matching links: " + e.getMessage());
        } finally {
            matchingFileLock.unlock();
        }
    }

    // =========================
    //  Overview
    // =========================

    public MatchingOverviewDto getMatchingOverview() {
        String project = requireOpenProjectName();
        MatchingOverviewDto out = new MatchingOverviewDto();
        List<DataSourceDescriptorReader.DataSourceDescriptor> sources = dataSourceDescriptorReader.listDataSourceDescriptors();
        Map<String, DataSourceDescriptorReader.DataSourceDescriptor> byName = new LinkedHashMap<>();
        sources.forEach(s -> byName.put(s.shortName(), s));

        String hash = null;
        try {
            out.configurationOrigin = configurationService.currentConfigurationOrigin();
            hash = configurationService.compiledCurrentConfiguration().configurationHash();
            out.configurationHash = hash;
        } catch (InvalidMatchingConfigurationException | BadRequestException e) {
            out.configurationError = e.getMessage();
        }

        MatchingFile file = matchingFileStore.readMatchingFile(project);
        out.matchingFileWarning = matchingFileStore.lastUnreadableFileWarning();
        MatchClusters clusters = buildClusters(file);
        List<ConflictDto> conflicts = clusters.conflictsIn(file.links);
        out.conflicts = conflicts;

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor s : sources) {
                DataSourceSummaryDto d = new DataSourceSummaryDto();
                d.shortName = s.shortName();
                d.displayName = s.displayName();
                d.kind = DataSourceKind.fromStoredValue(s.storedKind());
                d.entityCount = countTypedEntities(connection, s.graphIri());
                out.dataSources.add(d);
            }

            OrphanDetector orphans = new OrphanDetector(connection, graphIriByDataSourceShortNameOf(sources));
            MatchLinkDtoFactory flags = new MatchLinkDtoFactory(clusters, orphans, conflicts, file.links, null);
            Map<String, SourcePair> pairs = new TreeMap<>();
            List<String> names = new ArrayList<>(byName.keySet());
            for (int i = 0; i < names.size(); i++) {
                for (int j = i + 1; j < names.size(); j++) {
                    SourcePair p = SourcePair.of(names.get(i), names.get(j));
                    pairs.put(p.sourcePairKey(), p);
                }
            }
            for (MatchLink l : file.links) {                     // pairs of deleted sources still holding links
                SourcePair p = MatchingFileStore.sourcePairOf(l);
                pairs.putIfAbsent(p.sourcePairKey(), p);
            }
            Instant revoked = parseInstant(file.confirmedLinksRevokedAt);
            for (SourcePair p : pairs.values()) {
                SourcePairOverviewDto po = new SourcePairOverviewDto();
                po.sourcePairKey = p.sourcePairKey();
                po.dataSourceShortNameA = p.dataSourceShortNameA();
                po.dataSourceShortNameB = p.dataSourceShortNameB();
                for (MatchStatus st : MatchStatus.values()) po.linkCountByStatus.put(st.name(), 0);
                po.linkCountByStatus.put("toReview", 0);
                po.linkCountByStatus.put("superseded", 0);
                po.linkCountByStatus.put("orphaned", 0);
                for (MatchLink l : file.links) {
                    if (!MatchingFileStore.sourcePairOf(l).equals(p)) continue;
                    po.linkCountByStatus.merge(l.status.name(), 1, Integer::sum);
                    MatchLinkDto dto = flags.toDto(l);
                    if (dto.isOrphanA || dto.isOrphanB) po.linkCountByStatus.merge("orphaned", 1, Integer::sum);
                    if (l.status == MatchStatus.PROPOSED) {
                        po.linkCountByStatus.merge(dto.isSuperseded ? "superseded" : "toReview", 1, Integer::sum);
                    }
                }
                po.lastRun = file.runs.get(p.sourcePairKey());
                addStaleReasons(po, p, byName, hash, revoked);
                out.sourcePairs.add(po);
            }
        }
        return out;
    }

    private void addStaleReasons(SourcePairOverviewDto po, SourcePair p, Map<String, DataSourceDescriptorReader.DataSourceDescriptor> sources,
                              String hash, Instant revoked) {
        if (!sources.containsKey(p.dataSourceShortNameA()) || !sources.containsKey(p.dataSourceShortNameB())) return;  // deleted source: nothing to run
        if (po.lastRun == null) {
            po.staleReasons.add("neverRun");
        } else {
            Instant ran = parseInstant(po.lastRun.startedAt);
            for (String s : List.of(p.dataSourceShortNameA(), p.dataSourceShortNameB())) {
                Instant changed = sources.get(s).lastChangedAt();
                if (ran != null && changed != null && changed.isAfter(ran)) {
                    if (!po.staleReasons.contains("dataChanged")) po.staleReasons.add("dataChanged");
                }
            }
            if (hash != null && !hash.equals(po.lastRun.configurationHash)) po.staleReasons.add("configurationChanged");
            if (ran != null && revoked != null && revoked.isAfter(ran)) po.staleReasons.add("decisionsRevoked");
        }
        po.isStale = !po.staleReasons.isEmpty();
    }

    // =========================
    //  Runs
    // =========================

    public List<MatchingRunSummaryDto> runMatching(MatchingRunRequest request) {
        if (request == null) throw new BadRequestException("Missing request body.");
        matchingFileLock.lock();
        try {
            String project = requireOpenProjectName();
            CompiledMatchingConfiguration configuration = configurationService.compiledCurrentConfiguration();
            List<DataSourceDescriptorReader.DataSourceDescriptor> sources = dataSourceDescriptorReader.listDataSourceDescriptors();
            List<SourcePair> pairs = new ArrayList<>();
            if (Boolean.TRUE.equals(request.allSourcePairs)) {
                for (int i = 0; i < sources.size(); i++) {
                    for (int j = i + 1; j < sources.size(); j++) {
                        pairs.add(SourcePair.of(sources.get(i).shortName(), sources.get(j).shortName()));
                    }
                }
            } else {
                pairs.add(sourcePairOf(request.dataSourceShortNameA, request.dataSourceShortNameB));
            }
            List<MatchingRunSummaryDto> out = new ArrayList<>();
            for (SourcePair pair : pairs) out.add(runMatchingOnSourcePair(project, configuration, pair, sources));
            return out;
        } finally {
            matchingFileLock.unlock();
        }
    }

    private MatchingRunSummaryDto runMatchingOnSourcePair(String project, CompiledMatchingConfiguration configuration, SourcePair pair,
                                          List<DataSourceDescriptorReader.DataSourceDescriptor> sources) {
        long started = System.currentTimeMillis();
        String startedAt = Instant.now().toString();
        MatchingFile file = matchingFileStore.readMatchingFile(project);
        Map<String, Set<String>> identical = identicalIriFinder.dataSourceShortNamesByIdenticalIri();
        MatchClusters clusters = MatchClusters.build(file.links, identical);
        Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(sources);

        MatchingEngine.MatchingEngineResult result;
        EntityProfiles first, second;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueResolver values = new ValueResolver(new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values()));
            first = entityProfilesOf(connection, pair.dataSourceShortNameA(), graphIriByDataSourceShortName, configuration);
            second = entityProfilesOf(connection, pair.dataSourceShortNameB(), graphIriByDataSourceShortName, configuration);
            long identicalInPair = identical.values().stream()
                    .filter(s -> s.contains(pair.dataSourceShortNameA()) && s.contains(pair.dataSourceShortNameB())).count();
            result = new MatchingEngine(configuration, ontologyService::typeIriAndSubtypeIris, values)
                    .run(pair, first, second, file.links, clusters, (int) identicalInPair);
        }
        if (!project.equals(ProjectContext.getOpenProjectName())) {
            throw new ConflictException("The project was changed during the matching run; nothing was saved.");
        }

        // replace the proposals of this pair, keep every decided link
        file.links.removeIf(l -> l.status == MatchStatus.PROPOSED && MatchingFileStore.sourcePairOf(l).equals(pair));
        Set<String> existing = file.links.stream().map(MatchingFileStore::nodePairKey).collect(Collectors.toSet());
        String now = Instant.now().toString();
        for (PairScore s : result.proposals()) {
            MatchLink l = newLinkFromPairScore(s, MatchStatus.PROPOSED, LinkOrigin.ALGORITHM);
            l.proposedAt = now;
            if (existing.add(MatchingFileStore.nodePairKey(l))) file.links.add(l);
        }
        // refresh the snapshots of this pair's links
        for (MatchLink l : file.links) {
            if (!MatchingFileStore.sourcePairOf(l).equals(pair)) continue;
            refreshNodeSnapshot(l.entityA, l.entityA.dataSourceShortName.equals(pair.dataSourceShortNameA()) ? first : second);
            refreshNodeSnapshot(l.entityB, l.entityB.dataSourceShortName.equals(pair.dataSourceShortNameA()) ? first : second);
        }
        MatchingRunSummaryDto summary = result.summary();
        summary.startedAt = startedAt;
        summary.durationInMilliseconds = System.currentTimeMillis() - started;
        file.runs.put(pair.sourcePairKey(), summary);
        matchingFileStore.writeMatchingFile(project, file);
        return summary;
    }

    private static void refreshNodeSnapshot(EntityNodeDto node, EntityProfiles entityProfiles) {
        EntityProfile p = entityProfiles.profileOf(node.iri);
        if (p == null) return;
        node.label = p.name();
        node.types = new ArrayList<>(p.typeIris());
    }

    private MatchLink newLinkFromPairScore(PairScore s, MatchStatus status, LinkOrigin origin) {
        MatchLink l = new MatchLink();
        l.id = UUID.randomUUID().toString();
        l.entityA = snapshot(s.candidatePair().profileA());
        l.entityB = snapshot(s.candidatePair().profileB());
        l.status = status;
        l.origin = origin;
        l.typeGroupId = s.typeGroup().id();
        l.typeGroupLabel = s.typeGroup().label();
        l.score = s.score();
        l.comparedWeight = s.comparedWeight();
        l.evidence = new ArrayList<>(s.evidence());
        MatchingFileStore.putNodesInSourcePairOrder(l);
        return l;
    }

    private static EntityNodeDto snapshot(EntityProfile p) {
        EntityNodeDto n = new EntityNodeDto(p.node().dataSourceShortName(), p.iri());
        n.label = p.name();
        n.types = new ArrayList<>(p.typeIris());
        return n;
    }

    private EntityProfiles entityProfilesOf(RepositoryConnection connection, String dataSource, Map<String, IRI> graphIriByDataSourceShortName,
                                    CompiledMatchingConfiguration configuration) {
        String key = ProjectContext.getOpenProjectName() + "|" + configuration.configurationHash();
        if (!key.equals(entityProfilesCacheKey)) {
            entityProfilesByDataSourceShortName.clear();
            entityProfilesCacheKey = key;
        }
        IRI graph = graphIriByDataSourceShortName.get(dataSource);
        if (graph == null) throw new NotFoundException("Unknown data source: " + dataSource);
        return entityProfilesByDataSourceShortName.computeIfAbsent(dataSource,
                ds -> EntityProfileLoader.loadProfiles(connection, ds, graph, configuration));
    }

    // =========================
    //  Links: listing
    // =========================

    public MatchLinkPageDto listLinks(String dataSourceA, String dataSourceB, List<MatchStatus> statuses, String typeGroupId,
                                      Double minScore, String q, boolean includeSuperseded, boolean includeOrphaned,
                                      int offset, int limit) {
        String project = requireOpenProjectName();
        SourcePair pair = dataSourceA != null || dataSourceB != null ? sourcePairOf(dataSourceA, dataSourceB) : null;
        MatchingFile file = matchingFileStore.readMatchingFile(project);
        MatchClusters clusters = buildClusters(file);
        String needle = q == null || q.isBlank() ? null : TextNormalizer.fold(q.trim());
        List<MatchLinkDto> items = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            MatchLinkDtoFactory flags = new MatchLinkDtoFactory(clusters, new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors())),
                    clusters.conflictsIn(file.links), file.links, typeGroupResolverOrNull());
            for (MatchLink l : file.links) {
                if (pair != null && !MatchingFileStore.sourcePairOf(l).equals(pair)) continue;
                if (statuses != null && !statuses.isEmpty() && !statuses.contains(l.status)) continue;
                if (typeGroupId != null && !typeGroupId.isBlank() && !typeGroupId.equals(l.typeGroupId)) continue;
                if (minScore != null && l.status == MatchStatus.PROPOSED && (l.score == null || l.score < minScore)) continue;
                if (needle != null && !linkMatchesSearchText(l, needle)) continue;
                MatchLinkDto dto = flags.toDto(l);
                if (!includeSuperseded && dto.isSuperseded) continue;
                if (!includeOrphaned && (dto.isOrphanA || dto.isOrphanB)) continue;
                items.add(dto);
            }
        }
        items.sort(Comparator
                .comparing((MatchLinkDto d) -> d.score == null ? -1.0 : d.score, Comparator.reverseOrder())
                .thenComparing(d -> d.entityA.label == null ? d.entityA.iri : d.entityA.label)
                .thenComparing(d -> d.entityB.iri));
        MatchLinkPageDto page = new MatchLinkPageDto();
        page.totalCount = items.size();
        int from = Math.max(0, Math.min(offset, items.size()));
        int to = Math.min(items.size(), from + Math.max(1, limit));
        page.links = new ArrayList<>(items.subList(from, to));
        return page;
    }

    private static boolean linkMatchesSearchText(MatchLink l, String needle) {
        for (String s : new String[]{l.entityA.label, l.entityB.label, l.entityA.iri, l.entityB.iri}) {
            if (s != null && TextNormalizer.fold(s).contains(needle)) return true;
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

    public LinkChangeResultDto applyLinkAction(String linkId, LinkAction action, String note, boolean dryRun) {
        if (action == null) throw new BadRequestException("Missing action.");
        return applyLinkChange(dryRun, (file, clusters, warnings) -> {
            MatchLink l = MatchingFileStore.findLinkById(file, linkId).orElseThrow(() -> new NotFoundException("Link not found: " + linkId));
            if (note != null) l.note = note.isBlank() ? null : note;
            List<MatchLink> changed = applyActionToLink(file, clusters, l, action);
            return changed;
        });
    }

    public LinkChangeResultDto applyLinkActionToLinks(List<String> linkIds, LinkAction action, boolean dryRun) {
        if (action == null) throw new BadRequestException("Missing action.");
        if (linkIds == null || linkIds.isEmpty()) throw new BadRequestException("No link selected.");
        return applyLinkChange(dryRun, (file, clusters, warnings) -> {
            List<MatchLink> changed = new ArrayList<>();
            MatchClusters current = clusters;
            for (String id : linkIds) {
                Optional<MatchLink> l = MatchingFileStore.findLinkById(file, id);
                if (l.isEmpty()) {
                    warnings.add("Link not found: " + id);
                    continue;
                }
                try {
                    changed.addAll(applyActionToLink(file, current, l.get(), action));
                    current = buildClusters(file);
                } catch (ConflictException e) {
                    warnings.add(describeLink(l.get()) + ": " + e.getMessage());
                }
            }
            return changed;
        });
    }

    public LinkChangeResultDto updateLinkNote(String linkId, String note) {
        return applyLinkChange(false, (file, clusters, warnings) -> {
            MatchLink l = MatchingFileStore.findLinkById(file, linkId).orElseThrow(() -> new NotFoundException("Link not found: " + linkId));
            l.note = note == null || note.isBlank() ? null : note;
            return List.of(l);
        });
    }

    private List<MatchLink> applyActionToLink(MatchingFile file, MatchClusters clusters, MatchLink l, LinkAction action) {
        String now = Instant.now().toString();
        if (l.status == MatchStatus.INFERRED) {
            throw new ConflictException("This link is inferred from other links (" + describeInferencePathOf(file, clusters, l)
                    + "); undo one of them instead.");
        }
        switch (action) {
            case ACCEPT -> {
                if (l.status.isConfirmed()) return List.of();
                List<String> violations = clusters.invariantViolationsOfLinking(EntityNode.of(l.entityA), EntityNode.of(l.entityB), file.links, l.id);
                if (!violations.isEmpty()) throw new ConflictException(String.join(" ", violations));
                l.status = l.origin == LinkOrigin.USER ? MatchStatus.MANUAL : MatchStatus.ACCEPTED;
                l.decidedAt = now;
                return List.of(l);
            }
            case REJECT -> {
                if (l.status == MatchStatus.REJECTED) return List.of();
                MatchStatus before = l.status;
                l.status = MatchStatus.REJECTED;
                if (before.isConfirmed()) {
                    MatchClusters after = buildClusters(file);
                    if (after.areInSameCluster(EntityNode.of(l.entityA), EntityNode.of(l.entityB))) {
                        l.status = before;
                        throw new ConflictException("These entities would remain linked through "
                                + describePath(file, after.shortestPath(EntityNode.of(l.entityA), EntityNode.of(l.entityB)))
                                + "; undo one of those links first.");
                    }
                    file.confirmedLinksRevokedAt = now;
                }
                l.decidedAt = now;
                return List.of(l);
            }
            case UNDO -> {
                if (l.status == MatchStatus.PROPOSED) throw new ConflictException("This proposal has not been reviewed: nothing to undo.");
                if (l.status.isConfirmed()) file.confirmedLinksRevokedAt = now;
                if (l.origin == LinkOrigin.USER) {
                    file.links.remove(l);
                } else {
                    l.status = MatchStatus.PROPOSED;
                    l.origin = LinkOrigin.ALGORITHM;
                    l.decidedAt = null;
                }
                return List.of(l);
            }
        }
        return List.of();
    }

    public LinkChangeResultDto createManualLink(CreateManualMatchRequest request, boolean dryRun) {
        if (request == null || request.entityA == null || request.entityB == null
                || request.entityA.iri == null || request.entityB.iri == null) {
            throw new BadRequestException("Two entities (data source and IRI) are required.");
        }
        Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors());
        for (EntityNodeDto n : List.of(request.entityA, request.entityB)) {
            IRI graph = graphIriByDataSourceShortName.get(n.dataSourceShortName);
            if (graph == null) throw new BadRequestException("Unknown data source: " + n.dataSourceShortName);
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                if (!connection.hasStatement(VALUE_FACTORY.createIRI(n.iri), null, null, false, graph)) {
                    throw new BadRequestException(n.iri + " has no statement in the data source " + n.dataSourceShortName + ".");
                }
            }
        }
        if (request.entityA.dataSourceShortName.equals(request.entityB.dataSourceShortName)) {
            throw new BadRequestException("A link joins entities of two different data sources.");
        }
        PairComparisonDto comparison = null;
        try {
            comparison = comparePair(request.entityA.dataSourceShortName, request.entityA.iri, request.entityB.dataSourceShortName, request.entityB.iri);
        } catch (InvalidMatchingConfigurationException e) {
            // no score without a usable configuration; the link can still be made
        }
        PairComparisonDto scored = comparison;
        return applyLinkChange(dryRun, (file, clusters, warnings) -> {
            EntityNode a = new EntityNode(request.entityA.dataSourceShortName, request.entityA.iri);
            EntityNode b = new EntityNode(request.entityB.dataSourceShortName, request.entityB.iri);
            Optional<MatchLink> existing = MatchingFileStore.findLinkByNodes(file, a, b);
            String now = Instant.now().toString();
            if (existing.isPresent()) {
                MatchLink l = existing.get();
                if (request.note != null && !request.note.isBlank()) l.note = request.note;
                switch (l.status) {
                    case ACCEPTED, MANUAL -> throw new ConflictException("These entities are already linked.");
                    case INFERRED -> throw new ConflictException("These entities are already linked by inference ("
                            + describeInferencePathOf(file, clusters, l) + ").");
                    case PROPOSED -> {
                        return applyActionToLink(file, clusters, l, LinkAction.ACCEPT);
                    }
                    case REJECTED -> {
                        List<String> violations = clusters.invariantViolationsOfLinking(a, b, file.links, l.id);
                        if (!violations.isEmpty()) throw new ConflictException(String.join(" ", violations));
                        l.status = MatchStatus.MANUAL;
                        l.origin = LinkOrigin.USER;
                        l.decidedAt = now;
                        return List.of(l);
                    }
                }
            }
            List<String> violations = clusters.invariantViolationsOfLinking(a, b, file.links, null);
            if (!violations.isEmpty()) throw new ConflictException(String.join(" ", violations));
            MatchLink l = new MatchLink();
            l.id = UUID.randomUUID().toString();
            l.entityA = scored != null ? scored.entityA.node : new EntityNodeDto(request.entityA.dataSourceShortName, request.entityA.iri);
            l.entityB = scored != null ? scored.entityB.node : new EntityNodeDto(request.entityB.dataSourceShortName, request.entityB.iri);
            l.status = MatchStatus.MANUAL;
            l.origin = LinkOrigin.USER;
            if (scored != null) {
                l.typeGroupId = scored.typeGroupId;
                l.typeGroupLabel = scored.typeGroupLabel;
                l.score = scored.score;
                l.comparedWeight = scored.comparedWeight;
                l.evidence = scored.evidence;
            }
            l.decidedAt = now;
            l.note = request.note == null || request.note.isBlank() ? null : request.note;
            MatchingFileStore.putNodesInSourcePairOrder(l);
            file.links.add(l);
            return List.of(l);
        });
    }

    public LinkChangeResultDto removeOrphanedLinks(String pairKey, String dataSource, boolean dryRun) {
        SourcePair pair = pairKey == null || pairKey.isBlank() ? null : SourcePair.fromSourcePairKey(pairKey);
        return applyLinkChange(dryRun, (file, clusters, warnings) -> {
            List<MatchLink> removed = new ArrayList<>();
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                OrphanDetector orphans = new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors()));
                Iterator<MatchLink> it = file.links.iterator();
                while (it.hasNext()) {
                    MatchLink l = it.next();
                    if (l.status == MatchStatus.INFERRED) continue;      // the reconciliation handles them
                    if (pair != null && !MatchingFileStore.sourcePairOf(l).equals(pair)) continue;
                    if (dataSource != null && !dataSource.isBlank()
                            && !dataSource.equals(l.entityA.dataSourceShortName) && !dataSource.equals(l.entityB.dataSourceShortName)) continue;
                    if (orphans.isOrphan(EntityNode.of(l.entityA)) || orphans.isOrphan(EntityNode.of(l.entityB))) {
                        it.remove();
                        removed.add(l);
                        if (l.status.isConfirmed()) file.confirmedLinksRevokedAt = Instant.now().toString();
                    }
                }
            }
            return removed;
        });
    }

    private LinkChangeResultDto applyLinkChange(boolean dryRun, LinkChange mutation) {
        matchingFileLock.lock();
        try {
            String project = requireOpenProjectName();
            MatchingFile file = matchingFileStore.readMatchingFile(project);
            Map<String, Set<String>> identical = identicalIriFinder.dataSourceShortNamesByIdenticalIri();
            List<String> warnings = new ArrayList<>();
            List<MatchLink> changed = mutation.apply(file, MatchClusters.build(file.links, identical), warnings);

            MatchClusters after = MatchClusters.build(file.links, identical);
            MatchReconciler.ReconciliationResult r = MatchReconciler.reconcile(file, after);
            fillMissingNodeSnapshots(r.inferredLinksAddedOrPromoted());

            LinkChangeResultDto out = new LinkChangeResultDto();
            out.warnings = warnings;
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                List<ConflictDto> conflicts = after.conflictsIn(file.links);
                MatchLinkDtoFactory flags = new MatchLinkDtoFactory(after, new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors())),
                        conflicts, file.links, typeGroupResolverOrNull());
                for (MatchLink l : changed) out.links.add(flags.toDto(l));
                for (MatchLink l : r.inferredLinksAddedOrPromoted()) out.inferredAdded.add(flags.toDto(l));
                for (MatchLink l : r.inferredLinksRemoved()) out.inferredRemoved.add(flags.toDto(l));
                for (MatchLinkDto d : out.links) {
                    if (d.hasTypeMismatch) warnings.add(describeLink(d) + ": the two entities share no type group.");
                }
                if (!conflicts.isEmpty()) warnings.add(conflicts.size() + " conflict(s) between the links remain.");
            }
            if (!dryRun) {
                matchingFileStore.writeMatchingFile(project, file);
                sameAsGraphWriter.rewriteSameAsGraph(after);
            }
            out.wasApplied = !dryRun;
            return out;
        } finally {
            matchingFileLock.unlock();
        }
    }

    private void fillMissingNodeSnapshots(List<MatchLink> links) {
        if (links.isEmpty()) return;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors());
            RdfLinkedValueLookup lookup = new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values());
            for (MatchLink l : links) {
                for (EntityNodeDto n : List.of(l.entityA, l.entityB)) {
                    if (n.label == null) n.label = lookup.textOf(n.iri).orElse(null);
                    if ((n.types == null || n.types.isEmpty()) && graphIriByDataSourceShortName.containsKey(n.dataSourceShortName)) {
                        n.types = new ArrayList<>();
                        try (RepositoryResult<Statement> st = connection.getStatements(VALUE_FACTORY.createIRI(n.iri),
                                org.eclipse.rdf4j.model.vocabulary.RDF.TYPE, null, false, graphIriByDataSourceShortName.get(n.dataSourceShortName))) {
                            for (Statement s : st) n.types.add(s.getObject().stringValue());
                        }
                    }
                }
            }
        }
    }

    // =========================
    //  Comparison, search, clusters
    // =========================

    public PairComparisonDto comparePair(String dataSourceA, String iriA, String dataSourceB, String iriB) {
        String project = requireOpenProjectName();
        if (iriA == null || iriB == null) throw new BadRequestException("Two IRIs are required.");
        List<DataSourceDescriptorReader.DataSourceDescriptor> sources = dataSourceDescriptorReader.listDataSourceDescriptors();
        Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(sources);
        if (!graphIriByDataSourceShortName.containsKey(dataSourceA)) throw new NotFoundException("Unknown data source: " + dataSourceA);
        if (!graphIriByDataSourceShortName.containsKey(dataSourceB)) throw new NotFoundException("Unknown data source: " + dataSourceB);

        CompiledMatchingConfiguration configuration = configurationService.compiledCurrentConfiguration();
        Map<String, String> prefixes = new LinkedHashMap<>(MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX);
        prefixes.putAll(configuration.configurationDto().prefixes);
        MatchingFile file = matchingFileStore.readMatchingFile(project);
        MatchClusters clusters = buildClusters(file);
        PairComparisonDto out = new PairComparisonDto();

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            RdfLinkedValueLookup lookup = new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values());
            EntityProfile pa = EntityProfileLoader.loadProfile(connection, dataSourceA, graphIriByDataSourceShortName.get(dataSourceA), iriA, configuration);
            EntityProfile pb = EntityProfileLoader.loadProfile(connection, dataSourceB, graphIriByDataSourceShortName.get(dataSourceB), iriB, configuration);
            if (pa == null) throw new NotFoundException(iriA + " has no statement in " + dataSourceA + ".");
            if (pb == null) throw new NotFoundException(iriB + " has no statement in " + dataSourceB + ".");
            out.entityA = toEntitySideDto(connection, pa, graphIriByDataSourceShortName.get(dataSourceA), prefixes, lookup);
            out.entityB = toEntitySideDto(connection, pb, graphIriByDataSourceShortName.get(dataSourceB), prefixes, lookup);

            if (!dataSourceA.equals(dataSourceB)) {
                ValueResolver values = new ValueResolver(lookup);
                MatchingEngine engine = new MatchingEngine(configuration, ontologyService::typeIriAndSubtypeIris, values);
                Optional<TypeGroup> group = engine.typeGroupResolver().comparisonTypeGroupOf(pa.typeIris(), pb.typeIris());
                if (group.isPresent()) {
                    boolean aFirst = dataSourceA.compareTo(dataSourceB) < 0;
                    EntityProfile first = aFirst ? pa : pb, second = aFirst ? pb : pa;
                    PairScore s = engine.newPairScorer(clusters).scorePair(
                            new fr.cnrs.lacito.fieldarchive.services.matching.candidate.CandidatePair(first, second, group.get()));
                    out.typeGroupId = group.get().id();
                    out.typeGroupLabel = group.get().label();
                    out.score = s.score();
                    out.comparedWeight = s.comparedWeight();
                    out.outcome = s.outcome().name();
                    out.isProposable = s.isProposable();
                    out.evidence = new ArrayList<>(s.evidence());
                    if (!aFirst) {                              // evidence values in the order A, B of the request
                        for (ConceptEvidenceDto e : out.evidence) {
                            String swap = e.valueA;
                            e.valueA = e.valueB;
                            e.valueB = swap;
                        }
                    }
                    for (MatchingConcept c : group.get().concepts()) {
                        List<String> inA = c.predicateIris().stream().filter(p -> !pa.valuesOf(p).isEmpty()).toList();
                        List<String> inB = c.predicateIris().stream().filter(p -> !pb.valuesOf(p).isEmpty()).toList();
                        if (!inA.isEmpty() || !inB.isEmpty()) out.predicateIrisOfAAndBByConcept.put(c.conceptName(), List.of(inA, inB));
                    }
                } else {
                    out.outcome = "NO_SHARED_GROUP";
                }
            }
        }

        EntityNode na = new EntityNode(dataSourceA, iriA), nb = new EntityNode(dataSourceB, iriB);
        if (dataSourceA.equals(dataSourceB)) {
            out.blockingReasons.add("Both entities belong to the data source \"" + dataSourceA + "\".");
        } else {
            Optional<MatchLink> existing = MatchingFileStore.findLinkByNodes(file, na, nb);
            existing.ifPresent(l -> out.existingLink = new MatchLinkDtoFactory(clusters, null, List.of(), file.links, null).toDto(l));
            if (existing.isPresent() && (existing.get().status.isConfirmed() || existing.get().status == MatchStatus.INFERRED)) {
                out.blockingReasons.add("These entities are already linked (" + existing.get().status.name().toLowerCase() + ").");
            } else {
                out.blockingReasons.addAll(clusters.invariantViolationsOfLinking(na, nb, file.links, existing.map(l -> l.id).orElse(null)));
            }
        }
        return out;
    }

    private static EntitySideDto toEntitySideDto(RepositoryConnection connection, EntityProfile p, IRI graph, Map<String, String> prefixes,
                                      RdfLinkedValueLookup lookup) {
        EntitySideDto entitySide = new EntitySideDto();
        entitySide.node = snapshot(p);
        Map<String, PropertyValuesDto> byPredicate = new LinkedHashMap<>();
        try (RepositoryResult<Statement> st = connection.getStatements(VALUE_FACTORY.createIRI(p.iri()), null, null, false, graph)) {
            for (Statement s : st) {
                String predicate = s.getPredicate().stringValue();
                PropertyValuesDto pv = byPredicate.computeIfAbsent(predicate, k -> {
                    PropertyValuesDto x = new PropertyValuesDto();
                    x.predicate = k;
                    x.curie = MatchingConfigurationWriter.compactToCurie(k, prefixes);
                    return x;
                });
                pv.values.add(displayTextOf(s.getObject(), prefixes, lookup));
            }
        }
        entitySide.properties = new ArrayList<>(byPredicate.values());
        return entitySide;
    }

    private static String displayTextOf(Value v, Map<String, String> prefixes, RdfLinkedValueLookup lookup) {
        if (v instanceof Literal l) return l.getLabel();
        if (v instanceof IRI iri) {
            String compact = MatchingConfigurationWriter.compactToCurie(iri.stringValue(), prefixes);
            return lookup.textOf(iri.stringValue()).map(t -> t + " <" + compact + ">").orElse(compact);
        }
        return v.stringValue();
    }

    public List<MatchableEntityDto> searchMatchableEntities(String dataSource, String q, String typeGroupId, String unmatchedWith,
                                                   int limit) {
        matchingFileLock.lock();
        try {
            String project = requireOpenProjectName();
            CompiledMatchingConfiguration configuration = configurationService.compiledCurrentConfiguration();
            Map<String, IRI> graphIriByDataSourceShortName = graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors());
            if (!graphIriByDataSourceShortName.containsKey(dataSource)) throw new NotFoundException("Unknown data source: " + dataSource);
            Map<String, String> prefixes = new LinkedHashMap<>(MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX);
            prefixes.putAll(configuration.configurationDto().prefixes);
            MatchClusters clusters = buildClusters(matchingFileStore.readMatchingFile(project));
            TypeGroupResolver types = new TypeGroupResolver(configuration, ontologyService::typeIriAndSubtypeIris);
            Optional<TypeGroup> group = typeGroupId == null || typeGroupId.isBlank() ? Optional.empty() : configuration.typeGroup(typeGroupId);
            String needle = q == null || q.isBlank() ? null : TextNormalizer.fold(q.trim());
            List<MatchableEntityDto> out = new ArrayList<>();
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                for (EntityProfile p : entityProfilesOf(connection, dataSource, graphIriByDataSourceShortName, configuration).allProfiles()) {
                    if (group.isPresent() && !types.typeGroupsOf(p.typeIris()).contains(group.get())) continue;
                    if (needle != null && !TextNormalizer.fold(p.nameOrIri()).contains(needle)
                            && !TextNormalizer.fold(p.iri()).contains(needle)) continue;
                    if (unmatchedWith != null && !unmatchedWith.isBlank()
                            && clusters.nodeOfSameClusterIn(p.node(), unmatchedWith).isPresent()) continue;
                    MatchableEntityDto d = new MatchableEntityDto();
                    d.node = snapshot(p);
                    for (String t : p.typeIris()) d.typeCuries.add(MatchingConfigurationWriter.compactToCurie(t, prefixes));
                    for (EntityNode m : clusters.clusterOf(p.node())) {
                        if (!m.equals(p.node())) d.matchedWith.add(m.toDto());
                    }
                    out.add(d);
                }
            }
            out.sort(Comparator.comparing((MatchableEntityDto d) -> d.node.label == null ? "￿" : TextNormalizer.fold(d.node.label))
                    .thenComparing(d -> d.node.iri));
            return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
        } finally {
            matchingFileLock.unlock();
        }
    }

    public List<MatchClusterDto> getClusters(int minSize) {
        String project = requireOpenProjectName();
        MatchingFile file = matchingFileStore.readMatchingFile(project);
        MatchClusters clusters = buildClusters(file);
        List<ConflictDto> conflicts = clusters.conflictsIn(file.links);
        Map<EntityNode, EntityNodeDto> nodeSnapshotByNode = nodeSnapshotByNodeOf(file);
        List<MatchClusterDto> out = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            MatchLinkDtoFactory flags = new MatchLinkDtoFactory(clusters, new OrphanDetector(connection, graphIriByDataSourceShortNameOf(dataSourceDescriptorReader.listDataSourceDescriptors())), conflicts,
                    file.links, null);
            for (Set<EntityNode> cluster : clusters.clustersOfMinimumSize(Math.max(2, minSize))) {
                MatchClusterDto c = new MatchClusterDto();
                List<EntityNode> nodes = new ArrayList<>(cluster);
                nodes.sort(Comparator.comparing(EntityNode::dataSourceShortName).thenComparing(EntityNode::iri));
                c.id = nodes.get(0).toString();
                for (EntityNode n : nodes) c.nodes.add(nodeSnapshotByNode.getOrDefault(n, n.toDto()));
                for (MatchLink l : file.links) {
                    if (cluster.contains(EntityNode.of(l.entityA)) && cluster.contains(EntityNode.of(l.entityB))) {
                        MatchLinkDto d = flags.toDto(l);
                        c.links.add(d);
                        c.hasConflict |= d.isInConflict;
                    }
                }
                out.add(c);
            }
        }
        out.sort(Comparator.comparing((MatchClusterDto c) -> !c.hasConflict).thenComparing(c -> -c.nodes.size()));
        return out;
    }

    // =========================
    //  Read-time flags
    // =========================

    /** Computes the derived flags of links against one snapshot of the clusters. */
    private final class MatchLinkDtoFactory {
        private final MatchClusters clusters;
        private final OrphanDetector orphans;
        private final Set<String> conflictLinkIds = new HashSet<>();
        private final List<MatchLink> rejected;
        private final Map<String, MatchLink> byId = new HashMap<>();
        private final Map<EntityNode, EntityNodeDto> nodeSnapshotByNode;
        private final TypeGroupResolver types;

        MatchLinkDtoFactory(MatchClusters clusters, OrphanDetector orphans, List<ConflictDto> conflicts, List<MatchLink> links,
                  TypeGroupResolver types) {
            this.clusters = clusters;
            this.orphans = orphans;
            this.types = types;
            for (ConflictDto c : conflicts) conflictLinkIds.addAll(c.linkIds);
            this.rejected = links.stream().filter(l -> l.status == MatchStatus.REJECTED).toList();
            for (MatchLink l : links) byId.put(l.id, l);
            MatchingFile f = new MatchingFile();
            f.links = links;
            this.nodeSnapshotByNode = nodeSnapshotByNodeOf(f);
        }

        MatchLinkDto toDto(MatchLink l) {
            MatchLinkDto d = LinkDtoCopy.toDto(l);
            EntityNode a = EntityNode.of(l.entityA), b = EntityNode.of(l.entityB);
            if (l.status == MatchStatus.PROPOSED) {
                d.isSuperseded = clusters.nodeOfSameClusterIn(a, b.dataSourceShortName()).filter(m -> !m.equals(b)).isPresent()
                        || clusters.nodeOfSameClusterIn(b, a.dataSourceShortName()).filter(m -> !m.equals(a)).isPresent()
                        || (clusters.clusterOf(a).size() > 1 || clusters.clusterOf(b).size() > 1)
                        && !clusters.invariantViolationsOfLinking(a, b, rejected, null).isEmpty();
            }
            if (orphans != null) {
                d.isOrphanA = orphans.isOrphan(a);
                d.isOrphanB = orphans.isOrphan(b);
            }
            if (types != null && l.status.isConfirmed() && l.entityA.types != null && l.entityB.types != null
                    && !l.entityA.types.isEmpty() && !l.entityB.types.isEmpty()) {
                d.hasTypeMismatch = types.comparisonTypeGroupOf(new HashSet<>(l.entityA.types), new HashSet<>(l.entityB.types)).isEmpty();
            }
            d.isInConflict = conflictLinkIds.contains(l.id);
            if (l.status == MatchStatus.INFERRED) {
                for (MatchClusters.PathStep s : clusters.shortestPath(a, b)) {
                    MatchLinkDto.InferenceStepDto step = new MatchLinkDto.InferenceStepDto();
                    step.kind = s.isIdenticalIriEdge() ? MatchLinkDto.InferenceStepKind.IDENTICAL : MatchLinkDto.InferenceStepKind.LINK;
                    if (!s.isIdenticalIriEdge()) {
                        step.linkId = s.edgeId();
                        MatchLink via = byId.get(s.edgeId());
                        step.status = via != null ? via.status : null;
                    }
                    step.from = nodeSnapshotByNode.getOrDefault(s.fromNode(), s.fromNode().toDto());
                    step.to = nodeSnapshotByNode.getOrDefault(s.toNode(), s.toNode().toDto());
                    d.inferenceSteps.add(step);
                }
            }
            return d;
        }
    }

    // =========================
    //  Helpers
    // =========================

    private String describeInferencePathOf(MatchingFile file, MatchClusters clusters, MatchLink l) {
        return describePath(file, clusters.shortestPath(EntityNode.of(l.entityA), EntityNode.of(l.entityB)));
    }

    private static String describePath(MatchingFile file, List<MatchClusters.PathStep> path) {
        Map<EntityNode, EntityNodeDto> nodeSnapshotByNode = nodeSnapshotByNodeOf(file);
        StringBuilder sb = new StringBuilder();
        for (MatchClusters.PathStep s : path) {
            if (sb.length() == 0) sb.append(nodeDisplayName(nodeSnapshotByNode, s.fromNode()));
            sb.append(s.isIdenticalIriEdge() ? " = " : " ≡ ").append(nodeDisplayName(nodeSnapshotByNode, s.toNode()));
        }
        return sb.toString();
    }

    private static String nodeDisplayName(Map<EntityNode, EntityNodeDto> nodeSnapshotByNode, EntityNode n) {
        EntityNodeDto s = nodeSnapshotByNode.get(n);
        return n.dataSourceShortName() + ":" + (s != null && s.label != null ? s.label : n.iri());
    }

    private static String describeLink(MatchLink l) {
        return (l.entityA.label != null ? l.entityA.label : l.entityA.iri) + " / " + (l.entityB.label != null ? l.entityB.label : l.entityB.iri);
    }

    private static Map<EntityNode, EntityNodeDto> nodeSnapshotByNodeOf(MatchingFile file) {
        Map<EntityNode, EntityNodeDto> out = new HashMap<>();
        for (MatchLink l : file.links) {
            out.merge(EntityNode.of(l.entityA), l.entityA, (x, y) -> x.label != null ? x : y);
            out.merge(EntityNode.of(l.entityB), l.entityB, (x, y) -> x.label != null ? x : y);
        }
        return out;
    }

    private MatchClusters buildClusters(MatchingFile file) {
        return MatchClusters.build(file.links, identicalIriFinder.dataSourceShortNamesByIdenticalIri());
    }

    private TypeGroupResolver typeGroupResolverOrNull() {
        try {
            return new TypeGroupResolver(configurationService.compiledCurrentConfiguration(), ontologyService::typeIriAndSubtypeIris);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private SourcePair sourcePairOf(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            throw new BadRequestException("Two data sources are required.");
        }
        if (a.equals(b)) throw new BadRequestException("A data source is not matched against itself.");
        return SourcePair.of(a, b);
    }

    private static Map<String, IRI> graphIriByDataSourceShortNameOf(List<DataSourceDescriptorReader.DataSourceDescriptor> sources) {
        Map<String, IRI> out = new LinkedHashMap<>();
        for (DataSourceDescriptorReader.DataSourceDescriptor s : sources) out.put(s.shortName(), s.graphIri());
        return out;
    }

    private static int countTypedEntities(RepositoryConnection connection, IRI graph) {
        String q = "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { GRAPH <" + graph.stringValue() + "> { ?s a ?t } FILTER(isIRI(?s)) }";
        try (TupleQueryResult r = connection.prepareTupleQuery(q).evaluate()) {
            if (r.hasNext()) {
                BindingSet bs = r.next();
                return bs.getValue("n") instanceof Literal l ? l.intValue() : 0;
            }
        }
        return 0;
    }

    private static Instant parseInstant(String s) {
        if (s == null) return null;
        try {
            return Instant.parse(s);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String requireOpenProjectName() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        return ProjectContext.getOpenProjectName();
    }

    /** Copies a stored link into its read-time DTO. */
    static final class LinkDtoCopy {
        static MatchLinkDto toDto(MatchLink l) {
            MatchLinkDto d = new MatchLinkDto();
            d.id = l.id;
            d.entityA = l.entityA;
            d.entityB = l.entityB;
            d.status = l.status;
            d.origin = l.origin;
            d.typeGroupId = l.typeGroupId;
            d.typeGroupLabel = l.typeGroupLabel;
            d.score = l.score;
            d.comparedWeight = l.comparedWeight;
            d.evidence = l.evidence;
            d.inferredFrom = l.inferredFrom;
            d.proposedAt = l.proposedAt;
            d.decidedAt = l.decidedAt;
            d.note = l.note;
            return d;
        }
    }
}
