package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.services.files.FolderItemQuery.SortKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FolderItemServiceTest extends FilesTestBase {

    private String corpusIri;

    @BeforeEach
    void describeACorpus() throws IOException {
        writeFile("Sessions/S3/S3_1.mp4", "aa");
        writeFile("Sessions/S3/S3_2.mp4", "bbbb");
        writeFile("Sessions/S3/S3.eaf", "c");
        writeFile("Sessions/S10/S10.wav", "d");
        writeFile("photo.jpg", "e");
        corpusIri = defineCorpus().iri();
        importTurtle(locationTurtle("l1", "Sessions/S3/S3_1.mp4") + locationTurtle("l2", "Sessions/S3/S3_2.mp4") + locationTurtle("lost", "Old/gone.wav") + locationTurtle("folder", "Sessions/S3") + """
                ex:f1 a premis:File ; premis:originalName "S3_1.mp4" ; premis:storedAt ex:l1 ; premis:size 2 .
                ex:f2 a premis:File ; premis:originalName "S3_2.mp4" ; premis:storedAt ex:l2 ; premis:size 99 .
                ex:f3 a premis:File ; premis:storedAt ex:lost .
                ex:movie a rico:Instantiation, premis:Representation ; rico:title "Film of session 3" ; relSubType:inc ex:f1, ex:f2 ; rico:isOrWasDigitalInstantiationOf ex:record .
                ex:lostSound a rico:Instantiation ; rico:title "Lost" ; relSubType:inc ex:f3 .
                ex:record a rico:Record ; rico:title "Session 3" ; rico:documents ex:interview ; dcterms:relation ex:folder .
                ex:interview a rico:Activity ; rico:name "Interview" .
                """);
        folderScanService.scanAndWait(definedFolderStore.getDefinedFolder(corpusIri));
    }

    private String locationTurtle(String localName, String relativePath) {
        return "ex:" + localName + " a premis:StorageLocation ; rdf:value \"" + relativePath + "\" ; dcterms:isPartOf <" + corpusIri + "> .\n";
    }

    private FolderItemQuery query(FolderItemView view, String parent, AssociationState state, FolderItemKind kind, String nameText) {
        return new FolderItemQuery(corpusIri, view, parent, state, kind, null, null, null, null, null, null, nameText, null, null, null, null);
    }

    private static List<String> pathsOf(FolderItemPageDto page) {
        return page.items().stream().map(FolderItemDto::relativePath).toList();
    }

    @Test
    void showsTheContentOfAFolderWithItsChain() {
        FolderItemPageDto page = folderItemService.listItems(query(FolderItemView.TREE, "Sessions/S3", null, null, null));
        assertEquals(List.of("Sessions/S3/S3.eaf", "Sessions/S3/S3_1.mp4", "Sessions/S3/S3_2.mp4"), pathsOf(page));
        FolderItemDto secondPart = page.items().get(2);
        assertEquals(AssociationState.ASSOCIATED, secondPart.associationState());
        assertEquals(FileIntegrity.ALTERED, secondPart.integrity(), "the recorded size differs");
        assertEquals(FileIntegrity.NOT_CHECKED, page.items().get(1).integrity());
        ItemAssociationDto association = secondPart.associations().get(0);
        assertEquals("Film of session 3", association.describedEntity().name());
        assertEquals(List.of("Session 3"), association.recordResources().stream().map(DescribedEntityDto::name).toList());
        assertEquals(List.of("Interview"), association.events().stream().map(DescribedEntityDto::name).toList());
        assertEquals(2, association.fileRank());
        assertEquals(2, association.fileCount());

        FolderItemDto sessionFolder = folderItemService.listItems(query(FolderItemView.TREE, "Sessions", null, null, null)).items().get(0);
        assertEquals("S3", sessionFolder.name());
        assertEquals("Session 3", sessionFolder.associations().get(0).describedEntity().name());
        assertEquals(FolderRole.RECORD_RESOURCE, sessionFolder.associations().get(0).folderRole());
        assertEquals(1, sessionFolder.fileCountToAssociate());
    }

    @Test
    void countsAndFiltersByState() {
        FolderItemPageDto page = folderItemService.listItems(query(FolderItemView.LIST, null, AssociationState.NOT_ASSOCIATED, FolderItemKind.FILE, null));
        assertEquals(new FolderItemCountsDto(3, 2, 1, 5), page.counts());
        assertEquals(List.of("photo.jpg", "Sessions/S3/S3.eaf", "Sessions/S10/S10.wav"), pathsOf(page));
        assertEquals(Map.of("mp4", 2, "eaf", 1, "wav", 1, "jpg", 1), page.fileCountByExtension());
        FolderItemPageDto tree = folderItemService.listItems(query(FolderItemView.TREE, "Sessions", AssociationState.NOT_ASSOCIATED, FolderItemKind.FILE, null));
        assertEquals(List.of("Sessions/S3", "Sessions/S10"), pathsOf(tree), "the parents of the files to associate");
        assertEquals(1, tree.items().get(0).matchingFileCount());
    }

    @Test
    void findsByNameKindAndSorts() {
        assertEquals(List.of("Sessions/S3/S3_1.mp4", "Sessions/S3/S3_2.mp4"), pathsOf(folderItemService.listItems(query(FolderItemView.LIST, null, null, null, "s3_"))));
        assertEquals(List.of("Sessions/S10/S10.wav"), pathsOf(folderItemService.listItems(query(FolderItemView.LIST, null, null, null, "*.wav"))));
        FolderItemQuery videosBySize = new FolderItemQuery(corpusIri, FolderItemView.LIST, null, null, null, List.of(MediaKind.VIDEO), null, null, null, null, null, null, SortKey.SIZE, true, 0, 1);
        FolderItemPageDto page = folderItemService.listItems(videosBySize);
        assertEquals(List.of("Sessions/S3/S3_2.mp4"), pathsOf(page));
        assertEquals(2, page.totalCount());
    }

    @Test
    void missingFilesAreUnderTheirMissingFolder() throws IOException {
        FolderItemPageDto top = folderItemService.listItems(query(FolderItemView.TREE, "", AssociationState.MISSING, null, null));
        assertEquals(List.of("Old"), pathsOf(top));
        assertEquals(1, top.items().get(0).matchingFileCount());
        FolderItemPageDto inside = folderItemService.listItems(query(FolderItemView.TREE, "Old", AssociationState.MISSING, null, null));
        assertEquals(List.of("Old/gone.wav"), pathsOf(inside));
        assertEquals("Lost", inside.items().get(0).associations().get(0).describedEntity().name());

        Files.move(corpus, dataDirectory.resolve("disk/away"));
        assertTrue(folderItemService.listItems(query(FolderItemView.TREE, "", AssociationState.MISSING, null, null)).items().isEmpty(),
                "nothing is missing in a folder that is not available");
    }

    @Test
    void givesOneItemWithItsDates() {
        FolderItemDetailsDto details = folderItemService.getItemDetails(corpusIri, "Sessions/S3/S3_1.mp4");
        assertTrue(details.actualPath().endsWith("/disk/corpus/Sessions/S3/S3_1.mp4"), details.actualPath());
        assertFalse(details.estimatedDates().isEmpty());
        assertEquals(new TechnicalPropertyDto("Format", "video/mp4"), details.technicalProperties().get(0));
        assertEquals(AssociationState.MISSING, folderItemService.getItemDetails(corpusIri, "Old/gone.wav").item().associationState());
        assertEquals(FolderItemKind.FOLDER, folderItemService.getItemDetails(corpusIri, "Sessions/S3").item().itemKind());
    }

    @Test
    void listsTheFilesOfEveryEntityOfTheChain() {
        EntityFilePageDto filesOfInstantiation = folderItemService.listFilesOfEntity(EX + "movie", 0, 1);
        assertEquals(2, filesOfInstantiation.fileCount());
        assertEquals(List.of("S3_1.mp4"), filesOfInstantiation.files().stream().map(EntityFileDto::name).toList());
        assertTrue(filesOfInstantiation.files().get(0).isFound());

        EntityFilePageDto filesOfRecord = folderItemService.listFilesOfEntity(EX + "record", 0, 20);
        assertEquals(List.of("Sessions/S3"), filesOfRecord.folders().stream().map(EntityFileDto::relativePath).toList());
        assertEquals("Film of session 3", filesOfRecord.files().get(0).instantiation().name());

        EntityFileDto file = folderItemService.listFilesOfEntity(EX + "f3", 0, 20).files().get(0);
        assertFalse(file.isFound());
        assertTrue(file.isFolderAvailable());
        assertEquals("Lost", file.instantiation().name());
    }
}
