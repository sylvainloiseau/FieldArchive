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
        String projectName = ProjectContext.getOpenProjectName();
        MatchingConfigurationDto configurationDto = MatchingConfigurationLoader.toFullForm(MatchingConfigurationLoader.deepCopy(request.configuration));
        ValidationReportDto validationReport = MatchingConfigurationValidator.validate(configurationDto, matchingVocabularyService.projectVocabulary());
        if (validationReport.hasErrors()) throw new InvalidMatchingConfigurationException("The configuration has errors.", validationReport);
        CompiledMatchingConfiguration compiledConfiguration = MatchingConfigurationLoader.compile(configurationDto);

        SourcePair sourcePair = SourcePair.of(request.dataSourceShortNameA, request.dataSourceShortNameB);
        Map<String, IRI> graphIriByDataSourceShortName = new LinkedHashMap<>();
        for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptorReader.listDataSourceDescriptors()) graphIriByDataSourceShortName.put(dataSourceDescriptor.shortName(), dataSourceDescriptor.graphIri());
        for (String dataSourceShortName : List.of(sourcePair.dataSourceShortNameA(), sourcePair.dataSourceShortNameB())) {
            if (!graphIriByDataSourceShortName.containsKey(dataSourceShortName)) throw new NotFoundException("Unknown data source: " + dataSourceShortName);
        }
        MatchingFile matchingFile = matchingFileStore.readMatchingFile(projectName);
        Map<String, Set<String>> dataSourceShortNamesByIdenticalIri = identicalIriFinder.dataSourceShortNamesByIdenticalIri();
        MatchClusters clusters = MatchClusters.build(matchingFile.links, dataSourceShortNamesByIdenticalIri);

        MatchingPreviewDto preview = new MatchingPreviewDto();
        preview.validation = validationReport;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueResolver valueResolver = new ValueResolver(new RdfLinkedValueLookup(connection, graphIriByDataSourceShortName.values()));
            EntityProfiles profilesOfSourceA = EntityProfileLoader.loadProfiles(connection, sourcePair.dataSourceShortNameA(), graphIriByDataSourceShortName.get(sourcePair.dataSourceShortNameA()), compiledConfiguration);
            EntityProfiles profilesOfSourceB = EntityProfileLoader.loadProfiles(connection, sourcePair.dataSourceShortNameB(), graphIriByDataSourceShortName.get(sourcePair.dataSourceShortNameB()), compiledConfiguration);
            long identicalIriCountInPair = dataSourceShortNamesByIdenticalIri.values().stream()
                    .filter(shortNamesOfIri -> shortNamesOfIri.contains(sourcePair.dataSourceShortNameA()) && shortNamesOfIri.contains(sourcePair.dataSourceShortNameB())).count();
            MatchingEngine matchingEngine = new MatchingEngine(compiledConfiguration, ontologyService::typeIriAndSubtypeIris, valueResolver);
            MatchingEngine.MatchingEngineResult engineResult = matchingEngine.run(sourcePair, profilesOfSourceA, profilesOfSourceB, matchingFile.links, clusters, (int) identicalIriCountInPair);
            preview.summary = engineResult.summary();
            for (PairScore pairScore : engineResult.allScoredPairs()) {
                int histogramBin = Math.min(19, (int) Math.floor(pairScore.score() * 20));
                preview.scoreHistogram[histogramBin]++;
            }
            preview.proposalDiff = proposalDiffOf(matchingFile, sourcePair, engineResult.proposals());
            preview.decisionAgreement = decisionAgreementOf(matchingFile, sourcePair, profilesOfSourceA, profilesOfSourceB, matchingEngine, clusters);
        }
        return preview;
    }

    private static ProposalDiffDto proposalDiffOf(MatchingFile matchingFile, SourcePair sourcePair, List<PairScore> proposals) {
        ProposalDiffDto proposalDiff = new ProposalDiffDto();
        Map<String, MatchLink> currentProposalByNodePairKey = new LinkedHashMap<>();
        for (MatchLink link : matchingFile.links) {
            if (link.status == MatchStatus.PROPOSED && MatchingFileStore.sourcePairOf(link).equals(sourcePair)) currentProposalByNodePairKey.put(link.entityA.iri + "\u0000" + link.entityB.iri, link);
        }
        Set<String> next = new HashSet<>();
        for (PairScore pairScore : proposals) {
            String nodePairKey = pairScore.candidatePair().profileA().iri() + "\u0000" + pairScore.candidatePair().profileB().iri();
            next.add(nodePairKey);
            if (currentProposalByNodePairKey.containsKey(nodePairKey)) {
                proposalDiff.unchangedCount++;
            } else {
                proposalDiff.addedCount++;
                if (proposalDiff.samplesAdded.size() < MAX_SAMPLES) proposalDiff.samplesAdded.add(previewSampleOf(pairScore, null));
            }
        }
        for (Map.Entry<String, MatchLink> currentProposal : currentProposalByNodePairKey.entrySet()) {
            if (next.contains(currentProposal.getKey())) continue;
            proposalDiff.removedCount++;
            if (proposalDiff.samplesRemoved.size() < MAX_SAMPLES) {
                MatchLink link = currentProposal.getValue();
                PreviewSampleDto proposal = new PreviewSampleDto();
                proposal.entityA = link.entityA;
                proposal.entityB = link.entityB;
                proposal.score = link.score != null ? link.score : 0;
                proposal.typeGroupLabel = link.typeGroupLabel;
                proposal.status = link.status;
                proposalDiff.samplesRemoved.add(proposal);
            }
        }
        return proposalDiff;
    }

    /** Rescores the decided links of the pair, ignoring the exclusions, as a check against ground truth. */
    private static DecisionAgreementDto decisionAgreementOf(MatchingFile matchingFile, SourcePair sourcePair, EntityProfiles profilesOfSourceA,
                                                  EntityProfiles profilesOfSourceB, MatchingEngine matchingEngine, MatchClusters clusters) {
        DecisionAgreementDto decisionAgreement = new DecisionAgreementDto();
        List<PreviewSampleDto> samplesDisagreeingWithDecisions = new ArrayList<>();
        for (MatchLink link : matchingFile.links) {
            boolean isConfirmed = link.status.isConfirmed();
            if (!isConfirmed && link.status != MatchStatus.REJECTED) continue;
            if (!MatchingFileStore.sourcePairOf(link).equals(sourcePair)) continue;
            EntityProfile profileA = profilesOfSourceA.profileOf(link.entityA.iri), profileB = profilesOfSourceB.profileOf(link.entityB.iri);
            boolean isAboveThreshold = false;
            double score = 0;
            String typeGroupLabel = null;
            if (profileA != null && profileB != null) {
                Optional<TypeGroup> typeGroup = matchingEngine.typeGroupResolver().comparisonTypeGroupOf(profileA.typeIris(), profileB.typeIris());
                if (typeGroup.isPresent()) {
                    PairScore pairScore = matchingEngine.newPairScorer(clusters).scorePair(new CandidatePair(profileA, profileB, typeGroup.get()));
                    isAboveThreshold = pairScore.isProposable();
                    score = pairScore.score();
                    typeGroupLabel = typeGroup.get().label();
                }
            }
            if (isConfirmed) {
                if (isAboveThreshold) decisionAgreement.confirmedAboveThresholdCount++; else decisionAgreement.confirmedBelowThresholdCount++;
            } else {
                if (isAboveThreshold) decisionAgreement.rejectedAboveThresholdCount++; else decisionAgreement.rejectedBelowThresholdCount++;
            }
            if (isConfirmed != isAboveThreshold && samplesDisagreeingWithDecisions.size() < MAX_SAMPLES) {
                PreviewSampleDto previewSample = new PreviewSampleDto();
                previewSample.entityA = link.entityA;
                previewSample.entityB = link.entityB;
                previewSample.score = score;
                previewSample.typeGroupLabel = typeGroupLabel;
                previewSample.status = link.status;
                samplesDisagreeingWithDecisions.add(previewSample);
            }
        }
        decisionAgreement.samples = samplesDisagreeingWithDecisions;
        return decisionAgreement;
    }

    private static PreviewSampleDto previewSampleOf(PairScore pairScore, MatchStatus status) {
        PreviewSampleDto previewSample = new PreviewSampleDto();
        previewSample.entityA = pairScore.candidatePair().profileA().toNodeSnapshot();
        previewSample.entityB = pairScore.candidatePair().profileB().toNodeSnapshot();
        previewSample.score = pairScore.score();
        previewSample.typeGroupLabel = pairScore.typeGroup().label();
        previewSample.status = status;
        return previewSample;
    }

}
