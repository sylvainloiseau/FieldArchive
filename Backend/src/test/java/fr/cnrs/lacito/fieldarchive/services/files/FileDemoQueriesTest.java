package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlResultCellDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlSelectResultDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DefinedFolderDto;
import fr.cnrs.lacito.fieldarchive.services.BackupService;
import fr.cnrs.lacito.fieldarchive.services.RicoOntologyGraphService;
import fr.cnrs.lacito.fieldarchive.services.RicoOntologyModel;
import fr.cnrs.lacito.fieldarchive.services.SparqlService;
import fr.cnrs.lacito.fieldarchive.services.sparql.DemoQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The demo queries about files, and the associations after a backup and its restore. */
class FileDemoQueriesTest extends FilesTestBase {

    private DefinedFolderDto definedFolder;

    @BeforeEach
    void describeOneFile() throws Exception {
        writeFile("S3/S3.wav", "sound");
        definedFolder = defineCorpus();
        importTurtle("ex:i1 a rico:Instantiation ; rico:name \"Tale\" . ex:tape a rico:Instantiation ; rico:isOrWasAnalogueInstantiationOf ex:r1 .");
        fileAssociationService.associate(associationPlanner.proposalFor(definedFolder.iri(), List.of("S3/S3.wav"), null).request(), false);
    }

    private List<Map<String, SparqlResultCellDto>> rowsOf(String demoQueryId) {
        String sparql = new DemoQueryService().listDemoQueries().stream().filter(demoQuery -> demoQuery.id().equals(demoQueryId)).findFirst().orElseThrow().sparql();
        SparqlSelectResultDto result = new SparqlService(dataSourceService, internalDataBookkeeping, events::add, entityService).runSparqlSelectForSparqlPage(sparql);
        return result.rows();
    }

    @Test
    void theDemoQueriesReadTheAssociations() {
        List<Map<String, SparqlResultCellDto>> filesWithPath = rowsOf("files-with-actual-path");
        assertEquals(1, filesWithPath.size());
        assertEquals(corpus + "/S3/S3.wav", filesWithPath.get(0).get("actualPath").value());
        assertEquals("MyCorpus", filesWithPath.get(0).get("definedFolderName").value());

        List<Map<String, SparqlResultCellDto>> filesWithEntities = rowsOf("files-and-their-entities");
        assertEquals("Record S3", filesWithEntities.get(0).get("recordResource").displayName());
        assertEquals("Event resulting in S3", filesWithEntities.get(0).get("event").displayName());

        importTurtle("ex:i2 a rico:Instantiation ; dcterms:relation ex:location . ex:location a premis:StorageLocation ; rdf:value \"S3\" ; dcterms:isPartOf <" + definedFolder.iri() + "> .");
        importTurtle("ex:i1 dcterms:relation ex:r1 ."); // another use of dcterms:relation
        assertEquals(List.of(EX + "i1"), rowsOf("instantiations-without-file").stream().map(row -> row.get("instantiation").value()).toList());
    }

    @Test
    void aBackupKeepsTheFoldersTheirPathsAndTheAssociations() throws Exception {
        BackupService backupService = new BackupService(projectService, dataSourceService, new RicoOntologyGraphService(new RicoOntologyModel()), List.of(), events::add);
        ByteArrayOutputStream backupZip = new ByteArrayOutputStream();
        backupService.writeBackupZip(backupZip);
        projectService.deleteProject("alpha");
        backupService.restoreBackupZip(new ByteArrayInputStream(backupZip.toByteArray()));
        fileIndexService.forgetIndexes();

        DefinedFolderDto restoredFolder = definedFolderService.getDefinedFolder(definedFolder.iri());
        assertEquals(corpus.toString(), restoredFolder.rootPath());
        assertEquals("S3.wav", folderItemService.getItemDetails(definedFolder.iri(), "S3/S3.wav").item().associations().get(0).describedEntity().name());
        assertFalse(ask("GRAPH <" + NamedGraphs.METADATA_GRAPH_IRI + "> { ?s rdf:value ?path }"));
    }
}
