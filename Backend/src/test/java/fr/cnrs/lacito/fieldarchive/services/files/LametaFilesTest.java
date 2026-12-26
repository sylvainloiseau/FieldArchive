package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService.CandidateQuery;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The files of a lameta project imported by its plugin, which gives their paths as identifiers. */
class LametaFilesTest extends FilesTestBase {

    private String folderIri;

    @BeforeEach
    void importTest2() throws Exception {
        Path lametaProject = Path.of(LametaFilesTest.class.getResource("/importer/lameta/Test2").toURI());
        // the plugins copied by the build
        ImporterRegistry registry = new ImporterRegistry(Path.of("target", "ricImporterPlugins"), dataDirectory.resolve("no-plugins"));
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName("lameta-src");
        request.setImporterId("lameta");
        request.setSourceLocation(lametaProject.toString());
        new DataSourceService(projectService, registry, events::add).createExternalDataSource(request, null);
        fileIndexService.forgetIndexes();
        folderIri = definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest("Test2", lametaProject.toString(), null)).iri();
        scanCorpus(folderIri);
    }

    @Test
    void theRecordingsOfTheSessionsAreSureSuggestions() {
        List<SureSuggestionDto> suggestions = sureSuggestionService.listSureSuggestions(folderIri);
        assertTrue(suggestions.stream().anyMatch(suggestion -> suggestion.relativePaths().equals(List.of("Sessions/Session1/131109_03.WAV"))));
        FileAssociationResultDto result = sureSuggestionService.acceptSureSuggestions(new AcceptSureSuggestionsRequest(folderIri, suggestions.stream().map(SureSuggestionDto::suggestionId).toList()), false);
        assertTrue(result.createdEntities().isEmpty(), "the source has the instantiations already");
        ItemAssociationDto association = folderItemService.getItemDetails(folderIri, "Sessions/Session1/131109_03.WAV").item().associations().get(0);
        assertEquals("lameta-src", association.describedEntity().dataSourceShortName());
        assertFalse(association.recordResources().isEmpty());
    }

    @Test
    void theCandidatesOfARecording() {
        List<DescriptionCandidateDto> candidates = descriptionCandidateService.findCandidates(new CandidateQuery(folderIri, "Sessions/Session3/131111_03_Source.WAV", null, null, null, null, null));
        assertEquals(DescriptionLevel.INSTANTIATION, candidates.get(0).entity().level());
        assertEquals(CandidateReason.SAME_PATH, candidates.get(0).reasons().get(0).reason());
    }
}
