package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceDto;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.BackupService;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService.ImportParameters;
import fr.cnrs.lacito.fieldarchive.services.RicoOntologyGraphService;
import fr.cnrs.lacito.fieldarchive.services.RicoOntologyModel;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The files of a lameta project, imported from a defined folder by its plugin. */
class LametaFilesTest extends FilesTestBase {

    private static final String RECORDING = "Sessions/Session1/131109_03.WAV";

    private DataSourceService lametaDataSourceService;
    private String folderIri;

    @BeforeEach
    void defineACopyOfTest2() throws Exception {
        Path lametaProject = Path.of(LametaFilesTest.class.getResource("/importer/lameta/Test2").toURI());
        try (var paths = Files.walk(lametaProject)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                Path copy = corpus.resolve(lametaProject.relativize(path).toString());
                Files.createDirectories(copy.getParent());
                Files.copy(path, copy);
            }
        }
        // the plugins copied by the build
        ImporterRegistry registry = new ImporterRegistry(Path.of("target", "ricImporterPlugins"), dataDirectory.resolve("no-plugins"));
        lametaDataSourceService = new DataSourceService(projectService, registry, events::add);
        folderIri = definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest("Test2", corpus.toString(), null)).iri();
    }

    private void importLametaSource() {
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName("lameta-src");
        request.setImporterId("lameta");
        request.setDefinedFolderIri(folderIri);
        lametaDataSourceService.createExternalDataSource(request, null);
        fileIndexService.forgetIndexes();
        scanCorpus(folderIri);
    }

    private FolderItemDto itemAt(String relativePath) {
        return folderItemService.getItemDetails(folderIri, relativePath).item();
    }

    @Test
    void everyFileAndFolderIsAssociatedByTheImport() throws IOException {
        importLametaSource();
        try (var paths = Files.walk(corpus)) {
            for (Path path : paths.toList()) {
                String relativePath = RelativePath.normalize(corpus.relativize(path).toString().replace('\\', '/'));
                // what lameta writes about the files, and a file that lameta does not know
                boolean isDescribed = !relativePath.matches(".*\\.(meta|session|person|sprj)") && !relativePath.equals("OtherDocuments/idees.txt");
                if (relativePath.isEmpty() || !isDescribed) continue;
                List<ItemAssociationDto> associations = itemAt(relativePath).associations();
                assertEquals(1, associations.size(), relativePath);
                assertEquals("lameta-src", associations.get(0).dataSourceShortName(), relativePath);
                assertEquals(Files.isDirectory(path) ? DescriptionLevel.RECORD_RESOURCE : DescriptionLevel.INSTANTIATION, associations.get(0).describedEntity().level(), relativePath);
            }
        }
        assertFalse(itemAt(RECORDING).associations().get(0).recordResources().isEmpty());
        assertTrue(ask("?project a rico:RecordSet ; dcterms:relation <" + folderIri + ">"), "the folder is that of the project");
        assertTrue(sureSuggestionService.listSureSuggestions(folderIri).isEmpty(), "nothing is left to accept");
        assertEquals(List.of(folderIri), definedFolderService.listDefinedFolders().stream().map(DefinedFolderDto::iri).toList(), "nor to locate");
        assertEquals(0, count("GRAPH ?g { ?s ?p ?o } FILTER (isLiteral(?o) && CONTAINS(STR(?o), \"" + corpus + "\") && ?g = <urn:datasource:lameta-src>)"));
    }

    @Test
    void aTranscriptionIsLinkedToItsRecording() throws IOException {
        writeFile("Sessions/Session1/131109_03.eaf", "<?xml version=\"1.0\"?><ANNOTATION_DOCUMENT/>");
        importLametaSource();
        String recordingRecordIri = itemAt(RECORDING).associations().get(0).recordResources().get(0).iri();
        DescribedEntityDto transcriptionRecord = itemAt("Sessions/Session1/131109_03.eaf").associations().get(0).recordResources().get(0);
        assertEquals("Elan transcription of 131109_03", transcriptionRecord.name());
        assertTrue(ask("<" + transcriptionRecord.iri() + "> rico:hasGeneticLinkToRecordResource <" + recordingRecordIri + ">"));
    }

    /** The internal source already has a File for the path, accepted from a suggestion before the source described its files. */
    @Test
    void aFileAssociatedBeforeTheImportStillHasOneInstantiation() {
        importLametaSource();
        String instantiationIri = itemAt(RECORDING).associations().get(0).describedEntity().iri();
        importTurtle("<" + instantiationIri + "> a premis:Representation ; relSubType:inc ex:file . ex:file a premis:File ; premis:storedAt ex:location .\n"
                + "ex:location a premis:StorageLocation ; rdf:value \"" + RECORDING + "\" ; dcterms:isPartOf <" + folderIri + "> .");

        List<ItemAssociationDto> associations = itemAt(RECORDING).associations();
        assertEquals(1, associations.size());
        assertEquals(instantiationIri, associations.get(0).describedEntity().iri());
        assertEquals(EX + "file", associations.get(0).fileIri());
        assertEquals(DataSourceKind.INTERNAL, associations.get(0).dataSourceKind());
        assertEquals(1, associations.get(0).fileCount());
        assertEquals(1, associations.get(0).fileRank());
        assertEquals(1, folderItemService.listFilesOfEntity(instantiationIri, 0, 50).fileCount());

        lametaDataSourceService.synchronizeExternalDataSource("lameta-src", new ImportParameters(null, null, null, null, null, null));
        fileIndexService.forgetIndexes();
        assertTrue(ask("<" + instantiationIri + "> relSubType:inc ex:file"), "a sync changes nothing internal");

        // removed here, the association of the source remains, and cannot be removed
        fileAssociationService.removeAssociation(folderIri, RECORDING, null, false, false);
        fileIndexService.forgetIndexes();
        assertEquals(DataSourceKind.EXTERNAL, itemAt(RECORDING).associations().get(0).dataSourceKind());
        assertThrows(ConflictException.class, () -> fileAssociationService.removeAssociation(folderIri, RECORDING, null, false, false));
    }

    @Test
    void aFolderUsedByTheSourceOnlyIsNotDeleted() {
        importLametaSource();
        ConflictException conflict = assertThrows(ConflictException.class, () -> entityService.deleteEntityFromInternalSource(folderIri));
        assertTrue(conflict.getMessage().contains("lameta-src"), conflict.getMessage());

        DefinedFolderDeletionDto deletion = definedFolderService.deleteDefinedFolder(folderIri, false);
        assertEquals(List.of("lameta-src"), deletion.importedDataSourceNames());
        assertFalse(deletion.isEntityDeleted());
        assertEquals(FolderAvailability.NOT_LOCATED, definedFolderService.getDefinedFolder(folderIri).availability());
        DataSourceDto source = lametaDataSourceService.getDataSource("lameta-src");
        assertEquals("Test2", source.definedFolderName);
        assertNull(source.sourceLocation);

        // located again, then without the source: the folder of the user stays, and can be deleted
        definedFolderService.locateDefinedFolder(folderIri, corpus.toString());
        lametaDataSourceService.deleteDataSource("lameta-src");
        fileIndexService.forgetIndexes();
        assertEquals(FolderAvailability.AVAILABLE, definedFolderService.getDefinedFolder(folderIri).availability());
        assertTrue(definedFolderService.deleteDefinedFolder(folderIri, false).isEntityDeleted());
    }

    @Test
    void aFolderOfFilesOfAnotherSourceIsNotDeletedFromTheEditor() throws IOException {
        importExternalTurtle("files", "ex:file a premis:File ; premis:storedAt ex:location . ex:location a premis:StorageLocation ; rdf:value \"a.wav\" ; dcterms:isPartOf <" + folderIri + "> .");
        assertThrows(ConflictException.class, () -> entityService.deleteEntityFromInternalSource(folderIri));
    }

    @Test
    void aRestoredSourceKnowsItsFolder() throws Exception {
        importLametaSource();
        BackupService backupService = new BackupService(projectService, dataSourceService, new RicoOntologyGraphService(new RicoOntologyModel()), List.of(), events::add);
        ByteArrayOutputStream backupZip = new ByteArrayOutputStream();
        backupService.writeBackupZip(backupZip);
        projectService.deleteProject("alpha");
        backupService.restoreBackupZip(new ByteArrayInputStream(backupZip.toByteArray()));
        fileIndexService.forgetIndexes();

        assertEquals(folderIri, lametaDataSourceService.getDataSource("lameta-src").definedFolderIri);
        assertEquals(List.of("Test2"), definedFolderService.listDefinedFolders().stream().map(DefinedFolderDto::name).toList());
        lametaDataSourceService.synchronizeExternalDataSource("lameta-src", new ImportParameters(null, null, null, null, null, null));
        fileIndexService.forgetIndexes();
        scanCorpus(folderIri);
        assertEquals(1, itemAt(RECORDING).associations().size());

        // on another computer, the folder has no path until it is located: it is still a folder, though nothing is in it
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.clear(connection.getValueFactory().createIRI("urn:datasource:lameta-src"));
        }
        definedFolderService.deleteDefinedFolder(folderIri, false);
        fileIndexService.forgetIndexes();
        assertEquals(FolderAvailability.NOT_LOCATED, definedFolderService.getDefinedFolder(folderIri).availability());
    }
}
