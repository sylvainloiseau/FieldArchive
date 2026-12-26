package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FilesSettingsDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.NameTemplatesDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.TechnicalPropertyKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.ProjectService;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Component;

import java.util.*;

/** The files settings of the project: properties of the project itself, in the project property graph. */
@Component
public class FilesSettingsStore {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private static final IRI INSTANTIATION_NAME_TEMPLATE = app("instantiationNameTemplate");
    private static final IRI RECORD_RESOURCE_NAME_TEMPLATE = app("recordResourceNameTemplate");
    private static final IRI EVENT_NAME_TEMPLATE = app("eventNameTemplate");
    /** One comma-separated value, so that "none" differs from "never chosen". */
    private static final IRI WRITTEN_TECHNICAL_PROPERTIES = app("writtenTechnicalProperties");
    private static final IRI TRANSCRIPTION_EXTENSION = app("transcriptionExtension");
    private static final IRI SUBTITLE_EXTENSION = app("subtitleExtension");
    private static final IRI TRANSCRIPTION_WORD = app("transcriptionWord");

    private static IRI app(String localName) {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, localName);
    }

    public FilesSettingsDto getFilesSettings() {
        requireProjectOpen();
        String instantiationNameTemplate = null;
        String recordResourceNameTemplate = null;
        String eventNameTemplate = null;
        Set<TechnicalPropertyKind> technicalProperties = null;
        List<String> transcriptionExtensions = new ArrayList<>();
        List<String> subtitleExtensions = new ArrayList<>();
        List<String> transcriptionWords = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
             var statements = connection.getStatements(openProjectIri(), null, null, false, DefinedFolderStore.projectPropertyGraph())) {
            for (Statement statement : statements) {
                IRI predicate = statement.getPredicate();
                String value = statement.getObject().stringValue();
                if (predicate.equals(INSTANTIATION_NAME_TEMPLATE)) instantiationNameTemplate = value;
                else if (predicate.equals(RECORD_RESOURCE_NAME_TEMPLATE)) recordResourceNameTemplate = value;
                else if (predicate.equals(EVENT_NAME_TEMPLATE)) eventNameTemplate = value;
                else if (predicate.equals(WRITTEN_TECHNICAL_PROPERTIES)) technicalProperties = technicalPropertiesOf(value);
                else if (predicate.equals(TRANSCRIPTION_EXTENSION)) transcriptionExtensions.add(value);
                else if (predicate.equals(SUBTITLE_EXTENSION)) subtitleExtensions.add(value);
                else if (predicate.equals(TRANSCRIPTION_WORD)) transcriptionWords.add(value);
            }
        }
        return new FilesSettingsDto(new NameTemplatesDto(instantiationNameTemplate, recordResourceNameTemplate, eventNameTemplate), technicalProperties,
                transcriptionExtensions, subtitleExtensions, transcriptionWords);
    }

    private static Set<TechnicalPropertyKind> technicalPropertiesOf(String commaSeparatedNames) {
        Set<TechnicalPropertyKind> technicalProperties = EnumSet.noneOf(TechnicalPropertyKind.class);
        for (TechnicalPropertyKind kind : TechnicalPropertyKind.values()) if (List.of(commaSeparatedNames.split(",")).contains(kind.name())) technicalProperties.add(kind);
        return technicalProperties;
    }

    public FilesSettingsDto saveFilesSettings(FilesSettingsDto settings) {
        requireProjectOpen();
        IRI project = openProjectIri();
        IRI graph = DefinedFolderStore.projectPropertyGraph();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin();
            replace(connection, project, graph, INSTANTIATION_NAME_TEMPLATE, List.of(settings.nameTemplates().instantiation()));
            replace(connection, project, graph, RECORD_RESOURCE_NAME_TEMPLATE, List.of(settings.nameTemplates().recordResource()));
            replace(connection, project, graph, EVENT_NAME_TEMPLATE, List.of(settings.nameTemplates().event()));
            replace(connection, project, graph, WRITTEN_TECHNICAL_PROPERTIES, List.of(String.join(",", settings.technicalProperties().stream().map(Enum::name).sorted().toList())));
            replace(connection, project, graph, TRANSCRIPTION_EXTENSION, settings.transcriptionExtensions());
            replace(connection, project, graph, SUBTITLE_EXTENSION, settings.subtitleExtensions());
            replace(connection, project, graph, TRANSCRIPTION_WORD, settings.transcriptionWords());
            connection.commit();
        }
        return getFilesSettings();
    }

    private static void replace(RepositoryConnection connection, IRI project, IRI graph, IRI predicate, List<String> values) {
        connection.remove(project, predicate, null, graph);
        for (String value : values) connection.add(project, predicate, VALUE_FACTORY.createLiteral(value), graph);
    }

    private static IRI openProjectIri() {
        return ProjectService.projectIri(ProjectContext.getOpenProjectName(), VALUE_FACTORY);
    }

    private static void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
    }
}
