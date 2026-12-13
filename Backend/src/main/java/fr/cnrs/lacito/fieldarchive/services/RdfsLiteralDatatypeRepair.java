package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Repairs the literals of the internal data source typed {@code rdfs:Literal}: a class, not a datatype. The
 * entity editor wrote them for the values of a property added with the property selector (the range of
 * almost every RiC-O datatype property), until the backend turned such a datatype into a plain literal.
 * Each one becomes the plain literal of the same text, at project open and after a backup restore.
 */
@Service
public class RdfsLiteralDatatypeRepair {

    private static final Logger LOGGER = LoggerFactory.getLogger(RdfsLiteralDatatypeRepair.class);

    private final DataSourceService dataSourceService;
    private final ApplicationEventPublisher applicationEventPublisher;

    public RdfsLiteralDatatypeRepair(DataSourceService dataSourceService, ApplicationEventPublisher applicationEventPublisher) {
        this.dataSourceService = dataSourceService;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        retypeRdfsLiteralValuesAsPlainLiterals();
    }

    /** Rewrites every internal literal typed rdfs:Literal as a plain literal; answers how many were rewritten. */
    public int retypeRdfsLiteralValuesAsPlainLiterals() {
        if (!ProjectContext.isProjectOpen()) return 0;
        IRI internalGraph;
        try {
            internalGraph = dataSourceService.internalDataSourceGraphIri();
        } catch (NotFoundException noInternalDataSource) {
            return 0;
        }
        int rewrittenCount;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            List<Statement> rdfsLiteralStatements = new ArrayList<>();
            try (var statements = connection.getStatements(null, null, null, false, internalGraph)) {
                statements.forEach(statement -> {
                    if (statement.getObject() instanceof Literal literal && RDFS.LITERAL.equals(literal.getDatatype())) {
                        rdfsLiteralStatements.add(statement);
                    }
                });
            }
            if (rdfsLiteralStatements.isEmpty()) return 0;

            ValueFactory valueFactory = connection.getValueFactory();
            connection.begin();
            for (Statement statement : rdfsLiteralStatements) {
                connection.remove(statement, internalGraph);
                connection.add(statement.getSubject(), statement.getPredicate(),
                        valueFactory.createLiteral(statement.getObject().stringValue()), internalGraph);
            }
            connection.commit();
            rewrittenCount = rdfsLiteralStatements.size();
        }
        LOGGER.info("{} literal(s) typed rdfs:Literal rewritten as plain literals in {}", rewrittenCount, internalGraph);
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
        return rewrittenCount;
    }
}
