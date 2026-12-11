package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.matching.EntityNodeDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchStatus;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.matching.ValidationReportDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.InvalidMatchingConfigurationException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.matching.candidate.CandidatePair;
import fr.cnrs.lacito.fieldarchive.services.matching.SourcePair;
import fr.cnrs.lacito.fieldarchive.services.matching.cluster.MatchClusters;
import fr.cnrs.lacito.fieldarchive.services.matching.config.CompiledMatchingConfiguration;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationLoader;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationValidator;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingVocabularyService;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.*;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PairScore;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Runs the algorithm with an unsaved configuration on one pair of sources, writing nothing,
 * and compares the outcome with the stored proposals and with the user's past decisions.
 */
@Service
public class MatchingPreviewService {

    private static final int MAX_SAMPLES = 20;

    private final MatchingFileStore matchingFileStore;
    private final DataSourceDescriptorReader dataSourceDescriptorReader;
    private final IdenticalIriFinder identicalIriFinder;
    private final OntologyService ontologyService;
    private final MatchingVocabularyService matchingVocabularyService;

    public MatchingPreviewService(MatchingFileStore matchingFileStore, DataSourceDescriptorReader dataSourceDescriptorReader, IdenticalIriFinder identicalIriFinder,
                                  OntologyService ontologyService, MatchingVocabularyService matchingVocabularyService) {
        this.matchingFileStore = matchingFileStore;
        this.dataSourceDescriptorReader = dataSourceDescriptorReader;
        this.identicalIriFinder = identicalIriFinder;
        this.ontologyService = ontologyService;
        this.matchingVocabularyService = matchingVocabularyService;
    }

    public MatchingPreviewDto previewMatching(MatchingPreviewRequest request) {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        if (request == null || request.configuration == null) throw new BadRequestException("A configuration is required.");
        if (request.dataSourceShortNameA == null || request.dataSourceShortNameB == null || request.dataSourceShortNameA.equals(request.dataSourceShortNameB)) {
            throw new BadRequestException("Two different data sources are required.");
        }
        String project = ProjectContext.getOpenProjectName();
        MatchingConfigurationDto dto = MatchingConfigurationLoader.toFullForm(MatchingConfigurationLoader.deepCopy(request.configuration));
        ValidationReportDto report = MatchingConfigurationValidator.validate(dto, matchingVocabularyService.projectVocabulary());
        if (report.hasErrors()) throw new InvalidMatchingConfigurationException("The configuration has errors.", report);
        CompiledMatchingConfiguration configuration = MatchingConfigurationLoader.compile(dto);

        SourcePair pair = SourcePair.of(request.dataSourceShortNameA, request.dataSourceShortNameB);
        Map<String, IRI> graphs = new LinkedHashMap<>();
        for (DataSourceDescriptorReader.DataSourceDescriptor s : dataSourceDescriptorReader.listDataSourceDescriptors()) graphs.put(s.shortName(), s.graphIri());
        for (String s : List.of(pair.dataSourceShortNameA(), pair.dataSourceShortNameB())) {
            if (!graphs.containsKey(s)) throw new NotFoundException("Unknown data source: " + s);
        }
        MatchingFile file = matchingFileStore.readMatchingFile(project);
        Map<String, Set<String>> identical = identicalIriFinder.dataSourceShortNamesByIdenticalIri();
        MatchClusters clusters = MatchClusters.build(file.links, identical);

        MatchingPreviewDto out = new MatchingPreviewDto();
        out.validation = report;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueResolver values = new ValueResolver(new RdfLinkedValueLookup(connection, graphs.values()));
            EntityProfiles first = EntityProfileLoader.loadProfiles(connection, pair.dataSourceShortNameA(), graphs.get(pair.dataSourceShortNameA()), configuration);
            EntityProfiles second = EntityProfileLoader.loadProfiles(connection, pair.dataSourceShortNameB(), graphs.get(pair.dataSourceShortNameB()), configuration);
            long identicalInPair = identical.values().stream()
                    .filter(s -> s.contains(pair.dataSourceShortNameA()) && s.contains(pair.dataSourceShortNameB())).count();
            MatchingEngine engine = new MatchingEngine(configuration, ontologyService::typeIriAndSubtypeIris, values);
            MatchingEngine.MatchingEngineResult result = engine.run(pair, first, second, file.links, clusters, (int) identicalInPair);
            out.summary = result.summary();
            for (PairScore s : result.allScoredPairs()) {
                int bin = Math.min(19, (int) Math.floor(s.score() * 20));
                out.scoreHistogram[bin]++;
            }
            out.proposalDiff = proposalDiffOf(file, pair, result.proposals());
            out.decisionAgreement = decisionAgreementOf(file, pair, first, second, engine, clusters);
        }
        return out;
    }

    private static ProposalDiffDto proposalDiffOf(MatchingFile file, SourcePair pair, List<PairScore> proposals) {
        ProposalDiffDto d = new ProposalDiffDto();
        Map<String, MatchLink> current = new LinkedHashMap<>();
        for (MatchLink l : file.links) {
            if (l.status == MatchStatus.PROPOSED && MatchingFileStore.sourcePairOf(l).equals(pair)) current.put(l.entityA.iri + "\u0000" + l.entityB.iri, l);
        }
        Set<String> next = new HashSet<>();
        for (PairScore s : proposals) {
            String key = s.candidatePair().profileA().iri() + "\u0000" + s.candidatePair().profileB().iri();
            next.add(key);
            if (current.containsKey(key)) {
                d.unchanged++;
            } else {
                d.added++;
                if (d.samplesAdded.size() < MAX_SAMPLES) d.samplesAdded.add(previewSampleOf(s, null));
            }
        }
        for (Map.Entry<String, MatchLink> e : current.entrySet()) {
            if (next.contains(e.getKey())) continue;
            d.removed++;
            if (d.samplesRemoved.size() < MAX_SAMPLES) {
                MatchLink l = e.getValue();
                PreviewSampleDto p = new PreviewSampleDto();
                p.entityA = l.entityA;
                p.entityB = l.entityB;
                p.score = l.score != null ? l.score : 0;
                p.typeGroupLabel = l.typeGroupLabel;
                p.status = l.status;
                d.samplesRemoved.add(p);
            }
        }
        return d;
    }

    /** Rescores the decided links of the pair, ignoring the exclusions, as a check against ground truth. */
    private static DecisionAgreementDto decisionAgreementOf(MatchingFile file, SourcePair pair, EntityProfiles first,
                                                  EntityProfiles second, MatchingEngine engine, MatchClusters clusters) {
        DecisionAgreementDto d = new DecisionAgreementDto();
        List<PreviewSampleDto> surprising = new ArrayList<>();
        for (MatchLink l : file.links) {
            boolean confirmed = l.status.isConfirmed();
            if (!confirmed && l.status != MatchStatus.REJECTED) continue;
            if (!MatchingFileStore.sourcePairOf(l).equals(pair)) continue;
            EntityProfile a = first.profileOf(l.entityA.iri), b = second.profileOf(l.entityB.iri);
            boolean above = false;
            double score = 0;
            String group = null;
            if (a != null && b != null) {
                Optional<TypeGroup> g = engine.typeGroupResolver().comparisonTypeGroupOf(a.typeIris(), b.typeIris());
                if (g.isPresent()) {
                    PairScore s = engine.newPairScorer(clusters).scorePair(new CandidatePair(a, b, g.get()));
                    above = s.isProposable();
                    score = s.score();
                    group = g.get().label();
                }
            }
            if (confirmed) {
                if (above) d.confirmedAbove++; else d.confirmedBelow++;
            } else {
                if (above) d.rejectedAbove++; else d.rejectedBelow++;
            }
            if (confirmed != above && surprising.size() < MAX_SAMPLES) {
                PreviewSampleDto p = new PreviewSampleDto();
                p.entityA = l.entityA;
                p.entityB = l.entityB;
                p.score = score;
                p.typeGroupLabel = group;
                p.status = l.status;
                surprising.add(p);
            }
        }
        d.samples = surprising;
        return d;
    }

    private static PreviewSampleDto previewSampleOf(PairScore s, MatchStatus status) {
        PreviewSampleDto p = new PreviewSampleDto();
        p.entityA = node(s.candidatePair().profileA());
        p.entityB = node(s.candidatePair().profileB());
        p.score = s.score();
        p.typeGroupLabel = s.typeGroup().label();
        p.status = status;
        return p;
    }

    private static EntityNodeDto node(EntityProfile p) {
        EntityNodeDto n = new EntityNodeDto(p.node().dataSourceShortName(), p.iri());
        n.label = p.name();
        n.types = new ArrayList<>(p.typeIris());
        return n;
    }
}
