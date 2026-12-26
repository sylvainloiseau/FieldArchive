package fr.cnrs.lacito.fieldarchive.core;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;

import java.util.List;

/**
 * The RiC-O classes and properties of the description chain of a file (files-page.md §2.6): Instantiation → record
 * resource → Event. The forward properties are those that go up the chain; the application writes them only, and reads
 * their inverses too.
 */
public final class RicoDescriptionTerms {

    private RicoDescriptionTerms() {}

    private static IRI rico(String localName) {
        return SimpleValueFactory.getInstance().createIRI(RdfNamespaces.RICO_NAMESPACE, localName);
    }

    public static final IRI INSTANTIATION = rico("Instantiation");
    public static final IRI RECORD_RESOURCE = rico("RecordResource");
    public static final IRI RECORD = rico("Record");
    public static final IRI RECORD_SET = rico("RecordSet");
    public static final IRI RECORD_PART = rico("RecordPart");
    public static final IRI EVENT = rico("Event");
    public static final IRI ACTIVITY = rico("Activity");
    public static final IRI ACTIVITY_TYPE = rico("ActivityType");
    public static final IRI DATE_TYPE = rico("Date");
    public static final IRI DOCUMENTARY_FORM_TYPE = rico("DocumentaryFormType");
    public static final IRI REPRESENTATION_TYPE = rico("RepresentationType");

    public static final IRI NAME = rico("name");
    public static final IRI IDENTIFIER = rico("identifier");
    public static final IRI TITLE = rico("title");
    public static final IRI DATE = rico("date");
    public static final IRI CREATION_DATE = rico("creationDate");
    public static final IRI BEGINNING_DATE = rico("beginningDate");
    public static final IRI END_DATE = rico("endDate");

    // Instantiation → record resource
    public static final IRI IS_DIGITAL_INSTANTIATION_OF = rico("isOrWasDigitalInstantiationOf");
    public static final List<IRI> INSTANTIATION_TO_RECORD_RESOURCE = List.of(IS_DIGITAL_INSTANTIATION_OF, rico("isOrWasInstantiationOf"), rico("isOrWasAnalogueInstantiationOf"));
    public static final List<IRI> RECORD_RESOURCE_TO_INSTANTIATION = List.of(rico("hasOrHadDigitalInstantiation"), rico("hasOrHadInstantiation"), rico("hasOrHadAnalogueInstantiation"));
    public static final IRI IS_ANALOGUE_INSTANTIATION_OF = rico("isOrWasAnalogueInstantiationOf");
    public static final IRI HAS_ANALOGUE_INSTANTIATION = rico("hasOrHadAnalogueInstantiation");

    // Record resource → the record resource that contains it
    public static final IRI IS_INCLUDED_IN = rico("isOrWasIncludedIn");
    public static final IRI IS_CONSTITUENT_OF = rico("isOrWasConstituentOf");
    public static final List<IRI> RECORD_RESOURCE_TO_CONTAINER = List.of(IS_INCLUDED_IN, IS_CONSTITUENT_OF, rico("isOrWasPartOf"));
    public static final List<IRI> CONTAINER_TO_RECORD_RESOURCE = List.of(rico("includesOrIncluded"), rico("hasOrHadConstituent"), rico("hasOrHadPart"));

    // Record resource → event
    public static final IRI DOCUMENTS = rico("documents");
    public static final IRI RESULTS_FROM = rico("resultsOrResultedFrom");
    public static final List<IRI> RECORD_RESOURCE_TO_EVENT = List.of(DOCUMENTS, RESULTS_FROM, rico("isAssociatedWithEvent"), rico("hasOrHadMainSubject"), rico("hasOrHadSubject"));
    public static final List<IRI> EVENT_TO_RECORD_RESOURCE = List.of(rico("documentedBy"), rico("resultsOrResultedIn"), rico("isEventAssociatedWith"),
            rico("isOrWasMainSubjectOf"), rico("isOrWasSubjectOf"));

    public static final IRI HAS_DATE = rico("isAssociatedWithDate");
    public static final IRI OCCURRED_AT_DATE = rico("occurredAtDate");
    public static final IRI HAS_ACTIVITY_TYPE = rico("hasActivityType");
    public static final IRI HAS_DOCUMENTARY_FORM_TYPE = rico("hasDocumentaryFormType");
    public static final IRI HAS_GENETIC_LINK = rico("hasGeneticLinkToRecordResource");
    public static final IRI HAS_REPRESENTATION_TYPE = rico("hasRepresentationType");
}
