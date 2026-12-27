package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.dtos.ReplaceInternalPartOfEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FileAssociationServiceTest extends FilesTestBase {

    private String corpusIri;

    @BeforeEach
    void createCorpus() throws IOException {
        writeFile("Sessions/S3/S3_001.mp4", "first part");
        writeFile("Sessions/S3/S3_002.mp4", "second part");
        writeFile("Notebooks/Notebook1/page_001.tif", "one");
        writeFile("Notebooks/Notebook1/page_002.tif", "two");
        writeFile("Notebooks/Notebook1/more/page_003.tif", "three");
        writeFile("Notebooks/Notebook1/.DS_Store", "hidden");
        corpusIri = defineCorpus().iri();
    }

    // ---- requests ----

    private static EntityChoiceDto created(String name) {
        return EntityChoiceDto.create(new NewEntityDto(null, name, null, null));
    }

    private static EntityChoiceDto existing(String localName) {
        return EntityChoiceDto.existing(EX + localName);
    }

    private FileAssociationRequest filesRequest(EntityChoiceDto instantiation, EntityChoiceDto recordResource, EntityChoiceDto event, String... relativePaths) {
        return new FileAssociationRequest(corpusIri, List.of(relativePaths), null, null, instantiation, recordResource, null, event, null, false, false, null, null);
    }

    private FileAssociationRequest folderRequest(FolderRole folderRole, String relativePath, EntityChoiceDto entity, String... excludedPaths) {
        boolean isInstantiation = folderRole == FolderRole.INSTANTIATION;
        return new FileAssociationRequest(corpusIri, List.of(relativePath), folderRole, List.of(excludedPaths), isInstantiation ? entity : null, isInstantiation ? null : entity,
                null, null, null, false, false, null, null);
    }

    private FileAssociationRequest moving(FileAssociationRequest request) {
        return new FileAssociationRequest(request.definedFolderIri(), request.relativePaths(), request.folderRole(), request.excludedRelativePaths(), request.instantiation(),
                request.recordResource(), null, null, null, true, false, null, null);
    }

    private ItemAssociationDto associationOf(String relativePath) {
        List<ItemAssociationDto> associations = folderItemService.getItemDetails(corpusIri, relativePath).item().associations();
        assertEquals(1, associations.size(), relativePath);
        return associations.get(0);
    }

    private boolean isAssociated(String relativePath) {
        return folderItemService.getItemDetails(corpusIri, relativePath).item().associationState() == AssociationState.ASSOCIATED;
    }

    private int internalStatementCount() {
        return count("GRAPH <urn:datasource:alpha_internal> { ?s ?p ?o }");
    }

    // ---- files (§2.2) ----

    @Test
    void severalFilesOfOneInstantiationWithTheirChain() {
        FileAssociationResultDto result = fileAssociationService.associate(new FileAssociationRequest(corpusIri, List.of("Sessions/S3/S3_001.mp4", "Sessions/S3/S3_002.mp4"), null, null,
                created("S3 (4K)"), created("Record S3"), null, EntityChoiceDto.create(new NewEntityDto(null, "Interview", "2026-03-12", null)), null, false, false, null, null), false);
        assertNotNull(result.changeId());
        assertEquals(2, result.associatedFileCount());
        assertEquals(List.of("Record S3", "S3 (4K)", "Interview"), result.createdEntities().stream().map(DescribedEntityDto::name).toList());

        assertTrue(ask("""
                GRAPH <urn:datasource:alpha_internal> {
                  ?inst a rico:Instantiation, premis:Representation ; rico:name "S3 (4K)" ; rico:isOrWasDigitalInstantiationOf ?record ; relSubType:inc ?f1, ?f2 ; dcterms:created ?created .
                  ?record a rico:Record ; rico:documents ?activity .
                  ?activity a rico:Activity ; rico:date "2026-03-12"^^xsd:date .
                  ?f1 a premis:File ; premis:originalName "S3_001.mp4" ; premis:size "10"^^xsd:nonNegativeInteger ; dcterms:format ?format ; premis:storedAt ?l1 .
                  ?l1 a premis:StorageLocation ; rdf:value "Sessions/S3/S3_001.mp4" ; dcterms:isPartOf <%s> .
                  ?f2 premis:originalName "S3_002.mp4" ; dcterms:format ?format .
                  ?format a dcterms:FileFormat ; rdfs:label "video/mp4" }""".formatted(corpusIri)));
        assertFalse(ask("?inst a rico:Instantiation, premis:File"));

        ItemAssociationDto association = associationOf("Sessions/S3/S3_002.mp4");
        assertEquals("S3 (4K)", association.describedEntity().name());
        assertEquals(2, association.fileRank());
        assertEquals("Record S3", association.recordResources().get(0).name());
        assertEquals("2026-03-12", association.events().get(0).date());
    }

    @Test
    void aFileIsAddedToAnInstantiationThenRemoved() {
        fileAssociationService.associate(filesRequest(created("S3"), created("Record S3"), null, "Sessions/S3/S3_001.mp4"), false);
        String instantiationIri = associationOf("Sessions/S3/S3_001.mp4").describedEntity().iri();
        FileAssociationResultDto added = fileAssociationService.associate(filesRequest(EntityChoiceDto.existing(instantiationIri), null, null, "Sessions/S3/S3_002.mp4"), false);
        assertTrue(added.createdEntities().isEmpty());
        assertEquals(2, associationOf("Sessions/S3/S3_001.mp4").fileCount());
        assertEquals(1, count("?r a rico:Record"));

        AssociationRemovalResultDto removal = fileAssociationService.removeAssociation(corpusIri, "Sessions/S3/S3_002.mp4", instantiationIri, false, false);
        assertEquals(1, removal.deletedFileEntityCount());
        assertFalse(isAssociated("Sessions/S3/S3_002.mp4"));
        assertFalse(ask("?l rdf:value \"Sessions/S3/S3_002.mp4\""));
        assertTrue(ask("<" + instantiationIri + "> a premis:Representation"));
        fileAssociationService.removeAssociation(corpusIri, "Sessions/S3/S3_001.mp4", null, false, false);
        assertFalse(ask("?i a premis:Representation"), "an instantiation without file");
        assertTrue(ask("<" + instantiationIri + "> a rico:Instantiation"), "the entity stays");
        assertTrue(Files.exists(corpus.resolve("Sessions/S3/S3_001.mp4")));
    }

    @Test
    void aFileIsMovedToAnotherInstantiationOnlyWhenAsked() {
        fileAssociationService.associate(filesRequest(created("First"), null, null, "Sessions/S3/S3_001.mp4"), false);
        String fileIri = associationOf("Sessions/S3/S3_001.mp4").fileIri();
        FileAssociationRequest secondRequest = filesRequest(created("Second"), null, null, "Sessions/S3/S3_001.mp4");
        int statementCount = internalStatementCount();
        assertThrows(ConflictException.class, () -> fileAssociationService.associate(secondRequest, false));
        assertEquals(statementCount, internalStatementCount(), "nothing is written by a refused change");

        assertEquals(1, fileAssociationService.associate(moving(secondRequest), false).movedFileCount());
        assertEquals("Second", associationOf("Sessions/S3/S3_001.mp4").describedEntity().name());
        assertEquals(fileIri, associationOf("Sessions/S3/S3_001.mp4").fileIri());
        assertFalse(ask("?i rico:name \"First\" ; a premis:Representation"));
    }

    @Test
    void anIdenticalCopyIsASecondLocationOfItsFile() throws IOException {
        writeFile("Backup/S3_001.mp4", "first part");
        writeFile("Other/S3_001.mp4", "FIRST PART");
        fileAssociationService.associate(filesRequest(created("S3"), null, null, "Sessions/S3/S3_001.mp4"), false);
        EntityChoiceDto instantiation = EntityChoiceDto.existing(associationOf("Sessions/S3/S3_001.mp4").describedEntity().iri());
        assertEquals(1, fileAssociationService.associate(filesRequest(instantiation, null, null, "Backup/S3_001.mp4"), false).identicalCopyCount());
        assertEquals(1, associationOf("Backup/S3_001.mp4").fileCount());
        assertEquals(0, fileAssociationService.associate(filesRequest(instantiation, null, null, "Other/S3_001.mp4"), false).identicalCopyCount(), "same size, other content");
        assertEquals(2, associationOf("Backup/S3_001.mp4").fileCount());

        Files.delete(corpus.resolve("Sessions/S3/S3_001.mp4"));
        fileIndexService.forgetIndexes();
        assertEquals(0, associationOf("Backup/S3_001.mp4").missingFileCount(), "the copy is there");
    }

    @Test
    void aDescribedFileIsKeptAndFoundAgain() {
        fileAssociationService.associate(filesRequest(created("S3"), null, null, "Sessions/S3/S3_001.mp4"), false);
        String fileIri = associationOf("Sessions/S3/S3_001.mp4").fileIri();
        importTurtle("<" + fileIri + "> dcterms:description \"sound missing at the end\" .");
        AssociationRemovalResultDto removal = fileAssociationService.removeAssociation(corpusIri, "Sessions/S3/S3_001.mp4", null, false, false);
        assertEquals(1, removal.keptDescribedFileCount());
        assertFalse(isAssociated("Sessions/S3/S3_001.mp4"));
        fileAssociationService.associate(filesRequest(created("S3 again"), null, null, "Sessions/S3/S3_001.mp4"), false);
        assertEquals(fileIri, associationOf("Sessions/S3/S3_001.mp4").fileIri());
    }

    @Test
    void refusesWhatDoesNotFit() {
        assertThrows(BadRequestException.class, () -> fileAssociationService.associate(filesRequest(created("X"), null, null, "Sessions/absent.mp4"), false));
        assertThrows(BadRequestException.class, () -> fileAssociationService.associate(filesRequest(created("X"), null, null, "../outside.mp4"), false));
        assertThrows(BadRequestException.class, () -> fileAssociationService.associate(filesRequest(null, created("X"), null, "Sessions/S3/S3_001.mp4"), false));
        assertThrows(BadRequestException.class, () -> fileAssociationService.associate(filesRequest(existing("unknown"), null, null, "Sessions/S3/S3_001.mp4"), false));
        importTurtle("ex:birth a rico:Event ; rico:name \"Birth\" .");
        FileAssociationRequest wrongProperty = new FileAssociationRequest(corpusIri, List.of("Sessions/S3/S3_001.mp4"), null, null, created("I"), created("R"), null, existing("birth"),
                RicoDescriptionTerms.DOCUMENTS.stringValue(), false, false, null, null);
        assertThrows(BadRequestException.class, () -> fileAssociationService.associate(wrongProperty, false));
        assertFalse(ask("?s a rico:Record"));
        fileAssociationService.associate(filesRequest(created("I"), created("R"), existing("birth"), "Sessions/S3/S3_001.mp4"), false);
        assertTrue(ask("?r a rico:Record ; rico:resultsOrResultedFrom ex:birth"), "the default property of an event that is not an activity");
    }

    // ---- folders (§2.4) ----

    @Test
    void aFolderIsAGroupOfRecords() {
        importTurtle("ex:record a rico:Record ; rico:title \"R\" ; dcterms:relation ex:something . ex:part a rico:RecordPart ; rico:title \"P\" .");
        fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "Sessions", created("All sessions")), false);
        fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "Sessions/S3", existing("record")), false);
        fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "Notebooks", existing("part")), false);
        fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "", created("The whole corpus")), false);
        assertTrue(ask("?set a rico:RecordSet ; rico:name \"All sessions\" ; dcterms:relation ?l . ?l rdf:value \"Sessions\" ; dcterms:isPartOf <" + corpusIri + ">"));
        assertTrue(ask("?set rico:name \"The whole corpus\" ; dcterms:relation <" + corpusIri + ">"), "the defined folder itself, without another location");
        assertFalse(ask("?set a rico:RecordSet, premis:Representation"));
        assertEquals("R", associationOf("Sessions/S3").describedEntity().name());
        assertEquals(FolderRole.RECORD_RESOURCE, associationOf("Notebooks").folderRole());
        assertFalse(isAssociated("Sessions/S3/S3_001.mp4"), "nothing is said about the files inside");

        fileAssociationService.removeAssociation(corpusIri, "Sessions/S3", EX + "record", false, false);
        assertTrue(ask("ex:record dcterms:relation ex:something"), "the other uses of dcterms:relation are left alone");
        assertFalse(ask("?l rdf:value \"Sessions/S3\""));
        fileAssociationService.removeAssociation(corpusIri, "", null, false, false);
        assertEquals(1, definedFolderService.listDefinedFolders().size(), "the defined folder is never deleted with an association");
    }

    @Test
    void aFolderIsOneInstantiationOfAllItsFiles() {
        FileAssociationResultDto result = fileAssociationService.associate(folderRequest(FolderRole.INSTANTIATION, "Notebooks/Notebook1", created("Notebook 1")), false);
        assertEquals(3, result.associatedFileCount(), "subfolders included, hidden files left out");
        assertEquals(1, result.associatedFolderCount());
        assertTrue(ask("?i rico:name \"Notebook 1\" ; dcterms:relation ?l ; relSubType:inc ?f . ?l rdf:value \"Notebooks/Notebook1\" . ?f premis:originalName \"page_003.tif\""));
        assertFalse(ask("?i a rico:Instantiation ; premis:storedAt ?l"), "the property of the Files only");
        assertEquals(FolderRole.INSTANTIATION, associationOf("Notebooks/Notebook1").folderRole());
        assertEquals("Notebook 1", associationOf("Notebooks/Notebook1/page_002.tif").describedEntity().name());
        assertEquals(3, associationOf("Notebooks/Notebook1").fileCount());
        assertThrows(ConflictException.class, () -> fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "Notebooks/Notebook1", created("Set")), false),
                "one role only");
    }

    @Test
    void theTypeOfTheEntitySaysWhatAFolderIs() throws IOException {
        importExternalTurtle("other", "ex:inst a rico:Instantiation ; rico:title \"Notebook\" ; dcterms:relation ex:notebook . ex:set a rico:RecordSet ; rico:title \"Session 3\" ; dcterms:relation ex:session .\n"
                + "ex:representation a premis:Representation ; dcterms:relation ex:sessions . ex:stored a rico:Instantiation, premis:Representation ; premis:storedAt ex:notebooks .\n"
                + locationTurtle("notebook", "Notebooks/Notebook1") + locationTurtle("session", "Sessions/S3") + locationTurtle("sessions", "Sessions") + locationTurtle("notebooks", "Notebooks"));
        folderScanService.scanAndWait(definedFolderStore.getDefinedFolder(corpusIri));
        assertEquals(FolderRole.INSTANTIATION, associationOf("Notebooks/Notebook1").folderRole());
        assertEquals(3, associationOf("Notebooks/Notebook1").notIncludedFileCount(), "an external source that does not list the files");
        assertEquals(FolderRole.RECORD_RESOURCE, associationOf("Sessions/S3").folderRole());
        assertEquals(FolderRole.INSTANTIATION, associationOf("Sessions").folderRole(), "a Representation without RiC-O type");
        assertFalse(isAssociated("Notebooks"), "premis:storedAt is for the Files");
    }

    private String locationTurtle(String localName, String relativePath) {
        return "ex:" + localName + " a premis:StorageLocation ; rdf:value \"" + relativePath + "\" ; dcterms:isPartOf <" + corpusIri + "> .\n";
    }

    @Test
    void anInstantiationIsARepresentationAsLongAsItHasAFileOrAFolder() {
        importTurtle("ex:inst a rico:Instantiation ; rico:title \"Notebook 1\" ; dcterms:relation ex:something .");
        fileAssociationService.associate(folderRequest(FolderRole.INSTANTIATION, "Notebooks/Notebook1", existing("inst"), "Notebooks/Notebook1/page_002.tif", "Notebooks/Notebook1/more/page_003.tif"), false);
        fileAssociationService.removeAssociation(corpusIri, "Notebooks/Notebook1/page_001.tif", null, false, false);
        assertFalse(ask("ex:inst relSubType:inc ?f"));
        assertTrue(ask("ex:inst a premis:Representation"), "it still has a folder");
        fileAssociationService.removeAssociation(corpusIri, "Notebooks/Notebook1", null, false, false);
        assertFalse(ask("ex:inst a premis:Representation"));
        assertTrue(ask("ex:inst dcterms:relation ex:something"));
    }

    @Test
    void aFileAddedLaterIsToAssociateAndRemovalAsksAboutTheFiles() throws IOException {
        fileAssociationService.associate(folderRequest(FolderRole.INSTANTIATION, "Notebooks/Notebook1", created("Notebook 1"), "Notebooks/Notebook1/page_002.tif"), false);
        assertFalse(isAssociated("Notebooks/Notebook1/page_002.tif"));
        writeFile("Notebooks/Notebook1/page_004.tif", "four");
        folderScanService.scanAndWait(definedFolderStore.getDefinedFolder(corpusIri));
        assertEquals(2, associationOf("Notebooks/Notebook1").notIncludedFileCount());

        String undoId = fileAssociationService.removeAssociation(corpusIri, "Notebooks/Notebook1", null, true, false).changeId();
        assertFalse(isAssociated("Notebooks/Notebook1"));
        assertTrue(isAssociated("Notebooks/Notebook1/page_001.tif"), "the folder alone");
        fileAssociationService.undoChange(undoId);
        AssociationRemovalResultDto removal = fileAssociationService.removeAssociation(corpusIri, "Notebooks/Notebook1", null, false, false);
        assertEquals(2, removal.deletedFileEntityCount());
        assertFalse(ask("?f a premis:File"));
        assertFalse(ask("?l dcterms:isPartOf <" + corpusIri + ">"));
    }

    @Test
    void aFolderWithAnUnreadablePartOrAFileDescribedElsewhereIsRefused() throws IOException {
        fileAssociationService.associate(filesRequest(created("Cover"), null, null, "Notebooks/Notebook1/page_001.tif"), false);
        FileAssociationRequest wholeFolder = folderRequest(FolderRole.INSTANTIATION, "Notebooks/Notebook1", created("Notebook 1"));
        assertThrows(ConflictException.class, () -> fileAssociationService.associate(wholeFolder, false));
        Assumptions.assumeTrue(corpus.getFileSystem().supportedFileAttributeViews().contains("posix"));
        var unreadableFolder = corpus.resolve("Notebooks/Notebook1/more");
        Files.setPosixFilePermissions(unreadableFolder, PosixFilePermissions.fromString("---------"));
        try {
            assertThrows(ConflictException.class, () -> fileAssociationService.associate(moving(wholeFolder), false));
        } finally {
            Files.setPosixFilePermissions(unreadableFolder, PosixFilePermissions.fromString("rwx------"));
        }
        assertEquals(3, fileAssociationService.associate(moving(wholeFolder), false).associatedFileCount());
    }

    // ---- external sources ----

    @Test
    void anEntityOfAnExternalSourceKeepsItsFilesAfterAResync() throws IOException {
        importExternalTurtle("lameta", "ex:inst a rico:Instantiation ; rico:title \"S3_001.mp4\" . ex:session a rico:RecordSet ; rico:title \"Session 3\" .");
        fileAssociationService.associate(filesRequest(existing("inst"), null, null, "Sessions/S3/S3_001.mp4"), false);
        fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "Sessions/S3", existing("session")), false);
        assertFalse(ask("GRAPH <urn:datasource:lameta> { ?s relSubType:inc ?f }"));
        assertEquals(2, count("GRAPH <urn:datasource:alpha_internal> { ex:inst ?p ?o FILTER(?p != dcterms:created) }"), "the type Representation and the file");
        synchronize("lameta");
        assertTrue(isAssociated("Sessions/S3/S3_001.mp4"));
        assertEquals("Session 3", associationOf("Sessions/S3").describedEntity().name());
    }

    @Test
    void whatAnExternalSourceAssociatesCannotBeRemoved() throws IOException {
        importExternalTurtle("other", "ex:inst a rico:Instantiation ; rico:title \"External\" . ex:file a premis:File ; relSubType:isi ex:inst ; premis:storedAt ex:location .\n"
                + "ex:location a premis:StorageLocation ; rdf:value \"Sessions/S3/S3_001.mp4\" ; dcterms:isPartOf <" + corpusIri + "> .");
        assertEquals("External", associationOf("Sessions/S3/S3_001.mp4").describedEntity().name(), "isi is read");
        assertThrows(ConflictException.class, () -> fileAssociationService.removeAssociation(corpusIri, "Sessions/S3/S3_001.mp4", null, false, false));
        FileAssociationResultDto result = fileAssociationService.associate(filesRequest(created("Mine"), null, null, "Sessions/S3/S3_001.mp4"), false);
        assertEquals(1, result.warnings().size());
        assertEquals(0, count("GRAPH <urn:datasource:alpha_internal> { ?f a premis:File }"), "the File of the source is reused");
        List<ItemAssociationDto> associations = folderItemService.getItemDetails(corpusIri, "Sessions/S3/S3_001.mp4").item().associations();
        assertEquals(List.of("Mine", "External"), associations.stream().map(association -> association.describedEntity().name()).toList());
    }

    // ---- dry run, undo, deletion ----

    @Test
    void aDryRunWritesNothingAndUndoRestoresEverything() {
        int statementCount = internalStatementCount();
        FileAssociationRequest request = filesRequest(created("S3"), created("Record S3"), null, "Sessions/S3/S3_001.mp4", "Sessions/S3/S3_002.mp4");
        FileAssociationResultDto dryRun = fileAssociationService.associate(request, true);
        assertNull(dryRun.changeId());
        assertEquals(2, dryRun.createdEntities().size());
        assertNull(dryRun.createdEntities().get(0).iri());
        assertEquals(statementCount, internalStatementCount());

        String changeId = fileAssociationService.associate(request, false).changeId();
        fileAssociationService.undoChange(changeId);
        assertEquals(statementCount, internalStatementCount());
        assertThrows(NotFoundException.class, () -> fileAssociationService.undoChange(changeId));
    }

    @Test
    void undoIsRefusedOnceACreatedEntityIsUsed() {
        FileAssociationResultDto result = fileAssociationService.associate(filesRequest(created("S3"), created("Record S3"), null, "Sessions/S3/S3_001.mp4"), false);
        String recordIri = result.createdEntities().get(0).iri();
        importTurtle("ex:set a rico:RecordSet ; rico:includesOrIncluded <" + recordIri + "> .");
        assertThrows(ConflictException.class, () -> fileAssociationService.undoChange(result.changeId()));
        assertTrue(isAssociated("Sessions/S3/S3_001.mp4"));
    }

    @Test
    void checksumsComeLaterAndAreUndoneWithTheRest() throws Exception {
        filesSettingsStore.saveFilesSettings(new FilesSettingsDto(null, Set.of(TechnicalPropertyKind.CHECKSUM), null, null, null));
        int statementCount = internalStatementCount();
        String changeId = fileAssociationService.associate(filesRequest(created("S3"), null, null, "Notebooks/Notebook1/page_001.tif"), false).changeId();
        fileChecksumService.waitForChecksums();
        // echo -n one | shasum -a 256
        assertTrue(ask("?f premis:fixity ?x . ?x a premis:Fixity, <http://id.loc.gov/vocabulary/preservation/cryptographicHashFunctions/sha256> ; rdf:value "
                + "\"7692c3ad3540bb803c020b3aee66cd8887123234ea0c6e7143c0add73ff431ed\""));
        fileAssociationService.undoChange(changeId);
        assertEquals(statementCount, internalStatementCount());
    }

    @Test
    void deletingAnInstantiationDeletesTheFilesOnlyItHad() {
        fileAssociationService.associate(filesRequest(created("S3"), null, null, "Sessions/S3/S3_001.mp4", "Sessions/S3/S3_002.mp4"), false);
        importTurtle("<" + associationOf("Sessions/S3/S3_002.mp4").fileIri() + "> dcterms:description \"my note\" .");
        assertThrows(ConflictException.class, () -> entityService.deleteEntityFromInternalSource(corpusIri), "a defined folder that has files");
        entityService.deleteEntityFromInternalSource(associationOf("Sessions/S3/S3_001.mp4").describedEntity().iri());
        fileIndexService.forgetIndexes();
        assertEquals(1, count("?f a premis:File"), "the file described by the user");
        assertEquals(1, count("?l dcterms:isPartOf <" + corpusIri + ">"));
        assertFalse(isAssociated("Sessions/S3/S3_002.mp4"));
    }

    @Test
    void savingAnInstantiationKeepsItsFiles() {
        fileAssociationService.associate(filesRequest(created("S3"), null, null, "Sessions/S3/S3_001.mp4"), false);
        String instantiationIri = associationOf("Sessions/S3/S3_001.mp4").describedEntity().iri();
        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        request.typeIris = entityService.getEntity(instantiationIri).types.stream().map(type -> type.iri).toList();
        request.properties = List.of(literalProperty(RicoDescriptionTerms.NAME.stringValue(), "Renamed"));
        entityService.replaceInternalPartOfEntity(instantiationIri, request);
        fileIndexService.forgetIndexes();
        assertEquals("Renamed", associationOf("Sessions/S3/S3_001.mp4").describedEntity().name());
    }

    // ---- relinking ----

    @Test
    void aRenamedFolderIsRelinkedWithEverythingInIt() throws IOException {
        fileAssociationService.associate(filesRequest(created("S3"), null, null, "Sessions/S3/S3_001.mp4", "Sessions/S3/S3_002.mp4"), false);
        fileAssociationService.associate(folderRequest(FolderRole.RECORD_RESOURCE, "Sessions/S3", created("Session 3")), false);
        Files.move(corpus.resolve("Sessions/S3"), corpus.resolve("Sessions/S03"));
        folderScanService.scanAndWait(definedFolderStore.getDefinedFolder(corpusIri));
        RelinkRequest request = new RelinkRequest(corpusIri, "Sessions/S3", null, "Sessions/S03");
        RelinkResultDto dryRun = fileAssociationService.relink(request, true);
        assertEquals(3, dryRun.pathCount());
        assertEquals(3, dryRun.foundFileCount());
        assertThrows(BadRequestException.class, () -> fileAssociationService.relink(new RelinkRequest(corpusIri, "Sessions/S3", null, "Nowhere"), false));
        String changeId = fileAssociationService.relink(request, false).changeId();
        assertEquals("S3", associationOf("Sessions/S03/S3_002.mp4").describedEntity().name());
        assertEquals("Session 3", associationOf("Sessions/S03").describedEntity().name());
        fileAssociationService.undoChange(changeId);
        assertTrue(ask("?l rdf:value \"Sessions/S3/S3_001.mp4\""));
    }

    @Test
    void theTechnicalPropertiesAreUpdatedOnRequest() throws IOException {
        fileAssociationService.associate(filesRequest(created("S3"), null, null, "Sessions/S3/S3_001.mp4"), false);
        writeFile("Sessions/S3/S3_001.mp4", "cut again, longer");
        folderScanService.scanAndWait(definedFolderStore.getDefinedFolder(corpusIri));
        assertEquals(FileIntegrity.ALTERED, folderItemService.getItemDetails(corpusIri, "Sessions/S3/S3_001.mp4").item().integrity());
        TechnicalPropertiesUpdateDto update = fileAssociationService.updateTechnicalProperties(new TechnicalPropertiesUpdateRequest(corpusIri, List.of("Sessions/S3/S3_001.mp4", "Sessions/S3/S3_002.mp4")));
        assertEquals(1, update.updatedFileCount());
        assertEquals(List.of("Sessions/S3/S3_002.mp4"), update.skippedPaths());
        assertEquals(1, count("?f premis:size ?size"));
        assertEquals(FileIntegrity.NOT_CHECKED, folderItemService.getItemDetails(corpusIri, "Sessions/S3/S3_001.mp4").item().integrity());
    }
}
