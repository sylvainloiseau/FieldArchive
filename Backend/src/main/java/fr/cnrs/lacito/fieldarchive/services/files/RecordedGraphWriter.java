package fr.cnrs.lacito.fieldarchive.services.files;

import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;

import java.util.*;

/**
 * Writes in one graph and records what really changed: the statements added that were not there, those removed that
 * were. It gives the changes to undo, the entities created and the entities to date. The caller holds the transaction.
 */
public final class RecordedGraphWriter {

    private final RepositoryConnection connection;
    private final IRI graph;
    private final Set<Statement> addedStatements = new LinkedHashSet<>();
    private final Set<Statement> removedStatements = new LinkedHashSet<>();
    private final Map<Resource, Boolean> wasInGraphBySubject = new LinkedHashMap<>();

    public RecordedGraphWriter(RepositoryConnection connection, IRI graph) {
        this.connection = connection;
        this.graph = graph;
    }

    public RepositoryConnection connection() {
        return connection;
    }

    public IRI graph() {
        return graph;
    }

    public void add(IRI subject, IRI predicate, Value object) {
        if (connection.hasStatement(subject, predicate, object, false, graph)) return;
        rememberSubject(subject);
        connection.add(subject, predicate, object, graph);
        Statement statement = withoutContext(subject, predicate, object);
        if (!removedStatements.remove(statement)) addedStatements.add(statement);
    }

    /** Removes the statements matching a pattern, null meaning any. */
    public void remove(Resource subject, IRI predicate, Value object) {
        List<Statement> statementsToRemove = new ArrayList<>();
        try (var statements = connection.getStatements(subject, predicate, object, false, graph)) {
            for (Statement statement : statements) statementsToRemove.add(withoutContext(statement.getSubject(), statement.getPredicate(), statement.getObject()));
        }
        for (Statement statement : statementsToRemove) {
            rememberSubject(statement.getSubject());
            connection.remove(statement, graph);
            if (!addedStatements.remove(statement)) removedStatements.add(statement);
        }
    }

    /** Before the first change of a subject. */
    private void rememberSubject(Resource subject) {
        if (!wasInGraphBySubject.containsKey(subject)) wasInGraphBySubject.put(subject, connection.hasStatement(subject, null, null, false, graph));
    }

    static Statement withoutContext(Resource subject, IRI predicate, Value object) {
        return SimpleValueFactory.getInstance().createStatement(subject, predicate, object);
    }

    public Set<Statement> addedStatements() {
        return addedStatements;
    }

    public Set<Statement> removedStatements() {
        return removedStatements;
    }

    public boolean hasChanges() {
        return !addedStatements.isEmpty() || !removedStatements.isEmpty();
    }

    /** The subjects of the statements added or removed. */
    public Set<Resource> changedSubjects() {
        Set<Resource> changedSubjects = new LinkedHashSet<>();
        addedStatements.forEach(statement -> changedSubjects.add(statement.getSubject()));
        removedStatements.forEach(statement -> changedSubjects.add(statement.getSubject()));
        return changedSubjects;
    }

    /** Those that had statements in the graph before the change. */
    public Set<Resource> changedSubjectsAlreadyInGraph() {
        Set<Resource> changedSubjects = changedSubjects();
        changedSubjects.removeIf(subject -> !wasInGraphBySubject.getOrDefault(subject, true));
        return changedSubjects;
    }
}
