package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.services.InternalDataSourceTurtleService;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DefinedFolderServiceTest extends FilesTestBase {

    private static final DefinedFolderSettingsDto SETTINGS = new DefinedFolderSettingsDto(false, Set.of(MediaKind.AUDIO), List.of("*.wav"), List.of("tmp/", "*.bak"),
            true, true, FileNameDateFormat.YYMMDD);

    /** One instantiation of one file, in the defined folder. */
    private void importInstantiationIn(String definedFolderIri, String relativePath) {
        importTurtle("ex:inst a rico:Instantiation, premis:Representation ; relSubType:inc ex:file . ex:file a premis:File ; premis:storedAt ex:location .\n"
                + "ex:location a premis:StorageLocation ; rdf:value \"" + relativePath + "\" ; dcterms:isPartOf <" + definedFolderIri + "> .\n"
                + "ex:set a rico:RecordSet ; dcterms:relation <" + definedFolderIri + "> .");
    }

    private String exportedTurtle() throws Exception {
        ByteArrayOutputStream turtle = new ByteArrayOutputStream();
        new InternalDataSourceTurtleService(dataSourceService, events::add).writeInternalDataSourceAsTurtle(turtle);
        return turtle.toString(StandardCharsets.UTF_8);
    }

    @Test
    void theNameIsInTheDataAndThePathIsNot() throws Exception {
        DefinedFolderDto folder = definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest(" MyCorpus ", corpus.toString(), SETTINGS));
        assertEquals("MyCorpus", folder.name());
        assertEquals(DataSourceKind.INTERNAL, folder.dataSourceKind());
        assertEquals(FolderAvailability.AVAILABLE, folder.availability());
        assertEquals(SETTINGS, folder.settings());
        assertTrue(folder.iri().startsWith("http://ex.org/alpha/StorageLocation/"));

        String turtle = exportedTurtle();
        assertTrue(turtle.contains("MyCorpus"));
        assertFalse(turtle.contains(corpus.toString()));
        assertFalse(turtle.contains("DefinedFolder"));
        assertTrue(entityService.getEntity(folder.iri()).properties.stream().noneMatch(property -> property.predicateIri.equals(PremisTerms.VALUE.stringValue())));
    }

    @Test
    void namesAreUniqueIgnoringCaseAndPathsAbsolute() {
        defineCorpus();
        assertThrows(ConflictException.class, () -> definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest("mycorpus", corpus.toString(), null)));
        assertThrows(BadRequestException.class, () -> definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest("Other", "relative/path", null)));
        assertThrows(BadRequestException.class, () -> definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest(" ", corpus.toString(), null)));
    }

    @Test
    void renamingAFolderOrTheProjectKeepsItsIriAndItsPath() throws Exception {
        DefinedFolderDto folder = defineCorpus();
        DefinedFolderDto renamed = definedFolderService.updateDefinedFolder(folder.iri(), new UpdateDefinedFolderRequest("Field disk", SETTINGS));
        assertEquals(folder.iri(), renamed.iri());
        assertEquals("Field disk", renamed.name());
        assertEquals(folder.rootPath(), renamed.rootPath());

        projectService.updateProject("alpha", "beta", null);
        fileIndexService.forgetIndexes();
        DefinedFolderDto afterProjectRename = definedFolderService.getDefinedFolder(folder.iri());
        assertEquals(folder.rootPath(), afterProjectRename.rootPath());
        assertEquals(SETTINGS, afterProjectRename.settings());
    }

    @Test
    void anUnavailableFolderCanOnlyBeRelocatedOrDeleted() throws Exception {
        DefinedFolderDto folder = defineCorpus();
        writeFile("Sessions/S3.wav", "sound");
        importInstantiationIn(folder.iri(), "Sessions/S3.wav");
        Path movedCorpus = dataDirectory.resolve("disk/moved");
        Files.move(corpus, movedCorpus);

        assertEquals(FolderAvailability.NOT_FOUND, definedFolderService.getDefinedFolder(folder.iri()).availability());
        assertThrows(ConflictException.class, () -> definedFolderService.updateDefinedFolder(folder.iri(), new UpdateDefinedFolderRequest("X", null)));
        RootPathCheckDto check = definedFolderService.checkRootPath(folder.iri(), movedCorpus.toString());
        assertEquals(1, check.associatedFileCount());
        assertEquals(1, check.foundFileCount());
        RootPathCheckDto wrongCheck = definedFolderService.checkRootPath(folder.iri(), dataDirectory.toString());
        assertEquals(0, wrongCheck.foundFileCount());
        assertEquals(List.of("Sessions/S3.wav"), wrongCheck.missingFileExamples());
        assertEquals(FolderAvailability.AVAILABLE, definedFolderService.locateDefinedFolder(folder.iri(), movedCorpus.toString()).availability());
    }

    @Test
    void deletingAFolderInUseMakesItAFolderToLocate() throws Exception {
        DefinedFolderDto folder = defineCorpus();
        importInstantiationIn(folder.iri(), "S3.wav");

        DefinedFolderDeletionDto dryRun = definedFolderService.deleteDefinedFolder(folder.iri(), true);
        assertEquals(new DefinedFolderDeletionDto(1, 1, 1, 0, 0, List.of(), false), dryRun);
        assertEquals(folder.rootPath(), definedFolderService.getDefinedFolder(folder.iri()).rootPath());

        definedFolderService.deleteDefinedFolder(folder.iri(), false);
        DefinedFolderDto folderToLocate = definedFolderService.listDefinedFolders().get(0);
        assertEquals(FolderAvailability.NOT_LOCATED, folderToLocate.availability());
        assertNull(folderToLocate.rootPath());
        assertEquals(1, folderToLocate.associatedFileCount());
        assertEquals(folder.rootPath(), definedFolderService.locateDefinedFolder(folder.iri(), corpus.toString()).rootPath());
    }

    @Test
    void deletingAnUnusedFolderDeletesItsEntity() {
        DefinedFolderDto folder = defineCorpus();
        assertTrue(definedFolderService.deleteDefinedFolder(folder.iri(), false).isEntityDeleted());
        assertTrue(definedFolderService.listDefinedFolders().isEmpty());
        assertFalse(ask("<" + folder.iri() + "> ?p ?o"));
    }

    @Test
    void aFolderNamedInTheDataWithoutPathIsToLocate() {
        importTurtle("ex:folder a premis:StorageLocation ; rdfs:label \"Kakabe\" . ex:shelf a premis:StorageLocation ; rdfs:label \"Shelf 3\" .\n"
                + "ex:location a premis:StorageLocation ; rdf:value \"a.wav\" ; dcterms:isPartOf ex:folder . ex:file a premis:File ; premis:storedAt ex:location .\n"
                + "ex:chapter dcterms:isPartOf ex:book .");
        List<DefinedFolderDto> folders = definedFolderService.listDefinedFolders();
        assertEquals(List.of("Kakabe"), folders.stream().map(DefinedFolderDto::name).toList());
        assertEquals(FolderAvailability.NOT_LOCATED, folders.get(0).availability());
        assertEquals(0, folders.get(0).associatedFileCount(), "a File that no Instantiation includes is not an association");
    }

    @Test
    void warnsAboutOverlappingFolders() throws Exception {
        DefinedFolderDto corpusFolder = defineCorpus();
        Path sessions = Files.createDirectories(corpus.resolve("Sessions"));
        DefinedFolderDto sessionsFolder = definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest("Sessions", sessions.toString(), null));
        assertEquals(List.of("Inside MyCorpus: its files are in both."), sessionsFolder.warnings());
        assertEquals(List.of("Contains Sessions: its files are in both."), definedFolderService.getDefinedFolder(corpusFolder.iri()).warnings());
    }

    @Test
    void previewsUnsavedSettings() throws Exception {
        writeFile("a.wav", "x");
        writeFile("b.bak", "x");
        writeFile("tmp/c.wav", "x");
        FolderFilterPreviewDto preview = definedFolderService.previewFilter(new FolderFilterPreviewRequest(corpus.toString(),
                new DefinedFolderSettingsDto(true, null, null, List.of("tmp/", "*.bak", " "), false, false, null)));
        assertEquals(1, preview.includedFileCount());
        assertEquals(1, preview.leftOutFileCount());
        assertEquals(1, preview.leftOutFolderCount());
        assertEquals(List.of("*.bak", "tmp/"), preview.excludedItems().stream().map(ExcludedItemsDto::pattern).sorted().toList());
    }
}
