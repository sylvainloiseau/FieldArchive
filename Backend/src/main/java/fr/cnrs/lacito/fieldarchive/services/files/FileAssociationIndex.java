package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DescriptionLevel;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderRole;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.utils.NaturalOrder;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;

import java.util.*;

/**
 * The associations between paths and entities, read from the data source graphs: the Files, their storage locations and
 * the Instantiations that include them; the folders of Instantiations and of record resources ({@code dcterms:relation}
 * for both). A file or folder is found by its actual path, so that one seen through two defined folders is known in
 * both. Immutable; see {@link FileIndexService}.
 */
public final class FileAssociationIndex {

    /** A path in a defined folder, with its storage location (the defined folder itself for the empty path). */
    public record LocationReference(IRI storageLocation, String definedFolderIri, String relativePath) {}

    /** An Instantiation that includes a File, and the data source that says it. */
    public record Inclusion(IRI instantiation, DataSourceKind dataSourceKind, String dataSourceShortName) {}

    /** A {@code premis:File}. One without location, or that nothing includes, is not an association. */
    public static final class FileEntity {
        public final IRI iri;
        public final List<LocationReference> locations = new ArrayList<>();
        /** The internal inclusions first. */
        public final List<Inclusion> inclusions = new ArrayList<>();
        public String originalName;
        public Long sizeInBytes;
        public String checksum;

        FileEntity(IRI iri) {
            this.iri = iri;
        }

        /** The original name, else the name in the path of its first location. */
        public String displayName() {
            if (originalName != null) return originalName;
            return locations.isEmpty() ? iri.stringValue() : RelativePath.nameOf(locations.get(0).relativePath());
        }

        public boolean isIncluded() {
            return !inclusions.isEmpty();
        }
    }

    /** A folder associated with an entity. */
    public record FolderAssociation(IRI entity, FolderRole folderRole, LocationReference location, DataSourceKind dataSourceKind, String dataSourceShortName) {}

    private final Map<String, StoredDefinedFolder> definedFolderByIri;
    private final Map<IRI, FileEntity> fileByIri = new LinkedHashMap<>();
    private final Map<String, List<FileEntity>> filesByLocationKey = new HashMap<>();
    private final Map<String, List<FolderAssociation>> folderAssociationsByLocationKey = new HashMap<>();
    private final Map<IRI, List<FileEntity>> filesByInstantiation = new HashMap<>();
    private final Map<IRI, List<FolderAssociation>> folderAssociationsByEntity = new LinkedHashMap<>();
    private final Map<String, List<LocationReference>> locationsByLocationKey = new HashMap<>();

    private FileAssociationIndex(Map<String, StoredDefinedFolder> definedFolderByIri) {
        this.definedFolderByIri = definedFolderByIri;
    }

    /** @param describableEntityIndex says what a folder is, from the type of its entity */
    static FileAssociationIndex load(RepositoryConnection connection, List<StoredDefinedFolder> definedFolders, DescribableEntityIndex describableEntityIndex,
                                     IRI internalGraph, Map<IRI, String> dataSourceShortNameByGraph) {
        Map<String, StoredDefinedFolder> definedFolderByIri = new LinkedHashMap<>();
        for (StoredDefinedFolder definedFolder : definedFolders) definedFolderByIri.put(definedFolder.iri().stringValue(), definedFolder);
        FileAssociationIndex index = new FileAssociationIndex(definedFolderByIri);
        index.readGraphs(connection, describableEntityIndex, internalGraph, dataSourceShortNameByGraph);
        return index;
    }

    private void readGraphs(RepositoryConnection connection, DescribableEntityIndex describableEntityIndex, IRI internalGraph, Map<IRI, String> dataSourceShortNameByGraph) {
        Resource[] graphs = dataSourceShortNameByGraph.keySet().toArray(new Resource[0]);

        // 1. the storage locations that have a path in a defined folder, and the defined folders themselves
        Map<Resource, String> valueBySubject = new HashMap<>();
        forEach(connection, PremisTerms.VALUE, null, graphs, statement -> valueBySubject.putIfAbsent(statement.getSubject(), statement.getObject().stringValue()));
        Map<Value, LocationReference> locationByStorageLocation = new HashMap<>();
        for (StoredDefinedFolder definedFolder : definedFolderByIri.values()) {
            locationByStorageLocation.put(definedFolder.iri(), new LocationReference(definedFolder.iri(), definedFolder.iri().stringValue(), RelativePath.OF_DEFINED_FOLDER));
        }
        forEach(connection, PremisTerms.IS_PART_OF, null, graphs, statement -> {
            if (!(statement.getSubject() instanceof IRI storageLocation) || !definedFolderByIri.containsKey(statement.getObject().stringValue())) return;
            String relativePath = valueBySubject.containsKey(storageLocation) ? RelativePath.normalizeOrNull(valueBySubject.get(storageLocation)) : null;
            if (relativePath == null || relativePath.isEmpty()) return;
            LocationReference location = new LocationReference(storageLocation, statement.getObject().stringValue(), relativePath);
            if (locationByStorageLocation.putIfAbsent(storageLocation, location) == null) {
                locationsByLocationKey.computeIfAbsent(locationKeyOf(location), absentKey -> new ArrayList<>()).add(location);
            }
        });

        // 2. the Files
        forEach(connection, RDF.TYPE, PremisTerms.FILE, graphs, statement -> {
            if (statement.getSubject() instanceof IRI file) fileByIri.computeIfAbsent(file, FileEntity::new);
        });
        forEach(connection, PremisTerms.STORED_AT, null, graphs, statement -> {
            LocationReference location = locationByStorageLocation.get(statement.getObject());
            FileEntity file = fileByIri.get(statement.getSubject());
            if (location != null && file != null && !file.locations.contains(location)) file.locations.add(location);
        });
        forEach(connection, PremisTerms.ORIGINAL_NAME, null, graphs, statement -> {
            FileEntity file = fileByIri.get(statement.getSubject());
            if (file != null) file.originalName = statement.getObject().stringValue();
        });
        forEach(connection, PremisTerms.SIZE, null, graphs, statement -> {
            FileEntity file = fileByIri.get(statement.getSubject());
            if (file != null) file.sizeInBytes = longValueOrNullOf(statement.getObject());
        });
        forEach(connection, PremisTerms.HAS_FIXITY, null, graphs, statement -> {
            FileEntity file = fileByIri.get(statement.getSubject());
            if (file != null && statement.getObject() instanceof IRI fixity && connection.hasStatement(fixity, RDF.TYPE, PremisTerms.SHA_256, false, graphs)) {
                file.checksum = valueBySubject.get(fixity);
            }
        });

        // 3. which Instantiation includes them, in either direction
        forEach(connection, PremisTerms.INCLUDES, null, graphs, statement -> addInclusion(statement.getSubject(), statement.getObject(), statement, internalGraph, dataSourceShortNameByGraph));
        forEach(connection, PremisTerms.IS_INCLUDED_IN, null, graphs, statement -> addInclusion(statement.getObject(), statement.getSubject(), statement, internalGraph, dataSourceShortNameByGraph));

        // 4. the folders: dcterms:relation has other uses, only its links to a storage location count
        List<FolderAssociation> folderAssociations = new ArrayList<>();
        forEach(connection, PremisTerms.RELATION, null, graphs, statement -> {
            LocationReference location = locationByStorageLocation.get(statement.getObject());
            if (location != null && statement.getSubject() instanceof IRI entity && !fileByIri.containsKey(entity)) {
                FolderRole folderRole = isInstantiation(entity, connection, describableEntityIndex, graphs) ? FolderRole.INSTANTIATION : FolderRole.RECORD_RESOURCE;
                folderAssociations.add(new FolderAssociation(entity, folderRole, location, DataSourceKind.fromIsInternal(internalGraph.equals(statement.getContext())),
                        dataSourceShortNameByGraph.get(statement.getContext())));
            }
        });

        folderAssociations.sort(Comparator.comparing(association -> association.dataSourceKind() != DataSourceKind.INTERNAL));
        for (FolderAssociation folderAssociation : folderAssociations) {
            List<FolderAssociation> associationsOfLocation = folderAssociationsByLocationKey.computeIfAbsent(locationKeyOf(folderAssociation.location()), absentKey -> new ArrayList<>());
            boolean isAlreadyKnown = associationsOfLocation.stream().anyMatch(known -> known.entity().equals(folderAssociation.entity()));
            if (isAlreadyKnown) continue;
            associationsOfLocation.add(folderAssociation);
            folderAssociationsByEntity.computeIfAbsent(folderAssociation.entity(), absentEntity -> new ArrayList<>()).add(folderAssociation);
        }
        for (FileEntity file : fileByIri.values()) {
            file.inclusions.sort(Comparator.comparing(inclusion -> inclusion.dataSourceKind() != DataSourceKind.INTERNAL));
            for (LocationReference location : file.locations) {
                List<FileEntity> filesOfLocation = filesByLocationKey.computeIfAbsent(locationKeyOf(location), absentKey -> new ArrayList<>());
                if (!filesOfLocation.contains(file)) filesOfLocation.add(file);
            }
            for (Inclusion inclusion : file.inclusions) filesByInstantiation.computeIfAbsent(inclusion.instantiation(), absentInstantiation -> new ArrayList<>()).add(file);
        }
        // two Files for one path (two data sources): the one that is included first, and by the internal source, which can be changed
        for (List<FileEntity> files : filesByLocationKey.values()) files.sort(INCLUDED_THEN_INTERNAL_FIRST);
        filesByInstantiation.replaceAll((instantiation, files) -> withoutRepeatedPaths(files));
        for (List<FileEntity> files : filesByInstantiation.values()) files.sort(Comparator.comparing(FileEntity::displayName, NaturalOrder.COMPARATOR));
    }

    private static final Comparator<FileEntity> INCLUDED_THEN_INTERNAL_FIRST = Comparator.comparing((FileEntity file) -> !file.isIncluded())
            .thenComparing(file -> file.inclusions.stream().noneMatch(inclusion -> inclusion.dataSourceKind() == DataSourceKind.INTERNAL));

    /** One File per path: a file associated here, then described by its data source as well, is one file of the instantiation. */
    private List<FileEntity> withoutRepeatedPaths(List<FileEntity> files) {
        Set<String> knownLocationKeys = new HashSet<>();
        List<FileEntity> filesWithoutRepeatedPaths = new ArrayList<>();
        for (FileEntity file : files.stream().sorted(INCLUDED_THEN_INTERNAL_FIRST).toList()) {
            List<String> locationKeys = file.locations.stream().map(this::locationKeyOf).toList();
            if (!locationKeys.isEmpty() && knownLocationKeys.containsAll(locationKeys)) continue;
            knownLocationKeys.addAll(locationKeys);
            filesWithoutRepeatedPaths.add(file);
        }
        return filesWithoutRepeatedPaths;
    }

    private void addInclusion(Value instantiation, Value file, Statement statement, IRI internalGraph, Map<IRI, String> dataSourceShortNameByGraph) {
        FileEntity fileEntity = fileByIri.get(file);
        if (fileEntity == null || !(instantiation instanceof IRI instantiationIri)) return;
        DataSourceKind dataSourceKind = DataSourceKind.fromIsInternal(internalGraph.equals(statement.getContext()));
        boolean isAlreadyKnown = fileEntity.inclusions.stream().anyMatch(inclusion -> inclusion.instantiation().equals(instantiationIri));
        if (!isAlreadyKnown) fileEntity.inclusions.add(new Inclusion(instantiationIri, dataSourceKind, dataSourceShortNameByGraph.get(statement.getContext())));
        else if (dataSourceKind == DataSourceKind.INTERNAL) {
            fileEntity.inclusions.replaceAll(inclusion -> inclusion.instantiation().equals(instantiationIri)
                    ? new Inclusion(instantiationIri, dataSourceKind, dataSourceShortNameByGraph.get(statement.getContext())) : inclusion);
        }
    }

    /** A {@code premis:Representation} without RiC-O type is an Instantiation too. */
    private static boolean isInstantiation(IRI entity, RepositoryConnection connection, DescribableEntityIndex describableEntityIndex, Resource[] graphs) {
        DescribableEntityIndex.DescribableEntity describableEntity = describableEntityIndex.entityOf(entity);
        return describableEntity == null ? connection.hasStatement(entity, RDF.TYPE, PremisTerms.REPRESENTATION, false, graphs) : describableEntity.level() == DescriptionLevel.INSTANTIATION;
    }

    private static Long longValueOrNullOf(Value value) {
        try {
            return value instanceof Literal literal ? literal.integerValue().longValueExact() : null;
        } catch (ArithmeticException | IllegalArgumentException notANumber) {
            return null;
        }
    }

    private static void forEach(RepositoryConnection connection, IRI predicate, Value object, Resource[] graphs, java.util.function.Consumer<Statement> action) {
        if (graphs.length == 0) return; // no graph would mean every graph
        try (var statements = connection.getStatements(null, predicate, object, false, graphs)) {
            for (Statement statement : statements) action.accept(statement);
        }
    }

    // =========================
    //  Reading
    // =========================

    /** The actual path of an item, or null when its defined folder has no path on this computer. */
    public String actualPathOf(String definedFolderIri, String relativePath) {
        StoredDefinedFolder definedFolder = definedFolderByIri.get(definedFolderIri);
        return definedFolder == null || definedFolder.rootPath() == null ? null : actualPath(definedFolder.rootPath(), relativePath);
    }

    /** The actual path of a file: the path of its defined folder, "/", its relative path. */
    public static String actualPath(String rootPath, String relativePath) {
        if (relativePath.isEmpty()) return rootPath;
        return rootPath.endsWith("/") ? rootPath + relativePath : rootPath + "/" + relativePath;
    }

    /** What identifies a place: its actual path, or its defined folder and relative path when the folder is not located. */
    String locationKeyOf(String definedFolderIri, String relativePath) {
        String actualPath = actualPathOf(definedFolderIri, relativePath);
        return actualPath == null ? definedFolderIri + " " + relativePath : RelativePath.toNfc(actualPath);
    }

    private String locationKeyOf(LocationReference location) {
        return locationKeyOf(location.definedFolderIri(), location.relativePath());
    }

    /** The Files stored at a path, those that an Instantiation includes first. */
    public List<FileEntity> filesAt(String definedFolderIri, String relativePath) {
        return filesByLocationKey.getOrDefault(locationKeyOf(definedFolderIri, relativePath), List.of());
    }

    public List<FolderAssociation> folderAssociationsAt(String definedFolderIri, String relativePath) {
        return folderAssociationsByLocationKey.getOrDefault(locationKeyOf(definedFolderIri, relativePath), List.of());
    }

    /** Whether the file at a path is associated: an Instantiation includes it. */
    public boolean isFileAssociated(String definedFolderIri, String relativePath) {
        return filesAt(definedFolderIri, relativePath).stream().anyMatch(FileEntity::isIncluded);
    }

    /** The storage locations of a path, whatever refers to them. */
    public List<LocationReference> storageLocationsAt(String definedFolderIri, String relativePath) {
        return locationsByLocationKey.getOrDefault(locationKeyOf(definedFolderIri, relativePath), List.of());
    }

    /** Every storage location that has a path in a defined folder. */
    public List<LocationReference> storageLocations() {
        return locationsByLocationKey.values().stream().flatMap(List::stream).toList();
    }

    public FileEntity fileOf(IRI file) {
        return fileByIri.get(file);
    }

    public Collection<FileEntity> files() {
        return fileByIri.values();
    }

    /** The files of an Instantiation, in the natural order of their names. */
    public List<FileEntity> filesOfInstantiation(IRI instantiation) {
        return filesByInstantiation.getOrDefault(instantiation, List.of());
    }

    public List<FolderAssociation> folderAssociationsOf(IRI entity) {
        return folderAssociationsByEntity.getOrDefault(entity, List.of());
    }

    public Collection<FolderAssociation> folderAssociations() {
        return folderAssociationsByEntity.values().stream().flatMap(List::stream).toList();
    }

    public Map<String, StoredDefinedFolder> definedFolderByIri() {
        return Collections.unmodifiableMap(definedFolderByIri);
    }

    /** The relative path of a location in a defined folder: its own, or the one deduced from its actual path; null when it is elsewhere. */
    public String relativePathIn(String definedFolderIri, LocationReference location) {
        if (location.definedFolderIri().equals(definedFolderIri)) return location.relativePath();
        String rootPath = actualPathOf(definedFolderIri, RelativePath.OF_DEFINED_FOLDER);
        String actualPath = actualPathOf(location.definedFolderIri(), location.relativePath());
        if (rootPath == null || actualPath == null) return null;
        String rootPathInNfc = RelativePath.toNfc(rootPath);
        String actualPathInNfc = RelativePath.toNfc(actualPath);
        if (actualPathInNfc.equals(rootPathInNfc)) return RelativePath.OF_DEFINED_FOLDER;
        String startOfPathsInside = rootPathInNfc.endsWith("/") ? rootPathInNfc : rootPathInNfc + "/";
        return actualPathInNfc.startsWith(startOfPathsInside) ? actualPathInNfc.substring(startOfPathsInside.length()) : null;
    }
}
