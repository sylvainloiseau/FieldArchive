package fr.cnrs.lacito.fieldarchive.services.files.properties;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.files.RecordedGraphWriter;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.model.vocabulary.XSD;

import java.util.HashMap;
import java.util.Map;

/**
 * The triples of the technical properties (files-page.md §2.5). Those of a File follow the forms of the PREMIS
 * guidelines; a format and a representation type are entities reused by every file that has them. One instance per
 * transaction.
 */
public final class FileTechnicalPropertiesWriter {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final RecordedGraphWriter writer;
    private final RdfEntityService rdfEntityService;
    private final Map<String, IRI> namedEntityByTypeAndName = new HashMap<>();

    public FileTechnicalPropertiesWriter(RecordedGraphWriter writer, RdfEntityService rdfEntityService) {
        this.writer = writer;
        this.rdfEntityService = rdfEntityService;
    }

    /** Kept when the File has one, in any data source: it is the name the file had when it was first associated. */
    public void writeOriginalNameIfAbsent(IRI file, String fileName) {
        if (!hasValue(file, PremisTerms.ORIGINAL_NAME)) writer.add(file, PremisTerms.ORIGINAL_NAME, VALUE_FACTORY.createLiteral(fileName));
    }

    public void writeSize(IRI file, long sizeInBytes) {
        writer.remove(file, PremisTerms.SIZE, null);
        writer.add(file, PremisTerms.SIZE, VALUE_FACTORY.createLiteral(Long.toString(sizeInBytes), XSD.NON_NEGATIVE_INTEGER));
    }

    public void writeFormat(IRI file, String mimeType) {
        writer.remove(file, PremisTerms.FORMAT, null);
        if (mimeType != null) writer.add(file, PremisTerms.FORMAT, findOrCreateNamedEntity(PremisTerms.FILE_FORMAT, RDFS.LABEL, mimeType));
    }

    public void writeChecksum(IRI file, String sha256InHexadecimal) {
        IRI fixity = null;
        try (var statements = writer.connection().getStatements(file, PremisTerms.HAS_FIXITY, null, false, writer.graph())) {
            for (Statement statement : statements) {
                if (statement.getObject() instanceof IRI existingFixity && writer.connection().hasStatement(existingFixity, RDF.TYPE, PremisTerms.SHA_256, false, writer.graph())) fixity = existingFixity;
            }
        }
        if (fixity == null) {
            fixity = rdfEntityService.mintNewEntityIri(PremisTerms.FIXITY.stringValue());
            writer.add(fixity, RDF.TYPE, PremisTerms.FIXITY);
            writer.add(fixity, RDF.TYPE, PremisTerms.SHA_256);
            writer.add(file, PremisTerms.HAS_FIXITY, fixity);
        }
        writer.remove(fixity, PremisTerms.VALUE, null);
        writer.add(fixity, PremisTerms.VALUE, VALUE_FACTORY.createLiteral(sha256InHexadecimal));
    }

    /** On the Instantiation, when it has none. @param date {@code YYYY-MM-DD} */
    public void writeRecordingDateIfAbsent(IRI instantiation, String date) {
        if (!hasValue(instantiation, RicoDescriptionTerms.CREATION_DATE)) writer.add(instantiation, RicoDescriptionTerms.CREATION_DATE, VALUE_FACTORY.createLiteral(date, XSD.DATE));
    }

    public void writeRepresentationTypeIfAbsent(IRI instantiation, MediaKind mediaKind) {
        String representationTypeName = switch (mediaKind) {
            case AUDIO -> "Sound";
            case VIDEO -> "Moving image";
            case STILL_IMAGE -> "Still image";
            case DOCUMENT, ANNOTATION -> "Text";
            case OTHER -> null;
        };
        if (representationTypeName == null || hasValue(instantiation, RicoDescriptionTerms.HAS_REPRESENTATION_TYPE)) return;
        writer.add(instantiation, RicoDescriptionTerms.HAS_REPRESENTATION_TYPE,
                findOrCreateNamedEntity(RicoDescriptionTerms.REPRESENTATION_TYPE, RicoDescriptionTerms.NAME, representationTypeName));
    }

    private boolean hasValue(IRI entity, IRI predicate) {
        return writer.connection().hasStatement(entity, predicate, null, false);
    }

    /** The entity of a type that has a name, ignoring case, in any data source, the internal one first; created when there is none. */
    public IRI findOrCreateNamedEntity(IRI type, IRI namePredicate, String name) {
        return namedEntityByTypeAndName.computeIfAbsent(type + " " + name.toLowerCase(java.util.Locale.ROOT), absentKey -> {
            IRI foundEntity = null;
            try (var statements = writer.connection().getStatements(null, RDF.TYPE, type, false)) {
                for (Statement statement : statements) {
                    if (!(statement.getSubject() instanceof IRI entity) || !isNamed(entity, name)) continue;
                    if (writer.graph().equals(statement.getContext())) return entity;
                    if (foundEntity == null) foundEntity = entity;
                }
            }
            if (foundEntity != null) return foundEntity;
            IRI newEntity = rdfEntityService.mintNewEntityIri(type.stringValue());
            writer.add(newEntity, RDF.TYPE, type);
            writer.add(newEntity, namePredicate, VALUE_FACTORY.createLiteral(name));
            return newEntity;
        });
    }

    private boolean isNamed(IRI entity, String name) {
        for (String namePredicate : RdfEntityService.NAME_PREDICATES) {
            try (var statements = writer.connection().getStatements(entity, VALUE_FACTORY.createIRI(namePredicate), null, false)) {
                for (Statement statement : statements) if (statement.getObject().stringValue().trim().equalsIgnoreCase(name)) return true;
            }
        }
        return false;
    }
}
