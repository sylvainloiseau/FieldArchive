package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceDto;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DefinedFolderSettingsDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FileNameDateFormat;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.ProjectService;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * The triples of the defined folders. A defined folder is a {@code premis:StorageLocation} named in a data source; its
 * absolute path, which can reveal a user name, and its settings are in the project property graph, with the same
 * subject (the IRI of the folder, never its name).
 */
@Component
public class DefinedFolderStore {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    static final IRI DEFINED_FOLDER_TYPE = app("DefinedFolder");
    private static final IRI IS_RECURSIVE = app("isRecursive");
    private static final IRI INCLUDED_MEDIA_KIND = app("includedMediaKind");
    private static final IRI INCLUDED_PATTERN = app("includedPattern");
    private static final IRI EXCLUDED_PATTERN = app("excludedPattern");
    private static final IRI ARE_HIDDEN_FILES_INCLUDED = app("areHiddenFilesIncluded");
    private static final IRI ARE_SIDECAR_FILES_INCLUDED = app("areSidecarFilesIncluded");
    private static final IRI FILE_NAME_DATE_FORMAT = app("fileNameDateFormat");

    private static IRI app(String localName) {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, localName);
    }

    /**
     * @param rootPath          the absolute path on this computer, with {@code /}; null for a folder to locate
     * @param suggestedRootPath an absolute path that a data source gives: it may come from another computer
     */
    public record StoredDefinedFolder(IRI iri, String name, DataSourceKind dataSourceKind, String dataSourceShortName,
                                      String rootPath, String suggestedRootPath, DefinedFolderSettingsDto settings) {
        public boolean isInternal() {
            return dataSourceKind == DataSourceKind.INTERNAL;
        }
    }

    private final DataSourceService dataSourceService;

    public DefinedFolderStore(DataSourceService dataSourceService) {
        this.dataSourceService = dataSourceService;
    }

    static IRI projectPropertyGraph() {
        return ProjectService.projectPropertyGraphCtx(ProjectContext.getOpenProjectName(), VALUE_FACTORY);
    }

    /** Every defined folder of the open project, the folders to locate included, by name. */
    public List<StoredDefinedFolder> listDefinedFolders() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        Map<IRI, String> dataSourceShortNameByGraph = dataSourceService.dataSourceShortNameByGraph();
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        Resource[] dataSourceGraphs = dataSourceShortNameByGraph.keySet().toArray(new Resource[0]);
        Map<String, String> sourceLocationByShortName = new HashMap<>();
        for (DataSourceDto dataSource : dataSourceService.listDataSources()) sourceLocationByShortName.put(dataSource.shortName, dataSource.sourceLocation);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            Set<IRI> definedFolderIris = new LinkedHashSet<>();
            Set<IRI> partsOfAFolder = new HashSet<>();
            try (var statements = connection.getStatements(null, PremisTerms.IS_PART_OF, null, false, dataSourceGraphs)) {
                for (Statement statement : statements) {
                    if (!(statement.getObject() instanceof IRI folder) || !(statement.getSubject() instanceof IRI part)) continue;
                    // dcterms:isPartOf has other uses: both ends must be storage locations
                    if (!isStorageLocation(connection, part, dataSourceGraphs)) continue;
                    partsOfAFolder.add(part);
                    if (!definedFolderIris.contains(folder) && isStorageLocation(connection, folder, dataSourceGraphs)) definedFolderIris.add(folder);
                }
            }
            try (var statements = connection.getStatements(null, RDF.TYPE, DEFINED_FOLDER_TYPE, false, projectPropertyGraph())) {
                for (Statement statement : statements) if (statement.getSubject() instanceof IRI folder) definedFolderIris.add(folder);
            }
            // a folder without path keeps being one while a source is imported from it, even an empty one (after a restore)
            definedFolderIris.addAll(DataSourceService.definedFoldersOfDataSources(connection));
            definedFolderIris.removeAll(partsOfAFolder);

            List<StoredDefinedFolder> definedFolders = new ArrayList<>();
            for (IRI definedFolderIri : definedFolderIris) {
                definedFolders.add(readDefinedFolder(connection, definedFolderIri, internalGraph, dataSourceShortNameByGraph, sourceLocationByShortName));
            }
            definedFolders.sort(Comparator.comparing(StoredDefinedFolder::name, String.CASE_INSENSITIVE_ORDER).thenComparing(folder -> folder.iri().stringValue()));
            return definedFolders;
        }
    }

    /** @throws NotFoundException when the IRI is not that of a defined folder */
    public StoredDefinedFolder getDefinedFolder(String definedFolderIri) {
        if (definedFolderIri == null || definedFolderIri.isBlank()) throw new BadRequestException("The IRI of the folder is missing.");
        return listDefinedFolders().stream().filter(definedFolder -> definedFolder.iri().stringValue().equals(definedFolderIri)).findFirst()
                .orElseThrow(() -> new NotFoundException("No folder with this IRI in the project: " + definedFolderIri));
    }

    /** Whether an entity has the path and settings of a defined folder in the project property graph. */
    public static boolean isLocated(RepositoryConnection connection, IRI entity) {
        return connection.hasStatement(entity, RDF.TYPE, DEFINED_FOLDER_TYPE, false, projectPropertyGraph());
    }

    /** Whether an IRI is that of a folder defined by the user: named in the internal data source, and part of no other. */
    public static boolean isInternalDefinedFolder(RepositoryConnection connection, IRI entity, IRI internalGraph) {
        return connection.hasStatement(entity, RDF.TYPE, PremisTerms.STORAGE_LOCATION, false, internalGraph)
                && !connection.hasStatement(entity, PremisTerms.IS_PART_OF, null, false);
    }

    /** The absolute path of a defined folder on this computer; null for a folder to locate. */
    public static String rootPathOf(RepositoryConnection connection, IRI definedFolder) {
        try (var statements = connection.getStatements(definedFolder, PremisTerms.VALUE, null, false, projectPropertyGraph())) {
            return statements.hasNext() ? statements.next().getObject().stringValue() : null;
        }
    }

    private static boolean isStorageLocation(RepositoryConnection connection, IRI entity, Resource[] dataSourceGraphs) {
        return connection.hasStatement(entity, RDF.TYPE, PremisTerms.STORAGE_LOCATION, false, dataSourceGraphs);
    }

    private StoredDefinedFolder readDefinedFolder(RepositoryConnection connection, IRI definedFolder, IRI internalGraph,
                                                  Map<IRI, String> dataSourceShortNameByGraph, Map<String, String> sourceLocationByShortName) {
        String name = null;
        String suggestedRootPath = null;
        IRI graphOfFolder = null;
        try (var statements = connection.getStatements(definedFolder, null, null, false, dataSourceShortNameByGraph.keySet().toArray(new Resource[0]))) {
            for (Statement statement : statements) {
                IRI graph = (IRI) statement.getContext();
                boolean isInternalStatement = graph.equals(internalGraph);
                if (graphOfFolder == null || isInternalStatement) graphOfFolder = graph;
                if (statement.getPredicate().equals(RDFS.LABEL) && (name == null || isInternalStatement)) name = statement.getObject().stringValue();
                if (statement.getPredicate().equals(PremisTerms.VALUE)) suggestedRootPath = statement.getObject().stringValue();
            }
        }
        String dataSourceShortName = graphOfFolder == null ? null : dataSourceShortNameByGraph.get(graphOfFolder);
        DataSourceKind dataSourceKind = DataSourceKind.fromIsInternal(graphOfFolder == null || graphOfFolder.equals(internalGraph));
        if (suggestedRootPath == null && dataSourceKind == DataSourceKind.EXTERNAL) suggestedRootPath = sourceLocationByShortName.get(dataSourceShortName);

        String rootPath = null;
        boolean isRecursive = true;
        Set<MediaKind> includedMediaKinds = EnumSet.noneOf(MediaKind.class);
        List<String> includedPatterns = new ArrayList<>();
        List<String> excludedPatterns = new ArrayList<>();
        boolean areHiddenFilesIncluded = false;
        boolean areSidecarFilesIncluded = false;
        FileNameDateFormat fileNameDateFormat = null;
        try (var statements = connection.getStatements(definedFolder, null, null, false, projectPropertyGraph())) {
            for (Statement statement : statements) {
                IRI predicate = statement.getPredicate();
                String value = statement.getObject().stringValue();
                if (predicate.equals(PremisTerms.VALUE)) rootPath = value;
                else if (predicate.equals(IS_RECURSIVE)) isRecursive = booleanValueOf(statement, true);
                else if (predicate.equals(INCLUDED_MEDIA_KIND)) enumValueOf(MediaKind.class, value).ifPresent(includedMediaKinds::add);
                else if (predicate.equals(INCLUDED_PATTERN)) includedPatterns.add(value);
                else if (predicate.equals(EXCLUDED_PATTERN)) excludedPatterns.add(value);
                else if (predicate.equals(ARE_HIDDEN_FILES_INCLUDED)) areHiddenFilesIncluded = booleanValueOf(statement, false);
                else if (predicate.equals(ARE_SIDECAR_FILES_INCLUDED)) areSidecarFilesIncluded = booleanValueOf(statement, false);
                else if (predicate.equals(FILE_NAME_DATE_FORMAT)) fileNameDateFormat = enumValueOf(FileNameDateFormat.class, value).orElse(null);
            }
        }
        Collections.sort(includedPatterns);
        Collections.sort(excludedPatterns);
        return new StoredDefinedFolder(definedFolder, name == null || name.isBlank() ? "Unnamed folder" : name, dataSourceKind, dataSourceShortName, rootPath,
                suggestedRootPath, new DefinedFolderSettingsDto(isRecursive, includedMediaKinds, includedPatterns, excludedPatterns, areHiddenFilesIncluded, areSidecarFilesIncluded, fileNameDateFormat));
    }

    private static boolean booleanValueOf(Statement statement, boolean defaultValue) {
        return statement.getObject() instanceof Literal literal ? literal.getLabel().equals("true") || literal.getLabel().equals("1") : defaultValue;
    }

    private static <E extends Enum<E>> Optional<E> enumValueOf(Class<E> enumClass, String name) {
        try {
            return Optional.of(Enum.valueOf(enumClass, name));
        } catch (IllegalArgumentException unknownValue) {
            return Optional.empty();
        }
    }

    /** Writes the path and the settings of a folder in the project property graph, in place of the former ones. */
    static void writePathAndSettings(RepositoryConnection connection, IRI definedFolder, String rootPath, DefinedFolderSettingsDto settings) {
        IRI graph = projectPropertyGraph();
        connection.remove(definedFolder, null, null, graph);
        connection.add(definedFolder, RDF.TYPE, DEFINED_FOLDER_TYPE, graph);
        connection.add(definedFolder, PremisTerms.VALUE, VALUE_FACTORY.createLiteral(rootPath), graph);
        connection.add(definedFolder, IS_RECURSIVE, VALUE_FACTORY.createLiteral(settings.isRecursive()), graph);
        for (MediaKind mediaKind : settings.includedMediaKinds()) connection.add(definedFolder, INCLUDED_MEDIA_KIND, VALUE_FACTORY.createLiteral(mediaKind.name()), graph);
        for (String pattern : settings.includedPatterns()) connection.add(definedFolder, INCLUDED_PATTERN, VALUE_FACTORY.createLiteral(pattern), graph);
        for (String pattern : settings.excludedPatterns()) connection.add(definedFolder, EXCLUDED_PATTERN, VALUE_FACTORY.createLiteral(pattern), graph);
        connection.add(definedFolder, ARE_HIDDEN_FILES_INCLUDED, VALUE_FACTORY.createLiteral(settings.areHiddenFilesIncluded()), graph);
        connection.add(definedFolder, ARE_SIDECAR_FILES_INCLUDED, VALUE_FACTORY.createLiteral(settings.areSidecarFilesIncluded()), graph);
        if (settings.fileNameDateFormat() != null) connection.add(definedFolder, FILE_NAME_DATE_FORMAT, VALUE_FACTORY.createLiteral(settings.fileNameDateFormat().name()), graph);
    }

    public static void deletePathAndSettings(RepositoryConnection connection, IRI definedFolder) {
        connection.remove(definedFolder, null, null, projectPropertyGraph());
    }
}
