package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Keeps the two indexes of the Files page in memory; they are read again when needed after a change of the data. */
@Component
public class FileIndexService {

    /** The two indexes, read at the same moment. */
    public record FileIndexes(FileAssociationIndex associations, DescribableEntityIndex describableEntities) {}

    private record CachedFileIndexes(Repository repository, long dataChangeCount, FileIndexes fileIndexes) {}

    private final DefinedFolderStore definedFolderStore;
    private final DataSourceService dataSourceService;
    private final RdfEntityService rdfEntityService;
    private final OntologyService ontologyService;

    private final AtomicLong dataChangeCount = new AtomicLong();
    private CachedFileIndexes cachedFileIndexes;

    public FileIndexService(DefinedFolderStore definedFolderStore, DataSourceService dataSourceService, RdfEntityService rdfEntityService, OntologyService ontologyService) {
        this.definedFolderStore = definedFolderStore;
        this.dataSourceService = dataSourceService;
        this.rdfEntityService = rdfEntityService;
        this.ontologyService = ontologyService;
    }

    @EventListener
    public void onProjectDataChanged(ProjectDataChangedEvent event) {
        forgetIndexes();
    }

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        forgetIndexes();
    }

    /** The indexes are read again at their next use. */
    public void forgetIndexes() {
        dataChangeCount.incrementAndGet();
    }

    /** Changes with the data: what is computed from the indexes can be kept as long as it is the same. */
    public long dataChangeCount() {
        return dataChangeCount.get();
    }

    public synchronized FileIndexes currentIndexes() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        Repository repository = ProjectContext.getOpenProjectRepository();
        long currentDataChangeCount = dataChangeCount.get();
        if (cachedFileIndexes != null && cachedFileIndexes.repository == repository && cachedFileIndexes.dataChangeCount == currentDataChangeCount) {
            return cachedFileIndexes.fileIndexes;
        }
        Map<IRI, String> dataSourceShortNameByGraph = dataSourceService.dataSourceShortNameByGraph();
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        var definedFolders = definedFolderStore.listDefinedFolders();
        try (RepositoryConnection connection = repository.getConnection()) {
            DescribableEntityIndex describableEntityIndex = DescribableEntityIndex.load(connection, rdfEntityService, ontologyService, internalGraph, dataSourceShortNameByGraph);
            FileAssociationIndex associationIndex = FileAssociationIndex.load(connection, definedFolders, describableEntityIndex, internalGraph, dataSourceShortNameByGraph);
            FileIndexes fileIndexes = new FileIndexes(associationIndex, describableEntityIndex);
            cachedFileIndexes = new CachedFileIndexes(repository, currentDataChangeCount, fileIndexes);
            return fileIndexes;
        }
    }
}
