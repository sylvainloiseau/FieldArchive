package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.services.InternalDataBookkeeping;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;

import java.util.*;

/**
 * Deletes the internal Files, storage locations and checksums that nothing refers to any more, once an association is
 * removed or an entity deleted. A File that the user has described is kept with its location; a defined folder is never
 * deleted here; no file of the disk is touched.
 */
public final class FileEntityCleaner {

    /** What the application writes on a File by itself: a File with another property has been described by the user. */
    private static final Set<IRI> PREDICATES_WRITTEN_BY_THE_APPLICATION = Set.of(RDF.TYPE, PremisTerms.ORIGINAL_NAME, PremisTerms.STORED_AT, PremisTerms.SIZE,
            PremisTerms.HAS_FIXITY, PremisTerms.FORMAT, SimpleValueFactory.getInstance().createIRI(InternalDataBookkeeping.DCTERMS_CREATED),
            SimpleValueFactory.getInstance().createIRI(InternalDataBookkeeping.DCTERMS_MODIFIED));

    private final RecordedGraphWriter writer;
    private int deletedFileCount;
    private int keptDescribedFileCount;

    public FileEntityCleaner(RecordedGraphWriter writer) {
        this.writer = writer;
    }

    public int deletedFileCount() {
        return deletedFileCount;
    }

    public int keptDescribedFileCount() {
        return keptDescribedFileCount;
    }

    /** What an entity refers to and that may be left without use once it is deleted: read it before deleting. */
    public static List<IRI> filesAndLocationsOf(RepositoryConnection connection, IRI entity, IRI internalGraph) {
        List<IRI> filesAndLocations = new ArrayList<>();
        for (IRI predicate : List.of(PremisTerms.INCLUDES, PremisTerms.STORED_AT, PremisTerms.RELATION, PremisTerms.HAS_FIXITY)) {
            filesAndLocations.addAll(objectsOf(connection, entity, predicate, internalGraph));
        }
        try (var statements = connection.getStatements(null, PremisTerms.IS_INCLUDED_IN, entity, false, internalGraph)) {
            for (Statement statement : statements) if (statement.getSubject() instanceof IRI file) filesAndLocations.add(file);
        }
        return filesAndLocations;
    }

    /** Deletes those of the given entities that are Files, locations or checksums without use. */
    public void deleteUnused(Collection<IRI> filesAndLocations) {
        for (IRI entity : filesAndLocations) {
            if (hasType(entity, PremisTerms.FILE)) deleteFileIfUnused(entity);
            else if (hasType(entity, PremisTerms.STORAGE_LOCATION)) deleteLocationIfUnused(entity);
            else if (hasType(entity, PremisTerms.FIXITY)) deleteIfUnused(entity);
        }
    }

    public void deleteFileIfUnused(IRI file) {
        RepositoryConnection connection = writer.connection();
        if (!hasType(file, PremisTerms.FILE)) return;
        // included by another Instantiation, whatever its data source
        if (connection.hasStatement(null, PremisTerms.INCLUDES, file, false) || connection.hasStatement(file, PremisTerms.IS_INCLUDED_IN, null, false)) return;
        if (connection.hasStatement(null, null, file, false, writer.graph())) return;
        if (isDescribedByUser(file)) {
            keptDescribedFileCount++;
            return;
        }
        List<IRI> locationsAndFixities = new ArrayList<>(objectsOf(connection, file, PremisTerms.STORED_AT, writer.graph()));
        locationsAndFixities.addAll(objectsOf(connection, file, PremisTerms.HAS_FIXITY, writer.graph()));
        writer.remove(file, null, null);
        deletedFileCount++;
        for (IRI entity : locationsAndFixities) {
            if (hasType(entity, PremisTerms.STORAGE_LOCATION)) deleteLocationIfUnused(entity);
            else if (hasType(entity, PremisTerms.FIXITY)) deleteIfUnused(entity);
        }
    }

    /** A location is part of a defined folder: a storage location without it is a shelf, or a defined folder. */
    public void deleteLocationIfUnused(IRI storageLocation) {
        if (writer.connection().hasStatement(storageLocation, PremisTerms.IS_PART_OF, null, false, writer.graph())) deleteIfUnused(storageLocation);
    }

    private void deleteIfUnused(IRI entity) {
        if (writer.connection().hasStatement(null, null, entity, false)) return;
        writer.remove(entity, null, null);
    }

    private boolean isDescribedByUser(IRI file) {
        try (var statements = writer.connection().getStatements(file, null, null, false, writer.graph())) {
            for (Statement statement : statements) {
                if (!PREDICATES_WRITTEN_BY_THE_APPLICATION.contains(statement.getPredicate())) return true;
                if (statement.getPredicate().equals(RDF.TYPE) && !statement.getObject().equals(PremisTerms.FILE)) return true;
            }
        }
        return false;
    }

    private boolean hasType(IRI entity, IRI type) {
        return writer.connection().hasStatement(entity, RDF.TYPE, type, false, writer.graph());
    }

    private static List<IRI> objectsOf(RepositoryConnection connection, IRI subject, IRI predicate, IRI graph) {
        List<IRI> objects = new ArrayList<>();
        try (var statements = connection.getStatements(subject, predicate, null, false, graph)) {
            for (Statement statement : statements) if (statement.getObject() instanceof IRI object) objects.add(object);
        }
        return objects;
    }
}
