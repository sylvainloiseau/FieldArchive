package fr.cnrs.lacito.fieldarchive.core;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;

/**
 * The PREMIS 3 terms that describe files and where they are stored, with the terms of other vocabularies used beside
 * them (plan: {@code .claude/plans/files-page.md}, §2). An Instantiation (also a {@code premis:Representation})
 * includes one or more {@code premis:File}; a File is stored at a storage location, whose {@code rdf:value} is a path
 * relative to the defined folder it is part of.
 */
public final class PremisTerms {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private PremisTerms() {}

    private static IRI premis(String localName) {
        return VALUE_FACTORY.createIRI(RdfNamespaces.PREMIS_NAMESPACE, localName);
    }

    private static IRI dcterms(String localName) {
        return VALUE_FACTORY.createIRI(RdfNamespaces.DCTERMS_NAMESPACE, localName);
    }

    public static final IRI FILE = premis("File");
    public static final IRI REPRESENTATION = premis("Representation");
    public static final IRI STORAGE_LOCATION = premis("StorageLocation");
    public static final IRI FIXITY = premis("Fixity");
    /** A File is stored at its storage location. A folder is not a File: see {@link #RELATION}. */
    public static final IRI STORED_AT = premis("storedAt");
    public static final IRI ORIGINAL_NAME = premis("originalName");
    public static final IRI SIZE = premis("size");
    public static final IRI HAS_FIXITY = premis("fixity");

    /** "includes": an Instantiation includes a File (Library of Congress list of the PREMIS relationships). */
    public static final IRI INCLUDES = VALUE_FACTORY.createIRI(RdfNamespaces.PREMIS_RELATIONSHIP_NAMESPACE, "inc");
    /** "is included in", the inverse of {@link #INCLUDES}: read, never written. */
    public static final IRI IS_INCLUDED_IN = VALUE_FACTORY.createIRI(RdfNamespaces.PREMIS_RELATIONSHIP_NAMESPACE, "isi");
    /** The type of a Fixity holding a SHA-256 checksum (Library of Congress list of the hash functions). */
    public static final IRI SHA_256 = VALUE_FACTORY.createIRI("http://id.loc.gov/vocabulary/preservation/cryptographicHashFunctions/sha256");

    /** The path of a storage location, the value of a checksum. */
    public static final IRI VALUE = RDF.VALUE;
    /** A storage location is part of its defined folder. */
    public static final IRI IS_PART_OF = dcterms("isPartOf");
    /** The entity that describes a folder (RecordSet, Record, RecordPart or Instantiation) is linked to the storage location of the folder. */
    public static final IRI RELATION = dcterms("relation");
    public static final IRI FORMAT = dcterms("format");
    public static final IRI FILE_FORMAT = dcterms("FileFormat");
}
