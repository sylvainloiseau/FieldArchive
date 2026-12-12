package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.model.vocabulary.SKOS;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.*;

/**
 * A condensed, searchable digest of the RiC-O ontology, the only ontology the
 * natural-language agents read (the other ontologies are known to them only through how the
 * project data uses them, see {@link UsageProfileService}). Built once, lazily, from
 * {@code rico.rdf}; its text is byte-identical from one call to the next, so it can sit in
 * the cached part of the prompt.
 */
@Service
public class RicoDigestService {

    private static final Logger LOGGER = LoggerFactory.getLogger(RicoDigestService.class);

    private static final String RICO_FILE = "ontologies/rico.rdf";
    private final boolean areScopeNotesIncluded;
    private volatile RicoDigest cachedDigest;

    public RicoDigestService(@org.springframework.beans.factory.annotation.Value("${fieldarchive.nlquery.rico-scope-notes:true}") boolean areScopeNotesIncluded) {
        this.areScopeNotesIncluded = areScopeNotesIncluded;
    }

    public enum RicoTermKind { CLASS, OBJECT_PROPERTY, DATATYPE_PROPERTY }

    public static final class RicoTermEntry {
        public String iri;
        public String curie;
        public RicoTermKind kind;
        public String labelEn;
        public String labelFr;
        public List<String> allLabels = new ArrayList<>();
        public List<String> superIris = new ArrayList<>();
        public List<String> domainIris = new ArrayList<>();
        public List<String> rangeIris = new ArrayList<>();
        public String inverseIri;
        public boolean isFunctional;
        public String definition;
        public String scopeNote;
        public String renderedText;                 // the rendered digest entry
        Set<String> labelWords = new HashSet<>();
        Set<String> definitionWords = new HashSet<>();
        Set<String> scopeNoteWords = new HashSet<>();
    }

    private static final class RicoDigest {
        String text;
        Map<String, RicoTermEntry> entryByIri = new LinkedHashMap<>();
        Set<String> ricoTypeAndSubclassIris = new HashSet<>();   // rico:Type and its transitive subclasses
    }

    private RicoDigest digestBuiltOnce() {
        RicoDigest digest = cachedDigest;
        if (digest == null) {
            synchronized (this) {
                if (cachedDigest == null) {
                    cachedDigest = buildDigest();
                    LOGGER.info("RiC-O digest: {} terms, {} characters (~{} tokens)",
                            cachedDigest.entryByIri.size(), cachedDigest.text.length(), cachedDigest.text.length() / 4);
                }
                digest = cachedDigest;
            }
        }
        return digest;
    }

    /** The full digest, in a fixed order (classes by hierarchy then name, then properties by name). */
    public String digestText() {
        return digestBuiltOnce().text;
    }

    public RicoTermEntry entryOf(String iri) {
        return digestBuiltOnce().entryByIri.get(iri);
    }

    public Collection<RicoTermEntry> allEntries() {
        return digestBuiltOnce().entryByIri.values();
    }

    /** rico:Type and all its subclasses: the RiC-O vocabulary ("terminology") classes. */
    public Set<String> ricoTypeAndSubclassIris() {
        return digestBuiltOnce().ricoTypeAndSubclassIris;
    }

    /** Entries matching a text: labels (every language) weigh most, then definitions, then scope notes. */
    public List<RicoTermEntry> searchEntries(String searchText, int limit) {
        Map<RicoTermEntry, Double> scoreByEntry = scoreByEntryFor(searchText);
        List<RicoTermEntry> entries = new ArrayList<>(scoreByEntry.keySet());
        entries.sort((a, b) -> Double.compare(scoreByEntry.get(b), scoreByEntry.get(a)));
        return entries.subList(0, Math.min(limit, entries.size()));
    }

    /**
     * RiC-O properties relevant to a word, directly or through their range class: "gender" gives
     * {@code rico:hasOrHadDemographicGroup}, whose range {@code rico:DemographicGroup} is defined
     * with "gender, (biological) sex".
     */
    public List<String> propertyIrisRelatedTo(String searchText, int limit) {
        Map<RicoTermEntry, Double> scoreByEntry = scoreByEntryFor(searchText);
        Map<String, Double> scoreByPropertyIri = new HashMap<>();
        for (Map.Entry<RicoTermEntry, Double> scoredEntry : scoreByEntry.entrySet()) {
            RicoTermEntry matchedEntry = scoredEntry.getKey();
            if (matchedEntry.kind != RicoTermKind.CLASS) {
                scoreByPropertyIri.merge(matchedEntry.iri, scoredEntry.getValue(), Math::max);
            } else {
                for (RicoTermEntry propertyEntry : digestBuiltOnce().entryByIri.values()) {
                    if (propertyEntry.kind == RicoTermKind.OBJECT_PROPERTY && propertyEntry.rangeIris.contains(matchedEntry.iri)) {
                        scoreByPropertyIri.merge(propertyEntry.iri, scoredEntry.getValue() * 0.9, Math::max);
                    }
                }
            }
        }
        List<String> propertyIris = new ArrayList<>(scoreByPropertyIri.keySet());
        propertyIris.sort((a, b) -> Double.compare(scoreByPropertyIri.get(b), scoreByPropertyIri.get(a)));
        return propertyIris.subList(0, Math.min(limit, propertyIris.size()));
    }

    private Map<RicoTermEntry, Double> scoreByEntryFor(String searchText) {
        Set<String> searchWords = TextNormalizer.foldedContentWords(searchText);
        Map<RicoTermEntry, Double> scoreByEntry = new HashMap<>();
        if (searchWords.isEmpty()) return scoreByEntry;
        for (RicoTermEntry entry : digestBuiltOnce().entryByIri.values()) {
            double score = 0;
            for (String searchWord : searchWords) {
                if (entry.labelWords.contains(searchWord)) score += 3;
                else if (entry.definitionWords.contains(searchWord)) score += 1;
                else if (entry.scopeNoteWords.contains(searchWord)) score += 0.5;
            }
            if (score > 0) scoreByEntry.put(entry, score);
        }
        return scoreByEntry;
    }

    // =========================
    //  Building
    // =========================

    private RicoDigest buildDigest() {
        Model model;
        try (InputStream ricoStream = new ClassPathResource(RICO_FILE).getInputStream()) {
            model = Rio.parse(ricoStream, "", RDFFormat.RDFXML);
        } catch (Exception e) {
            System.err.println("WARNING: cannot read " + RICO_FILE + " for the RiC-O digest: " + e.getMessage());
            RicoDigest empty = new RicoDigest();
            empty.text = "(RiC-O digest unavailable)";
            return empty;
        }

        RicoDigest digest = new RicoDigest();
        // only these three: the digest names RiC-O terms and their literal ranges, anything else stays a full IRI
        Map<String, String> namespaceByPrefix = Map.of("rico", RdfNamespaces.RICO_NAMESPACE,
                "xsd", RdfNamespaces.XSD_NAMESPACE, "rdfs", RdfNamespaces.RDFS_NAMESPACE);

        List<RicoTermEntry> classes = new ArrayList<>();
        List<RicoTermEntry> properties = new ArrayList<>();
        for (Resource subject : model.filter(null, RDF.TYPE, OWL.CLASS).subjects()) {
            if (subject instanceof IRI iri && iri.stringValue().startsWith(RdfNamespaces.RICO_NAMESPACE)) classes.add(buildEntry(model, iri, RicoTermKind.CLASS, namespaceByPrefix));
        }
        for (Resource subject : model.filter(null, RDF.TYPE, OWL.OBJECTPROPERTY).subjects()) {
            if (subject instanceof IRI iri && iri.stringValue().startsWith(RdfNamespaces.RICO_NAMESPACE)) properties.add(buildEntry(model, iri, RicoTermKind.OBJECT_PROPERTY, namespaceByPrefix));
        }
        for (Resource subject : model.filter(null, RDF.TYPE, OWL.DATATYPEPROPERTY).subjects()) {
            if (subject instanceof IRI iri && iri.stringValue().startsWith(RdfNamespaces.RICO_NAMESPACE)) properties.add(buildEntry(model, iri, RicoTermKind.DATATYPE_PROPERTY, namespaceByPrefix));
        }

        // classes: depth in the hierarchy, then name; properties: by name — a fixed order keeps the text cacheable
        Map<String, RicoTermEntry> classEntryByIri = new HashMap<>();
        classes.forEach(classEntry -> classEntryByIri.put(classEntry.iri, classEntry));
        classes.sort(Comparator.comparingInt((RicoTermEntry classEntry) -> hierarchyDepth(classEntry, classEntryByIri, new HashSet<>())).thenComparing(classEntry -> classEntry.curie));
        properties.sort(Comparator.comparing(propertyEntry -> propertyEntry.curie));

        // rico:Type and its subclasses
        String ricoTypeIri = RdfNamespaces.RICO_NAMESPACE + "Type";
        digest.ricoTypeAndSubclassIris.add(ricoTypeIri);
        boolean hasGrown = true;
        while (hasGrown) {
            hasGrown = false;
            for (RicoTermEntry classEntry : classes) {
                if (!digest.ricoTypeAndSubclassIris.contains(classEntry.iri) && classEntry.superIris.stream().anyMatch(digest.ricoTypeAndSubclassIris::contains)) {
                    digest.ricoTypeAndSubclassIris.add(classEntry.iri);
                    hasGrown = true;
                }
            }
        }

        StringBuilder renderedDigestText = new StringBuilder();
        renderedDigestText.append("RiC-O (Records in Contexts ontology), prefix rico: <").append(RdfNamespaces.RICO_NAMESPACE).append(">\n");
        renderedDigestText.append("Classes (").append(classes.size()).append("):\n");
        for (RicoTermEntry classEntry : classes) { renderedDigestText.append(classEntry.renderedText); digest.entryByIri.put(classEntry.iri, classEntry); }
        renderedDigestText.append("\nProperties (").append(properties.size()).append("):\n");
        for (RicoTermEntry propertyEntry : properties) { renderedDigestText.append(propertyEntry.renderedText); digest.entryByIri.put(propertyEntry.iri, propertyEntry); }
        digest.text = renderedDigestText.toString();
        return digest;
    }

    private static int hierarchyDepth(RicoTermEntry classEntry, Map<String, RicoTermEntry> classEntryByIri, Set<String> visitedIris) {
        if (!visitedIris.add(classEntry.iri)) return 0;
        int deepest = 0;
        for (String superIri : classEntry.superIris) {
            RicoTermEntry superEntry = classEntryByIri.get(superIri);
            if (superEntry != null) deepest = Math.max(deepest, 1 + hierarchyDepth(superEntry, classEntryByIri, visitedIris));
        }
        return deepest;
    }

    private RicoTermEntry buildEntry(Model model, IRI termIri, RicoTermKind kind, Map<String, String> namespaceByPrefix) {
        RicoTermEntry entry = new RicoTermEntry();
        entry.iri = termIri.stringValue();
        entry.curie = NamespacePrefixes.toCurieOrBracketedIri(entry.iri, namespaceByPrefix);
        entry.kind = kind;

        for (Value value : model.filter(termIri, RDFS.LABEL, null).objects()) {
            if (!(value instanceof Literal literal)) continue;
            String language = literal.getLanguage().orElse("");
            entry.allLabels.add(literal.getLabel());
            if (language.equals("en") || (language.isEmpty() && entry.labelEn == null)) entry.labelEn = literal.getLabel();
            if (language.equals("fr")) entry.labelFr = literal.getLabel();
        }
        entry.definition = englishTextOf(model, termIri, List.of(RDFS.COMMENT, SKOS.DEFINITION));
        entry.scopeNote = englishTextOf(model, termIri, List.of(SKOS.SCOPE_NOTE));

        IRI superClassOrPropertyPredicate = kind == RicoTermKind.CLASS ? RDFS.SUBCLASSOF : RDFS.SUBPROPERTYOF;
        for (Value value : model.filter(termIri, superClassOrPropertyPredicate, null).objects()) {
            if (value instanceof IRI superIri && superIri.stringValue().startsWith(RdfNamespaces.RICO_NAMESPACE)) entry.superIris.add(superIri.stringValue());
        }
        if (kind != RicoTermKind.CLASS) {
            entry.domainIris = namedClassIrisOf(model, termIri, RDFS.DOMAIN);
            entry.rangeIris = namedClassIrisOf(model, termIri, RDFS.RANGE);
            for (Value value : model.filter(termIri, OWL.INVERSEOF, null).objects()) if (value instanceof IRI inverseIri) entry.inverseIri = inverseIri.stringValue();
            if (entry.inverseIri == null) {
                for (Resource inverseSubject : model.filter(null, OWL.INVERSEOF, termIri).subjects()) if (inverseSubject instanceof IRI inverseIri) entry.inverseIri = inverseIri.stringValue();
            }
            entry.isFunctional = model.contains(termIri, RDF.TYPE, OWL.FUNCTIONALPROPERTY);
        }
        Collections.sort(entry.superIris);

        for (String label : entry.allLabels) entry.labelWords.addAll(TextNormalizer.foldedContentWords(label));
        entry.labelWords.addAll(TextNormalizer.foldedContentWords(TextNormalizer.splitLocalName(IriNames.localNameOf(entry.iri))));
        if (entry.definition != null) entry.definitionWords.addAll(TextNormalizer.foldedContentWords(entry.definition));
        if (entry.scopeNote != null) entry.scopeNoteWords.addAll(TextNormalizer.foldedContentWords(entry.scopeNote));

        StringBuilder renderedText = new StringBuilder();
        renderedText.append("- ").append(entry.curie).append("  (").append(switch (kind) {
            case CLASS -> "class";
            case OBJECT_PROPERTY -> "object property";
            case DATATYPE_PROPERTY -> "datatype property";
        }).append(")");
        if (entry.labelEn != null) renderedText.append("  label: ").append(entry.labelEn);
        if (entry.labelFr != null) renderedText.append(" / ").append(entry.labelFr);
        if (!entry.superIris.isEmpty()) renderedText.append("  sub of: ").append(joinedCuries(entry.superIris, namespaceByPrefix));
        renderedText.append('\n');
        if (kind != RicoTermKind.CLASS) {
            renderedText.append("    ").append(entry.domainIris.isEmpty() ? "(any)" : "(" + joinedCuries(entry.domainIris, namespaceByPrefix).replace(", ", " | ") + ")")
                    .append(" → ").append(entry.rangeIris.isEmpty() ? "(any)" : joinedCuries(entry.rangeIris, namespaceByPrefix).replace(", ", " | "));
            if (entry.inverseIri != null) renderedText.append("   inverse: ").append(NamespacePrefixes.toCurieOrBracketedIri(entry.inverseIri, namespaceByPrefix));
            if (entry.isFunctional) renderedText.append("   [at most one value]");
            renderedText.append('\n');
        }
        if (entry.definition != null) renderedText.append("    def: ").append(entry.definition).append('\n');
        if (areScopeNotesIncluded && entry.scopeNote != null) renderedText.append("    scope: ").append(entry.scopeNote).append('\n');
        entry.renderedText = renderedText.toString();
        return entry;
    }

    private static String joinedCuries(List<String> iris, Map<String, String> namespaceByPrefix) {
        List<String> curies = new ArrayList<>();
        for (String iri : iris) curies.add(NamespacePrefixes.toCurieOrBracketedIri(iri, namespaceByPrefix));
        return String.join(", ", curies);
    }

    private static String englishTextOf(Model model, IRI termIri, List<IRI> predicates) {
        List<String> texts = new ArrayList<>();
        for (IRI predicate : predicates) {
            for (Value value : model.filter(termIri, predicate, null).objects()) {
                if (value instanceof Literal literal) {
                    String language = literal.getLanguage().orElse("");
                    if (language.isEmpty() || language.equals("en")) texts.add(literal.getLabel().replaceAll("\\s+", " ").trim());
                } else if (value instanceof Resource node) {
                    // skos notes may be structured: rdf:value inside a blank node
                    for (Value innerValue : model.filter(node, RDF.VALUE, null).objects()) {
                        if (innerValue instanceof Literal literal && literal.getLanguage().map(innerLanguage -> innerLanguage.equals("en")).orElse(true)) {
                            texts.add(literal.getLabel().replaceAll("\\s+", " ").trim());
                        }
                    }
                }
            }
        }
        return texts.isEmpty() ? null : String.join(" ", new LinkedHashSet<>(texts));
    }

    /** Named classes of a domain / range, flattening owl:unionOf. */
    private static List<String> namedClassIrisOf(Model model, IRI propertyIri, IRI domainOrRangePredicate) {
        Set<String> classIris = new TreeSet<>();
        for (Value value : model.filter(propertyIri, domainOrRangePredicate, null).objects()) {
            if (value instanceof IRI classIri) {
                classIris.add(classIri.stringValue());
            } else if (value instanceof Resource unionNode) {
                for (Value unionList : model.filter(unionNode, OWL.UNIONOF, null).objects()) {
                    Resource listNode = unionList instanceof Resource listResource ? listResource : null;
                    int visitedNodeCount = 0;
                    while (listNode != null && !RDF.NIL.equals(listNode) && visitedNodeCount++ < 100) {
                        for (Value firstValue : model.filter(listNode, RDF.FIRST, null).objects()) {
                            if (firstValue instanceof IRI memberClassIri) classIris.add(memberClassIri.stringValue());
                        }
                        Resource nextNode = null;
                        for (Value restValue : model.filter(listNode, RDF.REST, null).objects()) {
                            if (restValue instanceof Resource restNode) nextNode = restNode;
                        }
                        listNode = nextNode;
                    }
                }
            }
        }
        return new ArrayList<>(classIris);
    }
}
