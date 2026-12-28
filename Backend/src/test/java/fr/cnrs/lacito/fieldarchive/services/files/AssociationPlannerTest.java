package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The defaults of files-page.md §3.4, §3.5 and §3.8: what "Create all" and "Describe together" write. */
class AssociationPlannerTest extends FilesTestBase {

    private String corpusIri;

    @BeforeEach
    void createCorpus() throws IOException {
        writeFile("Sessions/S3/S3_2026-03-12.wav", "sound");
        writeFile("Sessions/S3/S3_2026-03-12.mp4", "picture");
        writeFile("Sessions/S3/S3_2026-03-12.eaf", "<ANNOTATION_DOCUMENT><HEADER><MEDIA_DESCRIPTOR MEDIA_URL=\"file:///D:/x/S3_2026-03-12.wav\"/></HEADER><TIME_ORDER/></ANNOTATION_DOCUMENT>");
        writeFile("Sessions/S3/S3_2026-03-12.TextGrid", "File type = \"ooTextFile\"");
        writeFile("Notebooks/N1/page_001.tif", "one");
        writeFile("Notebooks/N1/page_002.tif", "two");
        writeFile("Notebooks/N1/page_003.tif", "three");
        corpusIri = defineCorpus().iri();
    }

    private AssociationProposalDto proposalFor(String... relativePaths) {
        return associationPlanner.proposalFor(corpusIri, List.of(relativePaths), null);
    }

    private FileAssociationResultDto describeTogether(GroupingOptionsDto options, String... relativePaths) {
        return describeTogetherService.describeTogether(new DescribeTogetherRequest(corpusIri, List.of(relativePaths), options), false);
    }

    private static List<String> namesOf(FileAssociationResultDto result, DescriptionLevel level) {
        return result.createdEntities().stream().filter(entity -> entity.level() == level).map(DescribedEntityDto::name).sorted().toList();
    }

    // ---- one item ----

    @Test
    void createAllDescribesARecordingWithNamesAndTheDateOfItsName() {
        AssociationProposalDto proposal = proposalFor("Sessions/S3/S3_2026-03-12.wav");
        assertEquals("S3_2026-03-12.wav", proposal.request().instantiation().newEntity().name());
        assertEquals("Record S3_2026-03-12", proposal.request().recordResource().newEntity().name());
        assertEquals("Event resulting in S3_2026-03-12", proposal.request().event().newEntity().name());
        assertEquals("2026-03-12", proposal.request().event().newEntity().date());
        assertEquals(FileDateOrigin.FILE_NAME, proposal.estimatedDates().get(0).origin());

        fileAssociationService.associate(proposal.request(), false);
        assertTrue(ask("?i a rico:Instantiation ; rico:isOrWasDigitalInstantiationOf/rico:documents/rico:date \"2026-03-12\"^^xsd:date ; relSubType:inc/premis:originalName \"S3_2026-03-12.wav\""));
    }

    @Test
    void theSecondFileOfARecordUsesItAndItsEvent() {
        fileAssociationService.associate(proposalFor("Sessions/S3/S3_2026-03-12.wav").request(), false);
        AssociationProposalDto proposal = proposalFor("Sessions/S3/S3_2026-03-12.mp4");
        assertNotNull(proposal.request().recordResource().existingIri());
        assertNull(proposal.request().event());
        assertEquals(List.of(DescriptionLevel.RECORD_RESOURCE, DescriptionLevel.EVENT), proposal.referencedEntities().stream().map(DescribedEntityDto::level).toList());

        fileAssociationService.associate(proposal.request(), false);
        assertEquals(1, count("?r a rico:Record"));
        assertEquals(2, count("?i a rico:Instantiation"));
        assertEquals(1, count("?a a rico:Activity"));
    }

    @Test
    void aFileOfADescribedFolderGoesInItsRecordSetAndGetsItsEvent() {
        importTurtle("ex:set3 a rico:RecordSet ; rico:name \"Session 3\" ; rico:documents ex:event3 . ex:event3 a rico:Activity ; rico:name \"Interview\" ; rico:date \"2026-03-12\" .");
        fileAssociationService.associate(new FileAssociationRequest(corpusIri, List.of("Sessions/S3"), FolderRole.RECORD_RESOURCE, null, null, EntityChoiceDto.existing(EX + "set3"), null, null, null,
                false, false, null, null), false);
        FileAssociationRequest request = proposalFor("Sessions/S3/S3_2026-03-12.wav").request();
        assertEquals(EX + "set3", request.includedInRecordSetIri());
        assertEquals(EX + "event3", request.event().existingIri());
    }

    @Test
    void theOnlyEventOfTheDayIsProposed() {
        importTurtle("ex:e1 a rico:Activity ; rico:name \"Interview\" ; rico:date \"2026-03-12\" . ex:e2 a rico:Activity ; rico:name \"Other\" ; rico:date \"2026-03-13\" . ex:year a rico:Activity ; rico:name \"Mission\" ; rico:date \"2026\" .");
        assertEquals(EX + "e1", proposalFor("Sessions/S3/S3_2026-03-12.wav").request().event().existingIri());
        importTurtle("ex:e1 a rico:Activity ; rico:name \"Interview\" ; rico:date \"2026-03-12\" . ex:e3 a rico:Activity ; rico:name \"Party\" ; rico:date \"2026-03-12\" .");
        assertNull(proposalFor("Sessions/S3/S3_2026-03-12.wav").request().event().existingIri(), "two events this day: a new one");
    }

    @Test
    void theNamesFollowTheTemplatesOfTheSettings() {
        FilesSettingsDto settings = filesSettingsStore.getFilesSettings();
        filesSettingsStore.saveFilesSettings(new FilesSettingsDto(new NameTemplatesDto("{baseName} (file)", "{baseName}", "Recording of {date}"), settings.technicalProperties(),
                settings.transcriptionExtensions(), settings.subtitleExtensions(), settings.transcriptionWords()));
        FileAssociationRequest request = proposalFor("Sessions/S3/S3_2026-03-12.wav").request();
        assertEquals("S3_2026-03-12 (file)", request.instantiation().newEntity().name());
        assertEquals("S3_2026-03-12", request.recordResource().newEntity().name());
        assertEquals("Recording of 2026-03-12", request.event().newEntity().name());
    }

    // ---- folders ----

    @Test
    void aFolderIsARecordResourceUnlessItHoldsNumberedPages() {
        AssociationProposalDto session = proposalFor("Sessions/S3");
        assertEquals(FolderRole.RECORD_RESOURCE, session.request().folderRole());
        assertEquals("S3", session.request().recordResource().newEntity().name());
        assertEquals(RicoDescriptionTerms.RECORD_SET.stringValue(), session.request().recordResource().newEntity().typeIri());
        assertNotNull(session.request().event(), "it contains recordings");
        assertNull(proposalFor("Sessions").request().event(), "a folder of folders");

        AssociationProposalDto notebook = proposalFor("Notebooks/N1");
        assertTrue(notebook.isOneInstantiationLikely());
        assertEquals(FolderRole.INSTANTIATION, notebook.request().folderRole());
        assertEquals(3, notebook.filesOfFolder().size());
        assertEquals(FolderRole.RECORD_RESOURCE, associationPlanner.proposalFor(corpusIri, List.of("Notebooks/N1"), FolderRole.RECORD_RESOURCE).request().folderRole());
    }

    @Test
    void theFilesOfAFolderThatHaveAnInstantiationAreLeftOutOfItsOwn() {
        fileAssociationService.associate(proposalFor("Notebooks/N1/page_002.tif").request(), false);
        AssociationProposalDto notebook = associationPlanner.proposalFor(corpusIri, List.of("Notebooks/N1"), FolderRole.INSTANTIATION);
        assertEquals(List.of("Notebooks/N1/page_002.tif"), notebook.request().excludedRelativePaths());
        FileAssociationResultDto result = fileAssociationService.associate(notebook.request(), false);
        assertEquals(2, result.associatedFileCount());
        assertTrue(ask("?i dcterms:relation/rdf:value \"Notebooks/N1\" ; relSubType:inc/premis:originalName \"page_003.tif\""));
    }

    // ---- several files ----

    @Test
    void theDefaultGroupingIsARecordPerBaseNameAndAnEventPerFolder() throws IOException {
        writeFile("Sessions/S3/S4.wav", "another");
        writeFile("Sessions/S5/S5.wav", "elsewhere");
        scanCorpus(corpusIri);
        FileAssociationResultDto result = describeTogether(null, "Sessions");
        assertEquals(List.of("Record S3_2026-03-12", "Record S4", "Record S5", "Transcription of S3_2026-03-12"), namesOf(result, DescriptionLevel.RECORD_RESOURCE));
        assertEquals(List.of("Event resulting in S3", "Event resulting in S5"), namesOf(result, DescriptionLevel.EVENT));
        assertEquals(6, result.associatedFileCount());
        // the two transcriptions are two instantiations of one Record, linked to that of the recording
        assertTrue(ask("""
                ?t rico:name "Transcription of S3_2026-03-12" ; rico:hasGeneticLinkToRecordResource ?r ; rico:hasDocumentaryFormType/rico:name "Transcription" .
                ?r rico:name "Record S3_2026-03-12" ; rico:documents ?event .
                ?i1 rico:isOrWasDigitalInstantiationOf ?t ; relSubType:inc/premis:originalName "S3_2026-03-12.eaf" .
                ?i2 rico:isOrWasDigitalInstantiationOf ?t ; relSubType:inc/premis:originalName "S3_2026-03-12.TextGrid" .
                FILTER NOT EXISTS { ?t rico:documents ?event }"""));

        fileAssociationService.undoChange(result.changeId());
        assertFalse(ask("?r a rico:Record"));
        assertFalse(ask("?f a premis:File"));
    }

    @Test
    void theDryRunGivesTheTreeAndWritesNothing() {
        FileAssociationResultDto preview = describeTogetherService.describeTogether(new DescribeTogetherRequest(corpusIri, List.of("Sessions/S3"), GroupingOptionsDto.DEFAULT), true);
        assertNull(preview.changeId());
        assertEquals(4, preview.outcomes().size());
        assertFalse(ask("?r a rico:Record"));
    }

    @Test
    void oneInstantiationForAllAndItsFolder() {
        GroupingOptionsDto options = new GroupingOptionsDto(InstantiationGrouping.ONE_FOR_ALL, true, true, RecordGrouping.ONE_FOR_ALL, true, EventGrouping.NONE, null, null, false);
        describeTogether(options, "Notebooks/N1/page_001.tif", "Notebooks/N1/page_003.tif");
        assertTrue(ask("?i rico:name \"N1\" ; dcterms:relation/rdf:value \"Notebooks/N1\" ; relSubType:inc ?a, ?b . FILTER (?a != ?b) FILTER NOT EXISTS { ?i relSubType:inc/premis:originalName \"page_002.tif\" }"));
        assertFalse(ask("?a a rico:Activity"));
    }

    @Test
    void oneEventForAllAndAnExistingOne() {
        GroupingOptionsDto oneNewEvent = new GroupingOptionsDto(InstantiationGrouping.ONE_PER_FILE, true, false, RecordGrouping.PER_INSTANTIATION, true, EventGrouping.ONE_FOR_ALL, null, null, false);
        FileAssociationResultDto result = describeTogether(oneNewEvent, "Sessions/S3/S3_2026-03-12.wav", "Notebooks/N1/page_002.tif", "Notebooks/N1/page_003.tif");
        assertEquals(1, namesOf(result, DescriptionLevel.EVENT).size());
        assertEquals(3, count("?r a rico:Record ; rico:documents ?event"));

        importTurtle("ex:mission a rico:Event ; rico:name \"Mission\" .");
        GroupingOptionsDto options = new GroupingOptionsDto(InstantiationGrouping.ONE_PER_FILE, true, false, RecordGrouping.PER_INSTANTIATION, true, EventGrouping.EXISTING, EX + "mission", null, false);
        describeTogether(options, "Sessions/S3/S3_2026-03-12.mp4", "Notebooks/N1/page_001.tif");
        assertEquals(2, count("?r a rico:Record ; ?p ex:mission"));
    }

    @Test
    void theFilesDescribedAlreadyAreLeftAsTheyAre() {
        fileAssociationService.associate(proposalFor("Notebooks/N1/page_002.tif").request(), false);
        FileAssociationResultDto result = describeTogether(null, "Notebooks/N1");
        assertEquals(2, result.associatedFileCount());
        assertTrue(result.warnings().get(0).contains("already described"));
        assertThrows(BadRequestException.class, () -> describeTogether(null, "Notebooks/N1"));
    }

    // ---- transcriptions (§3.8) ----

    @Test
    void theProposalOfATranscriptionAlsoDescribesItsRecording() {
        AssociationProposalDto proposal = proposalFor("Sessions/S3/S3_2026-03-12.eaf");
        assertEquals("S3_2026-03-12.wav", proposal.transcribedRecordingName());
        assertTrue(proposal.request().isTranscription());
        assertEquals("Record S3_2026-03-12", proposal.request().transcribedRecording().recordResource().newEntity().name());
        fileAssociationService.associate(proposal.request(), false);
        assertTrue(ask("?t rico:hasGeneticLinkToRecordResource ?r . ?i rico:isOrWasDigitalInstantiationOf ?r ; relSubType:inc/premis:originalName \"S3_2026-03-12.wav\""));

        // the export of the same work: the Record exists now
        FileAssociationRequest secondRequest = proposalFor("Sessions/S3/S3_2026-03-12.TextGrid").request();
        assertNotNull(secondRequest.recordResource().existingIri());
        assertNull(secondRequest.transcribedRecording());
        fileAssociationService.associate(secondRequest, false);
        assertEquals(2, count("?r a rico:Record"));
    }

    // ---- sure suggestions (§3.3) ----

    @Test
    void theSureSuggestionsAreAcceptedInOneChange() {
        importTurtle("ex:i1 a rico:Instantiation ; rico:name \"page one\" ; rico:identifier \"Notebooks/N1/page_001.tif\" . ex:i2 a rico:Instantiation ; rico:identifier \"page_002.tif\" .");
        scanCorpus(corpusIri);
        List<SureSuggestionDto> suggestions = sureSuggestionService.listSureSuggestions(corpusIri);
        assertEquals(List.of(SureSuggestionKind.SAME_PATH, SureSuggestionKind.TRANSCRIPTION, SureSuggestionKind.TRANSCRIPTION), suggestions.stream().map(SureSuggestionDto::kind).toList());
        assertEquals(EX + "i1", suggestions.get(0).entity().iri());

        AcceptSureSuggestionsRequest request = new AcceptSureSuggestionsRequest(corpusIri, suggestions.stream().map(SureSuggestionDto::suggestionId).toList());
        assertNull(sureSuggestionService.acceptSureSuggestions(request, true).changeId());
        FileAssociationResultDto result = sureSuggestionService.acceptSureSuggestions(request, false);
        assertTrue(ask("ex:i1 relSubType:inc/premis:originalName \"page_001.tif\""));
        assertEquals(List.of("Record S3_2026-03-12", "Transcription of S3_2026-03-12"), namesOf(result, DescriptionLevel.RECORD_RESOURCE));
        assertTrue(sureSuggestionService.listSureSuggestions(corpusIri).isEmpty());
        assertThrows(BadRequestException.class, () -> sureSuggestionService.acceptSureSuggestions(request, false), "they no longer hold");

        fileAssociationService.undoChange(result.changeId());
        assertEquals(3, sureSuggestionService.listSureSuggestions(corpusIri).size());
    }

    @Test
    void theFilesAddedToAFolderThatIsOneInstantiationAreSure() throws IOException {
        fileAssociationService.associate(proposalFor("Notebooks/N1").request(), false);
        writeFile("Notebooks/N1/page_004.tif", "four");
        scanCorpus(corpusIri);
        SureSuggestionDto suggestion = sureSuggestionService.listSureSuggestions(corpusIri).stream().filter(sureSuggestion -> sureSuggestion.kind() == SureSuggestionKind.SAME_LOCATION).findFirst().orElseThrow();
        assertEquals(List.of("Notebooks/N1/page_004.tif"), suggestion.relativePaths());
        sureSuggestionService.acceptSureSuggestions(new AcceptSureSuggestionsRequest(corpusIri, List.of(suggestion.suggestionId())), false);
        assertEquals(4, count("?i a rico:Instantiation ; relSubType:inc ?f"));
    }

    @Test
    void anAmbiguousPathIsNotSure() {
        importTurtle("ex:i1 a rico:Instantiation ; rico:identifier \"N1/page_001.tif\" . ex:i2 a rico:Instantiation ; rico:identifier \"Notebooks/N1/page_001.tif\" .");
        scanCorpus(corpusIri);
        assertTrue(sureSuggestionService.listSureSuggestions(corpusIri).stream().noneMatch(suggestion -> suggestion.kind() == SureSuggestionKind.SAME_PATH));
    }

    // ---- candidates (§3.3) ----

    private List<DescriptionCandidateDto> candidatesFor(String relativePath, DescriptionLevel level, String searchText) {
        return descriptionCandidateService.findCandidates(new fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService.CandidateQuery(corpusIri, relativePath, level, searchText, null, null, null));
    }

    private static String reasonsOf(DescriptionCandidateDto candidate) {
        return candidate.reasons().stream().map(reason -> reason.reason().name()).collect(Collectors.joining(" "));
    }

    @Test
    void theCandidatesOfAFileWithTheirReasons() {
        importTurtle("""
                ex:i1 a rico:Instantiation ; rico:identifier "S3/S3_2026-03-12.mp4" ; rico:isOrWasDigitalInstantiationOf ex:r1 . ex:r1 a rico:Record ; rico:name "Tale" ; rico:documents ex:e1 .
                ex:e1 a rico:Activity ; rico:name "Interview" ; rico:date "2026-03-12" . ex:e2 a rico:Activity ; rico:name "Harvest" ; rico:date "2025" .""");
        fileAssociationService.associate(new FileAssociationRequest(corpusIri, List.of("Sessions/S3/S3_2026-03-12.wav"), null, null, EntityChoiceDto.create(new NewEntityDto(null, "sound", null, null)),
                EntityChoiceDto.existing(EX + "r1"), null, null, null, false, false, null, null), false);
        scanCorpus(corpusIri);

        List<DescriptionCandidateDto> candidates = candidatesFor("Sessions/S3/S3_2026-03-12.mp4", null, null);
        assertEquals(EX + "i1", candidates.get(0).entity().iri());
        assertTrue(reasonsOf(candidates.get(0)).startsWith("SAME_PATH"));
        assertEquals("Tale", candidates.get(0).recordResources().get(0).name());
        assertEquals("Interview", candidates.get(0).events().get(0).name());
        DescriptionCandidateDto record = candidates.stream().filter(candidate -> candidate.entity().iri().equals(EX + "r1")).findFirst().orElseThrow();
        assertTrue(reasonsOf(record).contains("SAME_BASE_NAME"));
        assertEquals("S3_2026-03-12.wav", record.reasons().get(0).detail());
        DescriptionCandidateDto event = candidates.stream().filter(candidate -> candidate.entity().iri().equals(EX + "e1")).findFirst().orElseThrow();
        assertEquals("SAME_FOLDER CLOSE_DATE", reasonsOf(event));
        assertTrue(candidates.stream().noneMatch(candidate -> candidate.entity().iri().equals(EX + "e2")));

        // the entities that describe the file already are not proposed
        assertTrue(candidatesFor("Sessions/S3/S3_2026-03-12.wav", DescriptionLevel.INSTANTIATION, null).stream().noneMatch(candidate -> candidate.entity().name().equals("sound")));
        // a transcription: the Record of its recording comes first
        assertEquals("NAMED_IN_FILE", candidatesFor("Sessions/S3/S3_2026-03-12.eaf", DescriptionLevel.RECORD_RESOURCE, null).get(0).reasons().get(0).reason().name());
    }

    @Test
    void theSearchReadsTheNamesOfTheParentsAndTheDates() {
        importTurtle("""
                ex:i1 a rico:Instantiation ; rico:name "a.wav" ; rico:isOrWasDigitalInstantiationOf ex:r1 . ex:r1 a rico:Record ; rico:name "Tale" ; rico:documents ex:e1 .
                ex:e1 a rico:Activity ; rico:name "Session 3" ; rico:date "2026-03-12" . ex:e2 a rico:Activity ; rico:name "Session 4" ; rico:date "2026-04-01" .""");
        List<DescriptionCandidateDto> results = candidatesFor("Notebooks/N1/page_001.tif", null, "Session 3");
        assertEquals("Session 3", results.get(0).entity().name());
        assertTrue(results.stream().anyMatch(result -> result.entity().iri().equals(EX + "i1")));
        List<DescriptionCandidateDto> eventsOfApril = descriptionCandidateService.findCandidates(new fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService.CandidateQuery(
                corpusIri, null, DescriptionLevel.EVENT, null, java.time.LocalDate.parse("2026-03-20"), null, null));
        assertEquals(List.of("Session 4"), eventsOfApril.stream().map(result -> result.entity().name()).toList());
    }
}
