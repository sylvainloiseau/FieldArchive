package fr.cnrs.lacito.fieldarchive.services;

import org.eclipse.rdf4j.model.Literal;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.exception.ServerErrorException;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderAvailability;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore;
import fr.cnrs.lacito.fieldarchive.services.files.FolderAvailabilityChecker;
import fr.cnrs.lacito.fieldarchive.services.importer.SourceGraphInserter;
import fr.cnrs.lacito.fieldarchive.services.importer.ImportInput;
import fr.cnrs.lacito.fieldarchive.services.importer.ImportSettings;
import fr.cnrs.lacito.fieldarchive.services.importer.ImportWarningCollector;
import fr.cnrs.lacito.fieldarchive.services.importer.Importer;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterOrigin;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry.ImporterResolution;
import fr.cnrs.lacito.fieldarchive.dtos.ImporterResolutionStatus;
import fr.cnrs.lacito.ricimporterplugin.OptionDescriptor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.rdf4j.rio.RDFParseException;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.DCTERMS;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;


@Service
public class DataSourceService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DataSourceService.class);
    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    /** The start of the IRI of every data source graph, internal or external. */
    public static final String DATA_SOURCE_GRAPH_IRI_PREFIX = "urn:datasource:";

    // --- IRI helpers ---
    private static IRI metadataGraphCtx() {
        return VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
    }

    private static IRI dataSourceDescriptorIri(String shortName) {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/datasource/" + shortName);
    }

    /** The named graph (context) that holds the content statements of the source. */
    private static IRI dataSourceGraphCtx(String shortName) {
        // a simple and stable identifier
        return VALUE_FACTORY.createIRI(DATA_SOURCE_GRAPH_IRI_PREFIX + shortName);
    }

    private static IRI typeInternalDataSource() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "InternalDataSource");
    }

    /**
     * Canonical form of a user-supplied file location: trimmed, without any {@code file://}
     * prefix. Returns null when nothing usable is left, so the write and read paths agree on
     * what "no location" means.
     */
    private String normalizeSourceLocation(String rawLocation) {
        if (rawLocation == null) return null;
        String location = rawLocation.trim();
        if (location.startsWith("file:///")) {
            location = location.substring(7);      // keep the leading '/' of the absolute path
        } else if (location.startsWith("file://")) {
            location = location.substring(7);
        }
        location = location.trim();
        return location.isEmpty() ? null : location;
    }

    private static IRI pShortName() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "shortName");
    }

    private static IRI pEditable() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "editable");
    }

    private static IRI pGraph() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "graph");
    }

    // --- RDF predicates of the data source descriptors ---
    private static IRI pSourceType() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceType");
    }

    private static IRI pLastSync() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "lastSync");
    }

    private static IRI pSourceTool() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceTool");
    }

    private static IRI pSourceLocation() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceLocation");
    }

    /** The defined folder a source is imported from, in place of {@code app:sourceLocation}: its path is read at each import. */
    private static IRI pDefinedFolder() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "definedFolder");
    }

    /** Base IRI given to a plugin: the prefix of the IRIs it mints (fixed at the first import). */
    private static IRI pImportBaseIri() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "importBaseIri");
    }

    /** Plugin options, a JSON object literal (only the values differing from the defaults). */
    private static IRI pImporterOptions() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "importerOptions");
    }

    /** Summary of the last successful import, a JSON literal ({@link LastImportDto}). */
    private static IRI pLastImport() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "lastImport");
    }

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final ProjectService projectService;
    private final ImporterRegistry importerRegistry;
    private final ApplicationEventPublisher applicationEventPublisher;

    public DataSourceService(ProjectService projectService, ImporterRegistry importerRegistry,
                             ApplicationEventPublisher applicationEventPublisher){
        this.projectService = projectService;
        this.importerRegistry = importerRegistry;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    private void publishProjectDataChangedEvent() {
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) {
            throw new BadRequestException("No project is open.");
        }
    }

    /** Letters, digits, '_' and '-': the rule of project names. */
    private static final java.util.regex.Pattern NEW_DATA_SOURCE_SHORT_NAME_PATTERN = java.util.regex.Pattern.compile("[A-Za-z0-9_-]+");

    /** A short name given to look an existing data source up: only required (older sources may have other characters). */
    private void validateDataSourceShortName(String shortName) {
        if (shortName == null || shortName.isBlank()) {
            throw new BadRequestException("The data source short name must not be empty.");
        }
    }

    /** The short name of a data source being created: it goes into the IRIs of its graph and descriptor. */
    private void validateNewDataSourceShortName(String shortName) {
        validateDataSourceShortName(shortName);
        if (!NEW_DATA_SOURCE_SHORT_NAME_PATTERN.matcher(shortName).matches()) {
            throw new BadRequestException("Invalid data source short name \"" + shortName
                    + "\": use only letters, digits, '_' and '-'.");
        }
    }

    // =========================================================
    // CREATE (internal source)
    // =========================================================
    public void createInternalDataSource(CreateInternalDataSourceRequest request) {
        // A project must be open
        requireProjectOpen();

        // The short name must be valid
        validateNewDataSourceShortName(request.getShortName());

        // The RDF identifiers
        IRI metadataGraph = metadataGraphCtx();                         // the metadata graph
        IRI dataSourceDescriptor = dataSourceDescriptorIri(request.getShortName());              // the source's descriptor
        IRI dataSourceGraph = dataSourceGraphCtx(request.getShortName());     // the source's named graph

        // A connection to the project's repository
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            // Uniqueness: the same source cannot be created twice
            if (connection.hasStatement(dataSourceDescriptor, RDF.TYPE, null, false, metadataGraph)) {
                throw new BadRequestException("A data source named \"" + request.getShortName() + "\" already exists.");
            }
            // A project has one internal data source: it is found by its kind, a second one would make that ambiguous.
            if (internalDataSourceDescriptor(connection) != null) {
                throw new ConflictException("The project already has an internal data source.");
            }
            // One RDF transaction
            connection.begin();

            // The source's descriptor, in METADATA_GRAPH_IRI: an internal source
            connection.add(dataSourceDescriptor, RDF.TYPE, typeInternalDataSource(), metadataGraph);


            // shortName (its identifier)
            connection.add(dataSourceDescriptor, pShortName(), VALUE_FACTORY.createLiteral(request.getShortName()), metadataGraph);

            // Display name
            if (request.getDisplayName() != null && !request.getDisplayName().isBlank()) {
                connection.add(dataSourceDescriptor, RDFS.LABEL, VALUE_FACTORY.createLiteral(request.getDisplayName()), metadataGraph);
            }
            // Description (optional)
            if (request.getDescription() != null && !request.getDescription().isBlank()) {
                connection.add(dataSourceDescriptor, DCTERMS.DESCRIPTION, VALUE_FACTORY.createLiteral(request.getDescription()), metadataGraph);
            }


            // Source kind = internal
            connection.add(dataSourceDescriptor, pSourceType(), VALUE_FACTORY.createLiteral(DataSourceKind.INTERNAL.storedValue()), metadataGraph);
            // Editable = true
            connection.add(dataSourceDescriptor, pEditable(), VALUE_FACTORY.createLiteral(true), metadataGraph);
            Literal now = InternalDataBookkeeping.nowLiteral();

            // Creation date
            connection.add(dataSourceDescriptor, DCTERMS.CREATED, now, metadataGraph);
            // Last synchronisation
            connection.add(dataSourceDescriptor, pLastSync(), now, metadataGraph);

            // Link to the source's named graph (where its content is stored)
            connection.add(dataSourceDescriptor, pGraph(), dataSourceGraph, metadataGraph);
            // Commit the transaction
            connection.commit();
        }
    }

    // =========================================================
    // READ ALL
    // =========================================================
    public List<DataSourceDto> listDataSources() {

        requireProjectOpen();
        IRI metadataGraph = metadataGraphCtx();
        List<DataSourceDto> dataSources = new ArrayList<>();

        try (RepositoryConnection connection =
                     ProjectContext.getOpenProjectRepository().getConnection()) {

            // EVERY resource that has a sourceType
            try (var statements = connection.getStatements(
                    null,
                    pSourceType(),
                    null,
                    metadataGraph)) {

                while (statements.hasNext()) {
                    Statement statement = statements.next();
                    IRI dataSourceDescriptor = (IRI) statement.getSubject();
                    dataSources.add(readDataSourceDto(connection, dataSourceDescriptor, metadataGraph));
                }
            }
        }
        return dataSources;
    }


    // =========================================================
    // READ ONE by shortName
    // =========================================================
    public DataSourceDto getDataSource(String shortName) {
        requireProjectOpen();
        validateDataSourceShortName(shortName);

        IRI metadataGraph = metadataGraphCtx();
        IRI dataSourceDescriptor = dataSourceDescriptorIri(shortName);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(dataSourceDescriptor, pSourceType(), null, false, metadataGraph)) {
                throw new NotFoundException("No data source named \"" + shortName + "\".");
            }
            return readDataSourceDto(connection, dataSourceDescriptor, metadataGraph);
        }
    }
    private String readLiteralValue(RepositoryConnection connection, IRI subject, IRI predicate, IRI graph) {
        try (var statements = connection.getStatements(subject, predicate, null, graph)) {
            if (statements.hasNext()) {
                Value objectValue = statements.next().getObject();
                if (objectValue.isLiteral()) {
                    return objectValue.stringValue();
                }
            }
            return null;
        }
    }

    private String readIriValue(RepositoryConnection connection, IRI subject, IRI predicate, IRI graph) {
        try (var statements = connection.getStatements(subject, predicate, null, graph)) {
            if (statements.hasNext()) {
                Value objectValue = statements.next().getObject();
                if (objectValue.isIRI()) {
                    return objectValue.stringValue();
                }
            }
            return null;
        }
    }

    private DataSourceDto readDataSourceDto(RepositoryConnection connection, IRI dataSourceDescriptor, IRI metadataGraph) {
        DataSourceDto dto = new DataSourceDto();

        // shortName
        dto.shortName = readLiteralValue(connection, dataSourceDescriptor, pShortName(), metadataGraph);

        // name
        dto.displayName = readLiteralValue(connection, dataSourceDescriptor, RDFS.LABEL, metadataGraph);

        // description
        dto.description = readLiteralValue(connection, dataSourceDescriptor, DCTERMS.DESCRIPTION, metadataGraph);

        // editable
        String storedEditable = readLiteralValue(connection, dataSourceDescriptor, pEditable(), metadataGraph);
        dto.isEditable = storedEditable != null && Boolean.parseBoolean(storedEditable);

        // type (internal / external)
        dto.dataSourceKind = DataSourceKind.fromStoredValue(readLiteralValue(connection, dataSourceDescriptor, pSourceType(), metadataGraph));

        // lastSync
        dto.lastSyncedAt = readLiteralValue(connection, dataSourceDescriptor, pLastSync(), metadataGraph);

        // graph IRI
        dto.graphIri = readIriValue(connection, dataSourceDescriptor, pGraph(), metadataGraph);
        dto.tripleCount = dto.graphIri != null ? connection.size(VALUE_FACTORY.createIRI(dto.graphIri)) : 0;

        // a damaged descriptor is answered as it is (the frontend guesses nothing), but logged
        if (dto.dataSourceKind == null || dto.graphIri == null) {
            LOGGER.warn("Data source descriptor {} has no known kind (app:sourceType) or no graph (app:graph)", dataSourceDescriptor);
        }

        // external sources only (null for the internal source, as expected)
        dto.storedImporterValue = readLiteralValue(connection, dataSourceDescriptor, pSourceTool(), metadataGraph);
        dto.sourceLocation = readLiteralValue(connection, dataSourceDescriptor, pSourceLocation(), metadataGraph);

        if (dto.dataSourceKind == DataSourceKind.EXTERNAL) {
            ImporterResolution importerResolution = importerRegistry.resolveStoredImporterValue(dto.storedImporterValue);
            dto.importerId = importerResolution.importerIdToShow();
            dto.importerStatus = importerResolution.status();
            dto.importerOptions = readImporterOptions(connection, dataSourceDescriptor, metadataGraph);
            IRI definedFolder = definedFolderOf(connection, dataSourceDescriptor);
            if (definedFolder != null) {
                dto.definedFolderIri = definedFolder.stringValue();
                dto.definedFolderName = nameOfDefinedFolder(connection, definedFolder);
                dto.sourceLocation = DefinedFolderStore.rootPathOf(connection, definedFolder);
            }
            dto.importBaseIri = readLiteralValue(connection, dataSourceDescriptor, pImportBaseIri(), metadataGraph);
            dto.defaultImportBaseIri = defaultImportBaseIri(dto.shortName);
            dto.lastImport = readJson(readLiteralValue(connection, dataSourceDescriptor, pLastImport(), metadataGraph), LastImportDto.class);
        }
        return dto;
    }

    // =========================================================
    // UPDATE (descriptor only)
    // =========================================================
    public void updateDataSource(String shortName, UpdateDataSourceRequest request) {
        requireProjectOpen();
        validateDataSourceShortName(shortName);

        IRI metadataGraph = metadataGraphCtx();
        IRI dataSourceDescriptor = dataSourceDescriptorIri(shortName);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(dataSourceDescriptor, pSourceType(), null, false, metadataGraph)) {
                throw new NotFoundException("No data source named \"" + shortName + "\".");
            }

            connection.begin();

            // displayName -> rdfs:label
            if (request.getDisplayName() != null) {
                connection.remove(dataSourceDescriptor, RDFS.LABEL, null, metadataGraph);
                if (!request.getDisplayName().isBlank()) {
                    connection.add(dataSourceDescriptor, RDFS.LABEL, VALUE_FACTORY.createLiteral(request.getDisplayName()), metadataGraph);
                }
            }

            // description -> DCTERMS.DESCRIPTION
            if (request.getDescription() != null) {
                connection.remove(dataSourceDescriptor, DCTERMS.DESCRIPTION, null, metadataGraph);
                if (!request.getDescription().isBlank()) {
                    connection.add(dataSourceDescriptor, DCTERMS.DESCRIPTION, VALUE_FACTORY.createLiteral(request.getDescription()), metadataGraph);
                }
            }
            // What is imported: a defined folder for the importers that read one, else a path (lets a user repoint a moved file)
            Importer importer = importerRegistry.resolveStoredImporterValue(request.getImporterId() != null ? request.getImporterId()
                    : readLiteralValue(connection, dataSourceDescriptor, pSourceTool(), metadataGraph)).importer();
            boolean isImportedFromDefinedFolder = importer == null ? definedFolderOf(connection, dataSourceDescriptor) != null : importer.isDefinedFolderRequired();
            if (isImportedFromDefinedFolder) {
                if (blankToNull(request.getDefinedFolderIri()) != null) {
                    writeDefinedFolder(connection, dataSourceDescriptor, internalDefinedFolder(connection, request.getDefinedFolderIri()), metadataGraph);
                }
            } else {
                connection.remove(dataSourceDescriptor, pDefinedFolder(), null, metadataGraph);
                if (request.getSourceLocation() != null) {
                    replaceLiteralValue(connection, dataSourceDescriptor, pSourceLocation(), normalizeSourceLocation(request.getSourceLocation()), metadataGraph);
                }
            }

            // How the source is imported
            if (request.getImporterId() != null) {
                String importerIdToStore = importerIdToStore(request.getImporterId(), readLiteralValue(connection, dataSourceDescriptor, pSourceTool(), metadataGraph));
                replaceLiteralValue(connection, dataSourceDescriptor, pSourceTool(), importerIdToStore, metadataGraph);
            }
            if (request.getImporterOptions() != null) {
                String importerIdToStore = request.getImporterId() != null ? request.getImporterId() : readLiteralValue(connection, dataSourceDescriptor, pSourceTool(), metadataGraph);
                writeImporterOptions(connection, dataSourceDescriptor, importerOptionsWorthStoring(request.getImporterOptions(), importerRegistry.resolveStoredImporterValue(importerIdToStore).importer()), metadataGraph);
            }
            if (request.getImportBaseIri() != null) {
                replaceLiteralValue(connection, dataSourceDescriptor, pImportBaseIri(), blankToNull(request.getImportBaseIri()), metadataGraph);
            }

            // app:lastSync is not touched: it is the date of the last import, written only by an import.
            connection.commit();
        }
    }

    // =========================================================
    // DELETE (descriptor + content graph)
    // =========================================================
    public void deleteDataSource(String shortName) {
        requireProjectOpen();
        validateDataSourceShortName(shortName);
        // The internal data source cannot be deleted.
        if (internalDataSourceShortName().equals(shortName)) {
            throw new ConflictException("The internal data source cannot be deleted.");
        }
        IRI metadataGraph = metadataGraphCtx();
        IRI dataSourceDescriptor = dataSourceDescriptorIri(shortName);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(dataSourceDescriptor, pSourceType(), null, false, metadataGraph)) {
                throw new NotFoundException("No data source named \"" + shortName + "\".");
            }

            // the source's graph
            IRI dataSourceGraph;
            try (var graphStatements = connection.getStatements(dataSourceDescriptor, pGraph(), null, metadataGraph)) {
                var graphObject = graphStatements.hasNext() ? graphStatements.next().getObject() : null;
                dataSourceGraph = (graphObject instanceof IRI) ? (IRI) graphObject : null;
            }

            removeDataSourceAndGraph(connection, dataSourceDescriptor, dataSourceGraph, metadataGraph);
        }
        publishProjectDataChangedEvent();
    }

    /** Removes a source in one transaction: the content of its graph (if any) and all its metadata. */
    private void removeDataSourceAndGraph(RepositoryConnection connection, IRI dataSourceDescriptor, IRI dataSourceGraph, IRI metadataGraph) {
        connection.begin();
        if (dataSourceGraph != null) {
            connection.clear(dataSourceGraph);
        }
        connection.remove(dataSourceDescriptor, null, null, metadataGraph);
        connection.remove((Resource) null, null, dataSourceDescriptor, metadataGraph); // in case the source is an object
        connection.commit();
    }

    private static IRI typeExternalDataSource() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "ExternalDataSource");
    }

    /**
     * Creates an external source, then fills it: from the uploaded file, else from
     * {@code sourceLocation} (a file, or the directory a plugin reads). The metadata is committed
     * first (the import reads it); if the first import fails, the source is removed again and the
     * error is thrown, so nothing is created.
     *
     * @return the import result, or null when there was nothing to import yet
     */
    public ImportResultDto createExternalDataSource(CreateExternalDataSourceRequest request, MultipartFile uploadedRdfFile) {

        requireProjectOpen();
        validateNewDataSourceShortName(request.getShortName());

        IRI metadataGraph = metadataGraphCtx();
        IRI dataSourceDescriptor = dataSourceDescriptorIri(request.getShortName());
        IRI dataSourceGraph = dataSourceGraphCtx(request.getShortName());
        ImporterResolution importerResolution = importerRegistry.resolveStoredImporterValue(importerIdToStore(request.getImporterId(), null));
        boolean isDefinedFolderRequired = importerResolution.importer() != null && importerResolution.importer().isDefinedFolderRequired();
        String sourceLocation = isDefinedFolderRequired ? null : normalizeSourceLocation(request.getSourceLocation());

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {

            if (connection.hasStatement(dataSourceDescriptor, RDF.TYPE, null, false, metadataGraph)) {
                throw new BadRequestException("DataSource already exists : " + request.getShortName());
            }
            if (isDefinedFolderRequired && blankToNull(request.getDefinedFolderIri()) == null) {
                throw definedFolderMissingException(importerResolution.importer());
            }
            IRI definedFolder = isDefinedFolderRequired ? internalDefinedFolder(connection, request.getDefinedFolderIri()) : null;

            connection.begin();

            connection.add(dataSourceDescriptor, RDF.TYPE, typeExternalDataSource(), metadataGraph);
            connection.add(dataSourceDescriptor, pShortName(), VALUE_FACTORY.createLiteral(request.getShortName()), metadataGraph);

            if (request.getDisplayName() != null && !request.getDisplayName().isBlank()) {
                connection.add(dataSourceDescriptor, RDFS.LABEL, VALUE_FACTORY.createLiteral(request.getDisplayName()), metadataGraph);
            }
            if (request.getDescription() != null && !request.getDescription().isBlank()) {
                connection.add(dataSourceDescriptor, DCTERMS.DESCRIPTION, VALUE_FACTORY.createLiteral(request.getDescription()), metadataGraph);
            }

            connection.add(dataSourceDescriptor, pSourceType(), VALUE_FACTORY.createLiteral(DataSourceKind.EXTERNAL.storedValue()), metadataGraph);
            connection.add(dataSourceDescriptor, pEditable(), VALUE_FACTORY.createLiteral(false), metadataGraph);
            connection.add(dataSourceDescriptor, pSourceTool(), VALUE_FACTORY.createLiteral(importerResolution.importerIdToShow()), metadataGraph);
            if (importerResolution.status() == ImporterResolutionStatus.PLUGIN) {
                writeImporterOptions(connection, dataSourceDescriptor, importerOptionsWorthStoring(request.getImporterOptions(), importerResolution.importer()), metadataGraph);
                replaceLiteralValue(connection, dataSourceDescriptor, pImportBaseIri(), blankToNull(request.getImportBaseIri()), metadataGraph);
            }

            // Persisted so later re-imports can re-read it without asking again.
            if (sourceLocation != null) {
                connection.add(dataSourceDescriptor, pSourceLocation(), VALUE_FACTORY.createLiteral(sourceLocation), metadataGraph);
            }
            if (definedFolder != null) writeDefinedFolder(connection, dataSourceDescriptor, definedFolder, metadataGraph);

            Literal now = InternalDataBookkeeping.nowLiteral();
            connection.add(dataSourceDescriptor, DCTERMS.CREATED, now, metadataGraph);
            connection.add(dataSourceDescriptor, pLastSync(), now, metadataGraph);
            connection.add(dataSourceDescriptor, pGraph(), dataSourceGraph, metadataGraph);

            connection.commit(); // the metadata first: the import below reads it
        }

        if ((uploadedRdfFile != null && !uploadedRdfFile.isEmpty()) || sourceLocation != null || isDefinedFolderRequired) {
            try {
                return importIntoExternalDataSource(request.getShortName(), new ImportParameters(null, null, null, null, null, uploadedRdfFile));
            } catch (RuntimeException e) {
                // A failed first import creates nothing: the short name stays free for a new attempt.
                try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                    removeDataSourceAndGraph(connection, dataSourceDescriptor, dataSourceGraph, metadataGraph);
                } catch (RuntimeException cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
        }
        return null;
    }

    /** The named graph of every data source of the open project (internal and external) → its short name. */
    public Map<IRI, String> dataSourceShortNameByGraph() {
        requireProjectOpen();
        IRI metadataGraph = metadataGraphCtx();
        Map<IRI, String> dataSourceShortNameByGraph = new LinkedHashMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
             var statements = connection.getStatements(null, pGraph(), null, metadataGraph)) {
            for (Statement statement : statements) {
                if (!(statement.getSubject() instanceof IRI dataSourceDescriptor) || !(statement.getObject() instanceof IRI dataSourceGraph)) continue;
                String dataSourceShortName = readLiteralValue(connection, dataSourceDescriptor, pShortName(), metadataGraph);
                if (dataSourceShortName != null) dataSourceShortNameByGraph.put(dataSourceGraph, dataSourceShortName);
            }
        }
        return dataSourceShortNameByGraph;
    }

    public String dataSourceShortNameOfGraph(IRI graphIri) {
        requireProjectOpen();
        if (graphIri == null) return null;

        IRI metadataGraph = metadataGraphCtx();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            try (var statements = connection.getStatements(null, pGraph(), graphIri, metadataGraph)) {
                if (statements.hasNext()) {
                    Resource dataSourceDescriptor = statements.next().getSubject();
                    if (dataSourceDescriptor instanceof IRI) {
                        return readLiteralValue(connection, (IRI) dataSourceDescriptor, pShortName(), metadataGraph);
                    }
                }
            }
        }
        return null;
    }


    /**
     * What to import into an external source; every null field means "as recorded for the
     * source".
     *
     * @param importerId      a plugin name or {@code rdf-file}
     * @param sourceLocation  a path on this machine (file or directory); recorded once the import succeeds
     * @param definedFolderIri the defined folder to read, for the importers that ask for one (they take no path); recorded likewise
     * @param uploadedRdfFile the bytes of an RDF file (RDF files only); wins over any path
     */
    public record ImportParameters(String importerId, Map<String, String> importerOptions, String importBaseIri,
                                   String sourceLocation, String definedFolderIri, MultipartFile uploadedRdfFile) {
    }

    /** Replaces the content of an external source's graph (re-import); see {@link #importIntoExternalDataSource}. */
    public ImportResultDto synchronizeExternalDataSource(String shortName, ImportParameters importParameters) {
        return importIntoExternalDataSource(shortName, importParameters);
    }

    /**
     * Replaces the content of an external source's graph with what its importer reads, in one
     * transaction: the graph is cleared, the importer streams its statements into it (no file and
     * no intermediate model in between), then {@code app:lastSync}, the location, the importer,
     * its options and base IRI and {@code app:lastImport} are recorded. Any failure rolls
     * everything back: the source keeps its previous content.
     */
    public ImportResultDto importIntoExternalDataSource(String shortName, ImportParameters importParameters) {
        requireProjectOpen();
        validateDataSourceShortName(shortName);

        IRI metadataGraph = metadataGraphCtx();
        IRI dataSourceDescriptor = dataSourceDescriptorIri(shortName);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(dataSourceDescriptor, pSourceType(), null, false, metadataGraph)) {
                throw new NotFoundException("No data source named \"" + shortName + "\".");
            }
            if (DataSourceKind.fromStoredValue(readLiteralValue(connection, dataSourceDescriptor, pSourceType(), metadataGraph)) != DataSourceKind.EXTERNAL) {
                throw new BadRequestException("Only external data sources can be synchronised.");
            }
            String dataSourceGraphIri = readIriValue(connection, dataSourceDescriptor, pGraph(), metadataGraph);
            if (dataSourceGraphIri == null) {
                throw new BadRequestException("The data source \"" + shortName + "\" has no graph.");
            }
            IRI dataSourceGraph = VALUE_FACTORY.createIRI(dataSourceGraphIri);

            // The importer: the one chosen in the form, else the recorded one
            String storedImporterValue = readLiteralValue(connection, dataSourceDescriptor, pSourceTool(), metadataGraph);
            ImporterResolution importerResolution = importerRegistry.resolveStoredImporterValue(importParameters.importerId() != null ? importParameters.importerId() : storedImporterValue);
            if (importerResolution.status() == ImporterResolutionStatus.MISSING) {
                Path userPluginDirectory = importerRegistry.importerCatalog().userPluginDirectory();
                throw new ConflictException("No plugin for this data source: \"" + importerResolution.storedImporterValue() + "\". "
                        + "Put the plugin in " + (userPluginDirectory != null ? userPluginDirectory : "the plugin directory")
                        + " or turn the value to raw RDF.");
            }
            Importer importer = importerResolution.importer();
            boolean isPluginImporter = importerResolution.status() == ImporterResolutionStatus.PLUGIN;

            // The input: an upload (RDF files only), else a defined folder or a path on this machine
            MultipartFile uploadedRdfFile = importParameters.uploadedRdfFile() != null && !importParameters.uploadedRdfFile().isEmpty() ? importParameters.uploadedRdfFile() : null;
            if (uploadedRdfFile != null && isPluginImporter) {
                throw new BadRequestException("The " + importer.label() + " importer reads a path on this machine: "
                        + "give the path instead of uploading a file.");
            }
            IRI definedFolder = importer.isDefinedFolderRequired() ? definedFolderToImport(connection, dataSourceDescriptor, importParameters, importer) : null;
            String requestedSourceLocation = definedFolder != null ? null : normalizeSourceLocation(importParameters.sourceLocation());
            String sourceLocation = definedFolder != null ? availableRootPathOf(connection, definedFolder) : requestedSourceLocation != null ? requestedSourceLocation
                    : normalizeSourceLocation(readLiteralValue(connection, dataSourceDescriptor, pSourceLocation(), metadataGraph));
            if (uploadedRdfFile == null) {
                if (sourceLocation == null) {
                    throw new BadRequestException("No location recorded for this source. "
                            + "Set its path, or re-import by selecting the file.");
                }
                if (!Files.exists(Path.of(sourceLocation))) {
                    throw new BadRequestException((isPluginImporter ? "Not found: " : "RDF file not found: ")
                            + Path.of(sourceLocation).toAbsolutePath());
                }
            }

            ImportSettings importSettings;
            if (isPluginImporter) {
                Map<String, String> importerOptions = importParameters.importerOptions() != null
                        ? importerOptionsWorthStoring(importParameters.importerOptions(), importer)
                        : readImporterOptions(connection, dataSourceDescriptor, metadataGraph);
                String importBaseIri = blankToNull(importParameters.importBaseIri());
                if (importBaseIri == null) importBaseIri = readLiteralValue(connection, dataSourceDescriptor, pImportBaseIri(), metadataGraph);
                if (importBaseIri == null) importBaseIri = defaultImportBaseIri(shortName);
                importSettings = new ImportSettings(importBaseIri, importerOptions, definedFolder == null ? null : definedFolder.stringValue());
            } else {
                String projectIriPrefix = projectService.getOpenProject().iriPrefix;
                importSettings = new ImportSettings(projectIriPrefix == null ? "" : projectIriPrefix, Map.of(), null);
            }

            if (uploadedRdfFile != null) {
                try (InputStream uploadStream = uploadedRdfFile.getInputStream()) {
                    ImportInput importInput = ImportInput.ofUpload(uploadStream, uploadedRdfFile.getOriginalFilename());
                    return importerRegistry.runWithPluginsLoaded(() -> runImportTransaction(connection, dataSourceDescriptor, dataSourceGraph, metadataGraph, importer, isPluginImporter, importInput,
                            importSettings, requestedSourceLocation));
                } catch (IOException e) {
                    throw new BadRequestException("Unreadable uploaded file " + uploadedRdfFile.getOriginalFilename()
                            + " : " + e.getMessage());
                }
            }
            ImportInput importInput = ImportInput.ofPath(Path.of(sourceLocation));
            return importerRegistry.runWithPluginsLoaded(() -> runImportTransaction(connection, dataSourceDescriptor, dataSourceGraph, metadataGraph, importer, isPluginImporter, importInput, importSettings,
                    requestedSourceLocation));
        }
    }

    private ImportResultDto runImportTransaction(RepositoryConnection connection, IRI dataSourceDescriptor, IRI dataSourceGraph, IRI metadataGraph, Importer importer,
                                   boolean isPluginImporter, ImportInput importInput, ImportSettings importSettings, String sourceLocationToRecord) {
        connection.begin();
        try {
            SourceGraphInserter sourceGraphInserter = new SourceGraphInserter(connection, dataSourceGraph);
            List<String> warnings;
            try (ImportWarningCollector importWarningCollector = ImportWarningCollector.start()) {
                connection.clear(dataSourceGraph);
                importer.emit(importInput, importSettings, sourceGraphInserter);
                warnings = importSettings.definedFolderIri() == null ? importWarningCollector.warnings()
                        : withPathsInFolder(importWarningCollector.warnings(), importInput.pathOrFileName());
            }

            Literal importedAtLiteral = InternalDataBookkeeping.nowLiteral();
            String importedAt = importedAtLiteral.stringValue();
            connection.remove(dataSourceDescriptor, pLastSync(), null, metadataGraph);
            connection.add(dataSourceDescriptor, pLastSync(), importedAtLiteral, metadataGraph);
            if (importSettings.definedFolderIri() != null) {
                writeDefinedFolder(connection, dataSourceDescriptor, VALUE_FACTORY.createIRI(importSettings.definedFolderIri()), metadataGraph);
            } else {
                connection.remove(dataSourceDescriptor, pDefinedFolder(), null, metadataGraph);
                if (sourceLocationToRecord != null) replaceLiteralValue(connection, dataSourceDescriptor, pSourceLocation(), sourceLocationToRecord, metadataGraph);
            }
            replaceLiteralValue(connection, dataSourceDescriptor, pSourceTool(), importer.id(), metadataGraph);
            if (isPluginImporter) {
                writeImporterOptions(connection, dataSourceDescriptor, importSettings.importerOptions(), metadataGraph);
                replaceLiteralValue(connection, dataSourceDescriptor, pImportBaseIri(), importSettings.baseIri(), metadataGraph);
            }
            LastImportDto lastImport = new LastImportDto();
            lastImport.importerId = importer.id();
            lastImport.importerVersion = importer.version();
            lastImport.statementCount = sourceGraphInserter.insertedStatementCount();
            lastImport.importedAt = importedAt;
            // the path of a defined folder is only written with the folder
            lastImport.inputPathOrFileName = importSettings.definedFolderIri() == null ? importInput.pathOrFileName()
                    : nameOfDefinedFolder(connection, VALUE_FACTORY.createIRI(importSettings.definedFolderIri()));
            lastImport.warnings = warnings;
            replaceLiteralValue(connection, dataSourceDescriptor, pLastImport(), toJson(lastImport), metadataGraph);

            connection.commit();
            publishProjectDataChangedEvent();

            ImportResultDto result = ImportResultDto.successful(sourceGraphInserter.insertedStatementCount());
            result.dataSourceShortName = readLiteralValue(connection, dataSourceDescriptor, pShortName(), metadataGraph);
            result.importerId = importer.id();
            result.warnings = warnings;
            return result;
        } catch (RuntimeException | LinkageError e) {
            if (connection.isActive()) connection.rollback();
            throw toImportFailureException(e, importer, importInput);
        }
    }

    /** A failed import as the exception reported to the client (the transaction is already rolled back). */
    private RuntimeException toImportFailureException(Throwable failure, Importer importer, ImportInput importInput) {
        if (failure instanceof BadRequestException || failure instanceof ConflictException || failure instanceof NotFoundException) {
            return (RuntimeException) failure;
        }
        if (failure instanceof LinkageError) {
            return new ServerErrorException("The " + importer.label() + " plugin is not compatible with this "
                    + "version of FieldArchive (" + failure.getClass().getSimpleName() + ": " + failure.getMessage() + ")", failure);
        }
        String lineSuffix = failure instanceof RDFParseException parseException && parseException.getLineNumber() > 0
                ? " (line " + parseException.getLineNumber() + ")" : "";
        // A malformed input is the caller's problem, not a server fault: report it as a 400 naming it.
        String failureMessageStart = importer.origin() == ImporterOrigin.BUILT_IN
                ? "Import failed for " + importInput.pathOrFileName()
                : "Import with " + importer.label() + " failed for " + importInput.pathOrFileName();
        return new BadRequestException(failureMessageStart + lineSuffix + " : " + failure.getMessage());
    }

    // --- the defined folder a source is imported from ---

    /** The folder chosen in the form, else the recorded one. */
    private IRI definedFolderToImport(RepositoryConnection connection, IRI dataSourceDescriptor, ImportParameters importParameters, Importer importer) {
        IRI definedFolder = blankToNull(importParameters.definedFolderIri()) != null ? internalDefinedFolder(connection, importParameters.definedFolderIri())
                : definedFolderOf(connection, dataSourceDescriptor);
        if (definedFolder == null) throw definedFolderMissingException(importer);
        return definedFolder;
    }

    private static void writeDefinedFolder(RepositoryConnection connection, IRI dataSourceDescriptor, IRI definedFolder, IRI metadataGraph) {
        connection.remove(dataSourceDescriptor, pSourceLocation(), null, metadataGraph);
        connection.remove(dataSourceDescriptor, pDefinedFolder(), null, metadataGraph);
        connection.add(dataSourceDescriptor, pDefinedFolder(), definedFolder, metadataGraph);
    }

    /** Null for a source imported from a path or an uploaded file. */
    private static IRI definedFolderOf(RepositoryConnection connection, IRI dataSourceDescriptor) {
        try (var statements = connection.getStatements(dataSourceDescriptor, pDefinedFolder(), null, false, metadataGraphCtx())) {
            return statements.hasNext() && statements.next().getObject() instanceof IRI definedFolder ? definedFolder : null;
        }
    }

    /** The defined folders from which the external data sources are imported. */
    public static Set<IRI> definedFoldersOfDataSources(RepositoryConnection connection) {
        Set<IRI> definedFolders = new LinkedHashSet<>();
        try (var statements = connection.getStatements(null, pDefinedFolder(), null, false, metadataGraphCtx())) {
            for (Statement statement : statements) if (statement.getObject() instanceof IRI definedFolder) definedFolders.add(definedFolder);
        }
        return definedFolders;
    }

    /** The display names (else short names) of the data sources imported from a defined folder. */
    public static List<String> namesOfDataSourcesImportedFrom(RepositoryConnection connection, IRI definedFolder) {
        List<String> dataSourceNames = new ArrayList<>();
        try (var statements = connection.getStatements(null, pDefinedFolder(), definedFolder, false, metadataGraphCtx())) {
            for (Statement statement : statements) {
                String dataSourceName = null;
                for (IRI namePredicate : List.of(RDFS.LABEL, pShortName())) {
                    try (var names = connection.getStatements(statement.getSubject(), namePredicate, null, false, metadataGraphCtx())) {
                        if (dataSourceName == null && names.hasNext()) dataSourceName = names.next().getObject().stringValue();
                    }
                }
                if (dataSourceName != null) dataSourceNames.add(dataSourceName);
            }
        }
        dataSourceNames.sort(String.CASE_INSENSITIVE_ORDER);
        return dataSourceNames;
    }

    /**
     * A folder of the user, to import from. That of another data source is refused: it would be left without name nor
     * path when this source is deleted.
     */
    private IRI internalDefinedFolder(RepositoryConnection connection, String definedFolderIri) {
        IRI definedFolder;
        try {
            definedFolder = VALUE_FACTORY.createIRI(definedFolderIri.trim());
        } catch (IllegalArgumentException notAnIri) {
            throw new BadRequestException("Not the IRI of a folder: " + definedFolderIri);
        }
        if (!DefinedFolderStore.isInternalDefinedFolder(connection, definedFolder, internalDataSourceGraphIri())) {
            throw new BadRequestException("Not one of the folders defined in this project: " + definedFolderIri);
        }
        return definedFolder;
    }

    private static String nameOfDefinedFolder(RepositoryConnection connection, IRI definedFolder) {
        try (var statements = connection.getStatements(definedFolder, RDFS.LABEL, null, false)) {
            return statements.hasNext() ? statements.next().getObject().stringValue() : "Unnamed folder";
        }
    }

    private static String availableRootPathOf(RepositoryConnection connection, IRI definedFolder) {
        String rootPath = DefinedFolderStore.rootPathOf(connection, definedFolder);
        FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(rootPath);
        if (availability.availability() != FolderAvailability.AVAILABLE) {
            throw new BadRequestException("The folder \"" + nameOfDefinedFolder(connection, definedFolder) + "\" cannot be imported. " + availability.message());
        }
        return rootPath;
    }

    /** The warnings with the paths of the files from the defined folder, whose own path is not written in the descriptor. */
    private static List<String> withPathsInFolder(List<String> warnings, String rootPath) {
        String startOfPathsInside = rootPath.endsWith(File.separator) ? rootPath : rootPath + File.separator;
        return warnings.stream().map(warning -> warning.replace(startOfPathsInside, "").replace(rootPath, ".")).toList();
    }

    private static BadRequestException definedFolderMissingException(Importer importer) {
        return new BadRequestException("Choose the folder of this source: the " + importer.label() + " importer reads a defined folder of the project.");
    }

    // --- importer metadata helpers ---

    /**
     * The id to store for a requested importer: null or blank means an RDF file; an unknown name
     * is refused, unless it is the value already stored (a source whose plugin is missing).
     */
    private String importerIdToStore(String importerIdToStore, String storedImporterValue) {
        ImporterResolution importerResolution = importerRegistry.resolveStoredImporterValue(importerIdToStore);
        if (importerResolution.status() == ImporterResolutionStatus.MISSING
                && (storedImporterValue == null || !importerIdToStore.trim().equalsIgnoreCase(storedImporterValue.trim()))) {
            throw new BadRequestException("Unknown importer: " + importerIdToStore);
        }
        return importerResolution.importerIdToShow();
    }

    /** The options worth storing: non-blank, and different from the plugin's default when known. */
    private static Map<String, String> importerOptionsWorthStoring(Map<String, String> importerOptions, Importer importer) {
        Map<String, String> optionsToStore = new LinkedHashMap<>();
        if (importerOptions == null) return optionsToStore;
        Map<String, String> defaultValueByOptionName = new LinkedHashMap<>();
        if (importer != null) {
            for (OptionDescriptor optionDescriptor : importer.optionDescriptors()) defaultValueByOptionName.put(optionDescriptor.name(), optionDescriptor.defaultValue());
        }
        importerOptions.forEach((name, value) -> {
            if (name == null || value == null || value.isBlank()) return;
            if (importer != null && !defaultValueByOptionName.containsKey(name)) return;
            if (name.equals(Importer.DEFINED_FOLDER_IRI_OPTION)) return; // recorded as app:definedFolder
            if (value.trim().equals(defaultValueByOptionName.get(name))) return;
            optionsToStore.put(name, value.trim());
        });
        return optionsToStore;
    }

    private Map<String, String> readImporterOptions(RepositoryConnection connection, IRI dataSourceDescriptor, IRI metadataGraph) {
        Map<String, String> options = readJson(readLiteralValue(connection, dataSourceDescriptor, pImporterOptions(), metadataGraph),
                new TypeReference<Map<String, String>>() {});
        return options == null ? new LinkedHashMap<>() : options;
    }

    private void writeImporterOptions(RepositoryConnection connection, IRI dataSourceDescriptor, Map<String, String> options, IRI metadataGraph) {
        replaceLiteralValue(connection, dataSourceDescriptor, pImporterOptions(), options == null || options.isEmpty() ? null : toJson(options),
                metadataGraph);
    }

    /** The base IRI proposed for a plugin: {@code <project prefix>/source/<shortName>}. */
    String defaultImportBaseIri(String dataSourceShortName) {
        String projectIriPrefix = projectService.getOpenProject().iriPrefix;
        String trimmedProjectIriPrefix = projectIriPrefix == null ? "" : projectIriPrefix.trim();
        while (trimmedProjectIriPrefix.endsWith("/") || trimmedProjectIriPrefix.endsWith("#")) trimmedProjectIriPrefix = trimmedProjectIriPrefix.substring(0, trimmedProjectIriPrefix.length() - 1);
        if (trimmedProjectIriPrefix.isEmpty()) {
            String sanitizedProjectName = String.valueOf(ProjectContext.getOpenProjectName()).replaceAll("[^A-Za-z0-9._-]", "_");
            return "urn:fieldarchive:" + sanitizedProjectName + ":source:" + dataSourceShortName;
        }
        return trimmedProjectIriPrefix + "/source/" + dataSourceShortName;
    }

    /** Replaces the value of {@code predicate}; a null value only removes it. */
    private void replaceLiteralValue(RepositoryConnection connection, IRI dataSourceDescriptor, IRI predicate, String value, IRI metadataGraph) {
        connection.remove(dataSourceDescriptor, predicate, null, metadataGraph);
        if (value != null) connection.add(dataSourceDescriptor, predicate, VALUE_FACTORY.createLiteral(value), metadataGraph);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String toJson(Object value) {
        try {
            return JSON_MAPPER.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> T readJson(String json, Class<T> type) {
        if (json == null || json.isBlank()) return null;
        try {
            return JSON_MAPPER.readValue(json, type);
        } catch (IOException e) {
            return null;
        }
    }

    private static <T> T readJson(String json, TypeReference<T> type) {
        if (json == null || json.isBlank()) return null;
        try {
            return JSON_MAPPER.readValue(json, type);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The descriptor (subject in {@code METADATA_GRAPH_IRI}) of the project's internal data source, found by
     * its kind ({@code app:sourceType "internal"}); null when the project has none yet. Never derive
     * it from the project name: a renamed project keeps the internal source it was created with.
     */
    public static IRI internalDataSourceDescriptor(RepositoryConnection connection) {
        IRI metadataGraph = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        IRI pSourceTypeIri = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceType");
        try (var statements = connection.getStatements(null, pSourceTypeIri,
                VALUE_FACTORY.createLiteral(DataSourceKind.INTERNAL.storedValue()), false, metadataGraph)) {
            for (Statement statement : statements) {
                if (statement.getSubject() instanceof IRI internalDataSourceDescriptor) return internalDataSourceDescriptor;
            }
        }
        return null;
    }

    /** The short name of the internal data source (see {@link #internalDataSourceDescriptor}). */
    public String internalDataSourceShortName() {
        requireProjectOpen();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            IRI descriptor = internalDataSourceDescriptor(connection);
            String shortName = descriptor == null ? null : readLiteralValue(connection, descriptor, pShortName(), metadataGraphCtx());
            if (shortName == null) throw new NotFoundException("The project has no internal data source.");
            return shortName;
        }
    }

    /** The named graph of the internal data source. */
    public IRI internalDataSourceGraphIri() {
        return dataSourceGraphIri(internalDataSourceShortName());
    }

    public IRI dataSourceGraphIri(String shortName) {
        requireProjectOpen();
        validateDataSourceShortName(shortName);

        IRI metadataGraph = metadataGraphCtx();
        IRI dataSourceDescriptor = dataSourceDescriptorIri(shortName);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            String graphIri = readIriValue(connection, dataSourceDescriptor, pGraph(), metadataGraph);
            if (graphIri == null) {
                throw new NotFoundException("No graph found for source : " + shortName);
            }
            return VALUE_FACTORY.createIRI(graphIri);
        }
    }
}