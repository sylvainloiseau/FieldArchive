package fr.cnrs.lacito.fieldarchive.services.question.agent.builtin;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.dtos.ClarificationKind;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionTranslationService;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CandidateEntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionClarificationDto;
import fr.cnrs.lacito.fieldarchive.dtos.MentionedEntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionHistoryEntryDto;
import fr.cnrs.lacito.fieldarchive.dtos.AgentStatusDto;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import fr.cnrs.lacito.fieldarchive.services.question.NamespacePrefixes;
import fr.cnrs.lacito.fieldarchive.services.question.RicoDigestService;
import fr.cnrs.lacito.fieldarchive.services.question.UsageProfileService;
import fr.cnrs.lacito.fieldarchive.services.question.agent.DirectAgent;
import fr.cnrs.lacito.fieldarchive.services.question.agent.AgentAnswer;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The built-in agent: a deterministic translator for a fixed set of question shapes, in French
 * and English. No AI, nothing to install, always available. It uses the same entity search,
 * validation and history as the LLM agents, and reuses past questions of the same shape.
 * Its vocabulary comes from the RiC-O digest, the project's usage profile and a small lexicon
 * ({@code nlquery/builtin-lexicon.json}); no other ontology file is read.
 */
@Component
public class BuiltinAgent implements DirectAgent {

    private static final Logger LOGGER = LoggerFactory.getLogger(BuiltinAgent.class);

    private static final String RICO_NAME_IRI = RdfNamespaces.RICO_NAMESPACE + "name";
    private static final String NEW_ENTITY_PLACEHOLDER_PREFIX = QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX;

    static final List<String> EXAMPLE_QUESTIONS = List.of(
            "list all persons", "liste des personnes", "how many records", "combien de lieux",
            "persons named Dupont", "records whose title contains chant", "show Marie Dupont",
            "create a person named Marie Dupont", "rename Marie Dupont to Marie Durand",
            "set the description of Marie Dupont to …", "add the gender 'masculine' to Jean Dupond",
            "delete Marie Dupont");

    private final RdfEntityService rdfEntityService;
    private final RicoDigestService ricoDigestService;
    private final UsageProfileService usageProfileService;
    private final QuestionHistoryService questionHistoryService;
    private final DataSourceService dataSourceService;
    private final NamespacePrefixes namespacePrefixes;

    private final Map<String, String> typeIriByLexiconPhrase = new HashMap<>();
    private final Map<String, String> propertyIriByLexiconPhrase = new HashMap<>();

    public BuiltinAgent(RdfEntityService rdfEntityService, RicoDigestService ricoDigestService, UsageProfileService usageProfileService,
                        QuestionHistoryService questionHistoryService, DataSourceService dataSourceService, NamespacePrefixes namespacePrefixes) {
        this.rdfEntityService = rdfEntityService;
        this.ricoDigestService = ricoDigestService;
        this.usageProfileService = usageProfileService;
        this.questionHistoryService = questionHistoryService;
        this.dataSourceService = dataSourceService;
        this.namespacePrefixes = namespacePrefixes;
        try (InputStream lexiconStream = new ClassPathResource("nlquery/builtin-lexicon.json").getInputStream()) {
            JsonNode lexicon = new ObjectMapper().readTree(lexiconStream);
            lexicon.path("types").fields().forEachRemaining(lexiconEntry -> typeIriByLexiconPhrase.put(lexiconEntry.getKey(), namespacePrefixes.expandCurie(lexiconEntry.getValue().asText())));
            lexicon.path("properties").fields().forEachRemaining(lexiconEntry -> propertyIriByLexiconPhrase.put(lexiconEntry.getKey(), namespacePrefixes.expandCurie(lexiconEntry.getValue().asText())));
        } catch (Exception failure) {
            LOGGER.warn("Cannot read nlquery/builtin-lexicon.json", failure);
        }
    }

    @Override public String id() { return "builtin"; }
    @Override public String label() { return "Built-in (no AI)"; }
    @Override public String model() { return "patterns"; }

    @Override
    public AgentStatusDto status() {
        AgentStatusDto agentStatus = new AgentStatusDto();
        agentStatus.agentId = id();
        agentStatus.label = label();
        agentStatus.model = model();
        agentStatus.isAvailable = true;
        agentStatus.isFree = true;
        return agentStatus;
    }

    // =========================
    //  Per-request context
    // =========================

    private final class TranslationContext {
        final String question;
        final List<QuestionClarificationDto> clarifications;
        final UsageProfileService.UsageProfile usageProfile = usageProfileService.currentUsageProfile();
        final IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        final List<String> lookups = new ArrayList<>();
        final Set<String> usedNamespacePrefixes = new LinkedHashSet<>();

        TranslationContext(String question, List<QuestionClarificationDto> clarifications) {
            this.question = question;
            this.clarifications = clarifications;
        }

        /** The CURIE of an IRI (or the bracketed IRI); its prefix is then declared by {@link #prefixDeclarations}. */
        String curieRecordingPrefix(String iri) {
            String curie = NamespacePrefixes.toCurieOrBracketedIri(iri, usageProfile.namespaceByPrefix);
            if (!curie.startsWith("<")) usedNamespacePrefixes.add(curie.substring(0, curie.indexOf(':')));
            return curie;
        }

        String prefixDeclarations() {
            StringBuilder declarations = new StringBuilder();
            for (String prefix : usedNamespacePrefixes) declarations.append("PREFIX ").append(prefix).append(": <").append(usageProfile.namespaceByPrefix.get(prefix)).append(">\n");
            return declarations.toString();
        }

        long entityCountOfType(String typeIri) {
            for (UsageProfileService.TypeUsage typeUsage : usageProfile.typeUsages) if (typeUsage.typeIri.equals(typeIri)) return typeUsage.entityCount;
            return 0;
        }

        UsageProfileService.PredicateUsage predicateUsageOf(String typeIri, String predicateIri) {
            for (UsageProfileService.TypeUsage typeUsage : usageProfile.typeUsages) {
                if (!typeUsage.typeIri.equals(typeIri)) continue;
                for (UsageProfileService.PredicateUsage predicateUsage : typeUsage.predicateUsages) if (predicateUsage.predicateIri.equals(predicateIri)) return predicateUsage;
            }
            return null;
        }
    }

    /** Thrown to stop at a CLARIFY or an explanation. */
    private static final class StopWithAnswer extends RuntimeException {
        final AgentAnswer output;
        StopWithAnswer(AgentAnswer output) { super(null, null, false, false); this.output = output; }
    }

    private static AgentAnswer newAgentAnswer(String proposalKind, String sparql, String explanation) {
        AgentAnswer agentAnswer = new AgentAnswer();
        agentAnswer.queryType = proposalKind;
        agentAnswer.sparql = sparql == null ? "" : sparql;
        agentAnswer.explanation = explanation;
        return agentAnswer;
    }

    // =========================
    //  Entry point
    // =========================

    @Override
    public DirectAgentAnswer translateQuestion(String question, List<QuestionClarificationDto> clarifications) {
        String normalizedQuestion = question.trim().replaceAll("[\\s?!.]+$", "").replaceAll("\\s+", " ");
        TranslationContext context = new TranslationContext(normalizedQuestion, clarifications == null ? List.of() : clarifications);
        try {
            AgentAnswer replayedAnswer = replayHistoryEntryOfSameShape(context);
            if (replayedAnswer != null) return new DirectAgentAnswer(replayedAnswer, context.lookups, List.of());
            for (QuestionShape questionShape : questionShapes()) {
                AgentAnswer agentAnswer = questionShape.apply(context);
                if (agentAnswer != null) return new DirectAgentAnswer(agentAnswer, context.lookups, List.of());
            }
        } catch (StopWithAnswer stop) {
            return new DirectAgentAnswer(stop.output, context.lookups, List.of());
        }
        AgentAnswer agentAnswer = newAgentAnswer("UNSUPPORTED", null,
                "The built-in agent does not understand this phrasing. It knows a fixed set of question shapes, such as the examples below. "
                        + "An AI agent (Claude, ChatGPT or a local model) can handle free-form questions.");
        return new DirectAgentAnswer(agentAnswer, context.lookups, EXAMPLE_QUESTIONS);
    }

    private interface QuestionShape { AgentAnswer apply(TranslationContext context); }

    private List<QuestionShape> questionShapes() {
        return List.of(this::translateCreate, this::translateRename, this::translateAddValue, this::translateSetValue, this::translateDelete,
                this::translateCount, this::translateFilterByName, this::translateFilterByContainedText, this::translateList, this::translateShow);
    }

    private static Matcher fullMatchOrNull(String regex, String foldedQuestion) {
        Matcher matcher = Pattern.compile(regex).matcher(foldedQuestion);
        return matcher.matches() ? matcher : null;
    }

    private static String capturedOriginalText(TextNormalizer.FoldedText foldedQuestion, Matcher matcher, String groupName) {
        String capturedText = foldedQuestion.originalSubstring(matcher.start(groupName), matcher.end(groupName)).trim();
        if (capturedText.length() >= 2 && ((capturedText.startsWith("'") && capturedText.endsWith("'")) || (capturedText.startsWith("\"") && capturedText.endsWith("\""))
                || (capturedText.startsWith("«") && capturedText.endsWith("»")) || (capturedText.startsWith("“") && capturedText.endsWith("”")))) {
            capturedText = capturedText.substring(1, capturedText.length() - 1).trim();
        }
        return capturedText;
    }

    private static String escapeSparqlStringLiteral(String literal) {
        return literal.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static final String OPTIONAL_ARTICLE_PATTERN = "(?:the |a |an |le |la |les |l'|un |une |des |du |de la |de l'|tous les |toutes les |all |every )?";

    // =========================
    //  Vocabulary
    // =========================

    private static String singularOf(String word) {
        if (word.endsWith("ies") && word.length() > 4) return word.substring(0, word.length() - 3) + "y";
        if ((word.endsWith("s") || word.endsWith("x")) && word.length() > 3) return word.substring(0, word.length() - 1);
        return word;
    }

    private static String phraseKey(String phrase) {
        List<String> singularWords = new ArrayList<>();
        for (String word : TextNormalizer.foldedTokens(phrase)) singularWords.add(singularOf(word));
        return String.join(" ", singularWords);
    }

    /** A class for a phrase: lexicon first, then types present in the data, then RiC-O labels. */
    private String typeIriForPhrase(TranslationContext context, String phrase) {
        String phraseKey = phraseKey(phrase.replaceFirst("^" + OPTIONAL_ARTICLE_PATTERN, ""));
        if (phraseKey.isEmpty()) return null;
        for (Map.Entry<String, String> lexiconOrRicoEntry : typeIriByLexiconPhrase.entrySet()) if (phraseKey(lexiconOrRicoEntry.getKey()).equals(phraseKey)) return lexiconOrRicoEntry.getValue();
        String bestTypeIri = null;
        long bestCount = -1;
        for (UsageProfileService.TypeUsage typeUsage : context.usageProfile.typeUsages) {
            if (phraseKey(TextNormalizer.splitLocalName(IriNames.localNameOf(typeUsage.typeIri))).equals(phraseKey) && typeUsage.entityCount > bestCount) {
                bestTypeIri = typeUsage.typeIri;
                bestCount = typeUsage.entityCount;
            }
        }
        if (bestTypeIri != null) return bestTypeIri;
        for (RicoDigestService.RicoTermEntry lexiconOrRicoEntry : ricoDigestService.allEntries()) {
            if (lexiconOrRicoEntry.kind != RicoDigestService.RicoTermKind.CLASS) continue;
            if (phraseKey(TextNormalizer.splitLocalName(IriNames.localNameOf(lexiconOrRicoEntry.iri))).equals(phraseKey)) return lexiconOrRicoEntry.iri;
            for (String label : lexiconOrRicoEntry.allLabels) if (phraseKey(label).equals(phraseKey)) return lexiconOrRicoEntry.iri;
        }
        return null;
    }

    /** A property for a phrase, on entities of the given types: lexicon, data usage, RiC-O labels. */
    private String propertyIriForPhrase(TranslationContext context, String phrase, List<String> typeIris) {
        String phraseKey = phraseKey(phrase.replaceFirst("^" + OPTIONAL_ARTICLE_PATTERN, ""));
        if (phraseKey.isEmpty()) return null;
        for (Map.Entry<String, String> lexiconOrRicoEntry : propertyIriByLexiconPhrase.entrySet()) if (phraseKey(lexiconOrRicoEntry.getKey()).equals(phraseKey)) return lexiconOrRicoEntry.getValue();
        for (String typeIri : typeIris) {
            for (UsageProfileService.TypeUsage typeUsage : context.usageProfile.typeUsages) {
                if (!typeUsage.typeIri.equals(typeIri)) continue;
                for (UsageProfileService.PredicateUsage predicateUsage : typeUsage.predicateUsages) {
                    if (phraseKey(TextNormalizer.splitLocalName(IriNames.localNameOf(predicateUsage.predicateIri))).equals(phraseKey)) return predicateUsage.predicateIri;
                }
            }
        }
        for (RicoDigestService.RicoTermEntry lexiconOrRicoEntry : ricoDigestService.allEntries()) {
            if (lexiconOrRicoEntry.kind == RicoDigestService.RicoTermKind.CLASS) continue;
            if (phraseKey(TextNormalizer.splitLocalName(IriNames.localNameOf(lexiconOrRicoEntry.iri))).equals(phraseKey)) return lexiconOrRicoEntry.iri;
            for (String label : lexiconOrRicoEntry.allLabels) if (phraseKey(label).equals(phraseKey)) return lexiconOrRicoEntry.iri;
        }
        return null;
    }

    // =========================
    //  Entity resolution
    // =========================

    /** One existing entity for a name, or a StopWithAnswer with a CLARIFY (none or several candidates). */
    private CandidateEntityDto resolveEntityByName(TranslationContext context, String name, String typeIri) {
        for (QuestionClarificationDto clarification : context.clarifications) {
            if (clarification.kind != ClarificationKind.ENTITY || clarification.entityIri == null) continue;
            CandidateEntityDto candidateEntity = rdfEntityService.candidateEntityOf(SimpleValueFactory.getInstance().createIRI(clarification.entityIri));
            if (candidateEntity != null && candidateEntity.displayName != null && isSameName(candidateEntity.displayName, name)) {
                context.lookups.add("decided by the user: \"" + name + "\" is <" + candidateEntity.iri + ">");
                return candidateEntity;
            }
        }
        List<CandidateEntityDto> candidateEntities = rdfEntityService.searchEntitiesByName(name, typeIri, 8);
        context.lookups.add("search_entities(\"" + name + "\") → " + candidateEntities.size() + (candidateEntities.size() == 1 ? " match" : " matches"));
        if (candidateEntities.size() == 1 || (!candidateEntities.isEmpty() && candidateEntities.get(0).nameMatchScore >= 0.9
                && (candidateEntities.size() == 1 || candidateEntities.get(1).nameMatchScore < 0.9))) {
            return candidateEntities.get(0);
        }
        AgentAnswer agentAnswer = newAgentAnswer("CLARIFY", null, candidateEntities.isEmpty()
                ? "No entity named \"" + name + "\" was found."
                : candidateEntities.size() + " entities match \"" + name + "\". Which one?");
        agentAnswer.clarifyKind = "ENTITY";
        for (CandidateEntityDto candidateEntity : candidateEntities) agentAnswer.candidateIris.add(candidateEntity.iri);
        throw new StopWithAnswer(agentAnswer);
    }

    private static boolean isSameName(String entityName, String requestedName) {
        List<String> entityNameTokens = TextNormalizer.foldedTokens(entityName);
        List<String> requestedNameTokens = TextNormalizer.foldedTokens(requestedName);
        if (entityNameTokens.equals(requestedNameTokens)) return true;
        if (entityNameTokens.size() != requestedNameTokens.size()) return false;
        for (int i = 0; i < entityNameTokens.size(); i++) if (TextNormalizer.levenshteinSimilarity(entityNameTokens.get(i), requestedNameTokens.get(i)) < 0.75) return false;
        return true;
    }

    // =========================
    //  Shapes
    // =========================

    private AgentAnswer translateCreate(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:create|add|new|creer|cree|creez|ajouter|ajoute|ajoutez)\\s+(?:a |an |un |une |new |nouvelle |nouvel |nouveau )?(?<type>[\\p{L}\\- ]+?)\\s+(?:named|called|nomme|nommee|appele|appelee|qui s'appelle)\\s+(?<name>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        String typeIri = typeIriForPhrase(context, capturedOriginalText(foldedQuestion, matcher, "type"));
        if (typeIri == null) return null;
        String name = capturedOriginalText(foldedQuestion, matcher, "name");
        String sparql = "INSERT DATA {\n  GRAPH <" + context.internalGraph + "> {\n    <" + NEW_ENTITY_PLACEHOLDER_PREFIX + "1> a " + context.curieRecordingPrefix(typeIri) + " ;\n      "
                + context.curieRecordingPrefix(RICO_NAME_IRI) + " \"" + escapeSparqlStringLiteral(name) + "\" .\n  }\n}";
        AgentAnswer agentAnswer = newAgentAnswer("UPDATE", context.prefixDeclarations() + sparql, "Creates a new " + IriNames.localNameOf(typeIri) + " named \"" + name + "\" (pattern: create).");
        AgentAnswer.NewEntity newEntity = new AgentAnswer.NewEntity();
        newEntity.placeholder = NEW_ENTITY_PLACEHOLDER_PREFIX + "1";
        newEntity.typeIri = typeIri;
        newEntity.name = name;
        agentAnswer.newEntities.add(newEntity);
        agentAnswer.targetEntityIri = NEW_ENTITY_PLACEHOLDER_PREFIX + "1";
        context.lookups.add("pattern: create");
        return agentAnswer;
    }

    private AgentAnswer translateRename(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:rename|renomme|renommer|renommez)\\s+(?<name>.+?)\\s+(?:to|as|into|en)\\s+(?<new>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        context.lookups.add("pattern: rename");
        CandidateEntityDto entity = resolveEntityByName(context, capturedOriginalText(foldedQuestion, matcher, "name"), null);
        String newName = capturedOriginalText(foldedQuestion, matcher, "new");
        String internalGraphClause = "GRAPH <" + context.internalGraph + ">";
        String sparql = "DELETE { " + internalGraphClause + " { <" + entity.iri + "> " + context.curieRecordingPrefix(RICO_NAME_IRI) + " ?old } }\n"
                + "INSERT { " + internalGraphClause + " { <" + entity.iri + "> " + context.curieRecordingPrefix(RICO_NAME_IRI) + " \"" + escapeSparqlStringLiteral(newName) + "\" } }\n"
                + "WHERE { OPTIONAL { " + internalGraphClause + " { <" + entity.iri + "> " + context.curieRecordingPrefix(RICO_NAME_IRI) + " ?old } } }";
        String note = entity.dataSourceKind == DataSourceKind.EXTERNAL
                ? " Its current name comes from the read-only source " + entity.dataSourceShortName + ": an internal name is added, the external one stays."
                : "";
        AgentAnswer agentAnswer = newAgentAnswer("UPDATE", context.prefixDeclarations() + sparql, "Renames \"" + entity.displayName + "\" to \"" + newName + "\" (pattern: rename)." + note);
        agentAnswer.targetEntityIri = entity.iri;
        return agentAnswer;
    }

    private AgentAnswer translateAddValue(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:add|ajoute|ajouter|ajoutez)\\s+" + OPTIONAL_ARTICLE_PATTERN + "(?<prop>[\\p{L}\\- ]+?)\\s+(?<value>'[^']+'|\"[^\"]+\"|«[^»]+»|\\S+)\\s+(?:to|a)\\s+(?<name>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        return translatePropertyValue(context, capturedOriginalText(foldedQuestion, matcher, "prop"), capturedOriginalText(foldedQuestion, matcher, "value"), capturedOriginalText(foldedQuestion, matcher, "name"), false);
    }

    private AgentAnswer translateSetValue(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:set|change|modify|mets|mettre|modifie|modifier|definis|definir)\\s+" + OPTIONAL_ARTICLE_PATTERN + "(?<prop>[\\p{L}\\- ]+?)\\s+(?:of|de|du|d')\\s*(?<name>.+?)\\s+(?:to|a|en|=)\\s+(?<value>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        return translatePropertyValue(context, capturedOriginalText(foldedQuestion, matcher, "prop"), capturedOriginalText(foldedQuestion, matcher, "value"), capturedOriginalText(foldedQuestion, matcher, "name"), true);
    }

    /** "set/add <property> <value> of/to <entity>", following the precedence rule: data usage, then RiC-O. */
    private AgentAnswer translatePropertyValue(TranslationContext context, String propertyPhrase, String value, String entityName, boolean isReplacing) {
        context.lookups.add(isReplacing ? "pattern: set a property" : "pattern: add a value");
        CandidateEntityDto entity = resolveEntityByName(context, entityName, null);
        String predicate = null;
        for (QuestionClarificationDto clarification : context.clarifications) {
            if (clarification.kind == ClarificationKind.ENCODING && clarification.encodingOptionId != null && clarification.encodingOptionId.contains("://")) predicate = clarification.encodingOptionId;
        }
        if (predicate == null) predicate = propertyIriForPhrase(context, propertyPhrase, entity.typeIris);
        if (predicate == null) return null;

        String entityType = entity.typeIris.stream().filter(typeIri -> context.predicateUsageOf(typeIri, RICO_NAME_IRI) != null || context.entityCountOfType(typeIri) > 0).findFirst()
                .orElse(entity.typeIris.isEmpty() ? null : entity.typeIris.get(0));
        UsageProfileService.PredicateUsage predicateUsage = entityType == null ? null : context.predicateUsageOf(entityType, predicate);
        RicoDigestService.RicoTermEntry ricoTermEntry = ricoDigestService.entryOf(predicate);
        boolean isObjectProperty = predicateUsage != null ? predicateUsage.valueKinds.stream().anyMatch(valueKind -> valueKind.startsWith("→"))
                : ricoTermEntry != null && ricoTermEntry.kind == RicoDigestService.RicoTermKind.OBJECT_PROPERTY;

        if (predicateUsage == null && !context.clarifications.stream().anyMatch(clarification -> clarification.kind == ClarificationKind.ENCODING)) {
            // Never used in this project: ask, rather than guess an encoding.
            AgentAnswer agentAnswer = newAgentAnswer("CLARIFY", null, "This project does not record \"" + propertyPhrase + "\" yet. How should it be recorded?");
            agentAnswer.clarifyKind = "ENCODING";
            List<String> options = new ArrayList<>();
            options.add(predicate);
            for (String optionPropertyIri : ricoDigestService.propertyIrisRelatedTo(propertyPhrase, 4)) if (!options.contains(optionPropertyIri) && options.size() < 3) options.add(optionPropertyIri);
            for (String optionPropertyIri : options) {
                RicoDigestService.RicoTermEntry optionRicoTermEntry = ricoDigestService.entryOf(optionPropertyIri);
                AgentAnswer.EncodingOption encodingOption = new AgentAnswer.EncodingOption();
                encodingOption.id = optionPropertyIri;
                encodingOption.label = NamespacePrefixes.toCurieOrBracketedIri(optionPropertyIri, context.usageProfile.namespaceByPrefix);
                encodingOption.description = optionRicoTermEntry != null && optionRicoTermEntry.definition != null ? optionRicoTermEntry.definition : "";
                encodingOption.basis = optionRicoTermEntry != null ? "RiC-O" : "configuration";
                boolean isOptionObjectProperty = optionRicoTermEntry != null && optionRicoTermEntry.kind == RicoDigestService.RicoTermKind.OBJECT_PROPERTY;
                encodingOption.exampleTriple = "<" + entity.displayName + "> " + encodingOption.label + (isOptionObjectProperty ? " <" + value + ">" : " \"" + value + "\"");
                encodingOption.statement = "Record " + propertyPhrase + " with " + encodingOption.label + (isOptionObjectProperty && optionRicoTermEntry != null && !optionRicoTermEntry.rangeIris.isEmpty()
                        ? " → a " + NamespacePrefixes.toCurieOrBracketedIri(optionRicoTermEntry.rangeIris.get(0), context.usageProfile.namespaceByPrefix) + " entity" : "") + ".";
                agentAnswer.encodingOptions.add(encodingOption);
            }
            throw new StopWithAnswer(agentAnswer);
        }

        String internalGraphClause = "GRAPH <" + context.internalGraph + ">";
        String entityIriTerm = "<" + entity.iri + ">";
        String predicateCurie = context.curieRecordingPrefix(predicate);
        String deleteClause = isReplacing ? "DELETE { " + internalGraphClause + " { " + entityIriTerm + " " + predicateCurie + " ?old } }\n" : "";
        String where = isReplacing ? "WHERE { OPTIONAL { " + internalGraphClause + " { " + entityIriTerm + " " + predicateCurie + " ?old } } }" : "WHERE { }";

        if (!isObjectProperty) {
            String literal = value;
            if (predicateUsage != null) {
                for (UsageProfileService.RecurringValue recurringValue : predicateUsage.recurringValues) {
                    if (!recurringValue.isIri && isSameName(recurringValue.value, value)) literal = recurringValue.value; // reuse the existing form
                }
            }
            String sparql = deleteClause + "INSERT { " + internalGraphClause + " { " + entityIriTerm + " " + predicateCurie + " \"" + escapeSparqlStringLiteral(literal) + "\" } }\n" + where;
            AgentAnswer agentAnswer = newAgentAnswer("UPDATE", context.prefixDeclarations() + sparql, (isReplacing ? "Sets " : "Adds ") + IriNames.localNameOf(predicate)
                    + " \"" + literal + "\" on \"" + entity.displayName + "\".");
            agentAnswer.targetEntityIri = entity.iri;
            return agentAnswer;
        }

        // Entity-valued: reuse an existing vocabulary entry, else create one of the property's range.
        String target = null;
        String targetLabel = value;
        if (predicateUsage != null) {
            for (UsageProfileService.RecurringValue recurringValue : predicateUsage.recurringValues) {
                if (recurringValue.isIri && recurringValue.entityName != null && isSameName(recurringValue.entityName, value)) {
                    target = recurringValue.value;
                    targetLabel = recurringValue.entityName;
                }
            }
        }
        if (target == null) {
            List<CandidateEntityDto> found = rdfEntityService.searchEntitiesByName(value, null, 5);
            if (!found.isEmpty() && found.get(0).nameMatchScore >= 0.9) {
                target = found.get(0).iri;
                targetLabel = found.get(0).displayName;
            }
        }
        AgentAnswer agentAnswer;
        if (target != null) {
            String sparql = deleteClause + "INSERT { " + internalGraphClause + " { " + entityIriTerm + " " + predicateCurie + " <" + target + "> } }\n" + where;
            agentAnswer = newAgentAnswer("UPDATE", context.prefixDeclarations() + sparql, (isReplacing ? "Sets " : "Adds ") + IriNames.localNameOf(predicate)
                    + " of \"" + entity.displayName + "\": the existing entry \"" + targetLabel + "\" is reused.");
        } else {
            String range = ricoTermEntry != null && !ricoTermEntry.rangeIris.isEmpty() ? ricoTermEntry.rangeIris.get(0)
                    : predicateUsage != null ? predicateUsage.valueKinds.stream().filter(valueKind -> valueKind.startsWith("→ ")).map(valueKind -> NamespacePrefixes.expandCurie(valueKind.substring(2), context.usageProfile.namespaceByPrefix)).findFirst().orElse(null)
                    : null;
            if (range == null || !range.contains("://")) {
                AgentAnswer clarification = newAgentAnswer("CLARIFY", null, "No existing entry matches \"" + value + "\" for " + IriNames.localNameOf(predicate) + ".");
                clarification.clarifyKind = "ENTITY";
                if (predicateUsage != null) for (UsageProfileService.RecurringValue recurringValue : predicateUsage.recurringValues) if (recurringValue.isIri) clarification.candidateIris.add(recurringValue.value);
                throw new StopWithAnswer(clarification);
            }
            String sparql = deleteClause + "INSERT { " + internalGraphClause + " { <" + NEW_ENTITY_PLACEHOLDER_PREFIX + "1> a " + context.curieRecordingPrefix(range) + " ; " + context.curieRecordingPrefix(RICO_NAME_IRI) + " \"" + escapeSparqlStringLiteral(value) + "\" .\n    "
                    + entityIriTerm + " " + predicateCurie + " <" + NEW_ENTITY_PLACEHOLDER_PREFIX + "1> } }\n" + where;
            agentAnswer = newAgentAnswer("UPDATE", context.prefixDeclarations() + sparql, "Creates the " + IriNames.localNameOf(range) + " \"" + value + "\" and links \"" + entity.displayName
                    + "\" to it with " + IriNames.localNameOf(predicate) + ".");
            AgentAnswer.NewEntity newEntity = new AgentAnswer.NewEntity();
            newEntity.placeholder = NEW_ENTITY_PLACEHOLDER_PREFIX + "1";
            newEntity.typeIri = range;
            newEntity.name = value;
            agentAnswer.newEntities.add(newEntity);
        }
        agentAnswer.targetEntityIri = entity.iri;
        return agentAnswer;
    }

    private AgentAnswer translateDelete(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:delete|remove|supprime|supprimer|supprimez|efface|effacer|effacez)\\s+" + OPTIONAL_ARTICLE_PATTERN + "(?<name>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        context.lookups.add("pattern: delete");
        CandidateEntityDto entity = resolveEntityByName(context, capturedOriginalText(foldedQuestion, matcher, "name"), null);
        if (entity.dataSourceKind != DataSourceKind.INTERNAL) {
            return newAgentAnswer("UNSUPPORTED", null, "\"" + entity.displayName + "\" comes only from the read-only source "
                    + entity.dataSourceShortName + ": there is nothing to delete in the project's own data.");
        }
        String internalGraphClause = "GRAPH <" + context.internalGraph + ">";
        String sparql = "DELETE { " + internalGraphClause + " { <" + entity.iri + "> ?p ?o } } WHERE { " + internalGraphClause + " { <" + entity.iri + "> ?p ?o } } ;\n"
                + "DELETE { " + internalGraphClause + " { ?s ?p2 <" + entity.iri + "> } } WHERE { " + internalGraphClause + " { ?s ?p2 <" + entity.iri + "> } }";
        AgentAnswer agentAnswer = newAgentAnswer("UPDATE", sparql, "Deletes \"" + entity.displayName + "\" and the links pointing to it, in the project's own data (pattern: delete).");
        agentAnswer.targetEntityIri = entity.iri;
        return agentAnswer;
    }

    private static String nameColumnPattern(TranslationContext context) {
        StringBuilder namePredicateCuries = new StringBuilder();
        for (String namePredicate : RdfEntityService.NAME_PREDICATES) namePredicateCuries.append(context.curieRecordingPrefix(namePredicate)).append(' ');
        return "OPTIONAL { ?s ?np ?n . VALUES ?np { " + namePredicateCuries + "} }";
    }

    private AgentAnswer translateCount(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:how many|count|combien(?: de| d'| y a-t-il de| y a t il de)?|nombre (?:de |d'))\\s*(?<type>[\\p{L}\\- ]+?)(?:\\s+(?:are there|is there|there are|y a-t-il|y a t il|il y a))?", foldedQuestion.foldedText);
        if (matcher == null) return null;
        String typeIri = typeIriForPhrase(context, capturedOriginalText(foldedQuestion, matcher, "type"));
        if (typeIri == null) return null;
        context.lookups.add("pattern: count");
        String sparql = "SELECT (COUNT(DISTINCT ?s) AS ?count) WHERE { ?s a " + context.curieRecordingPrefix(typeIri) + " }";
        return newAgentAnswer("SELECT", context.prefixDeclarations() + sparql, "Counts the entities of type " + IriNames.localNameOf(typeIri) + " (pattern: count).");
    }

    private AgentAnswer translateFilterByName(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:(?:list|show|find|search|liste|lister|affiche|afficher|trouve|trouver|cherche|chercher)\\s+)?" + OPTIONAL_ARTICLE_PATTERN
                + "(?<type>[\\p{L}\\- ]+?)\\s+(?:named|called|nommes?|nommees?|appeles?|appelees?|whose name contains|dont le nom contient)\\s+(?<value>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        String typeIri = typeIriForPhrase(context, capturedOriginalText(foldedQuestion, matcher, "type"));
        if (typeIri == null) return null;
        context.lookups.add("pattern: filter by name");
        String value = capturedOriginalText(foldedQuestion, matcher, "value");
        String sparql = "SELECT ?s (SAMPLE(?n) AS ?name) WHERE {\n  ?s a " + context.curieRecordingPrefix(typeIri) + " .\n  " + nameColumnPattern(context)
                + "\n  FILTER(CONTAINS(LCASE(STR(?n)), LCASE(\"" + escapeSparqlStringLiteral(value) + "\")))\n} GROUP BY ?s ORDER BY ?name LIMIT 200";
        return newAgentAnswer("SELECT", context.prefixDeclarations() + sparql, "Lists the " + IriNames.localNameOf(typeIri) + " entities whose name contains \"" + value + "\".");
    }

    private AgentAnswer translateFilterByContainedText(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:(?:list|show|find|liste|lister|affiche|afficher|trouve|trouver)\\s+)?" + OPTIONAL_ARTICLE_PATTERN
                + "(?<type>[\\p{L}\\- ]+?)\\s+(?:whose|with|dont|avec)\\s+" + OPTIONAL_ARTICLE_PATTERN + "(?<prop>[\\p{L}\\- ]+?)\\s+(?:contains|is|contient|est|=)\\s+(?<value>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        String typeIri = typeIriForPhrase(context, capturedOriginalText(foldedQuestion, matcher, "type"));
        if (typeIri == null) return null;
        String predicate = propertyIriForPhrase(context, capturedOriginalText(foldedQuestion, matcher, "prop"), List.of(typeIri));
        if (predicate == null) return null;
        context.lookups.add("pattern: filter by property");
        String value = capturedOriginalText(foldedQuestion, matcher, "value");
        String sparql = "SELECT ?s (SAMPLE(?n) AS ?name) (SAMPLE(?v) AS ?value) WHERE {\n  ?s a " + context.curieRecordingPrefix(typeIri) + " ; " + context.curieRecordingPrefix(predicate) + " ?o .\n"
                + "  OPTIONAL { ?o " + context.curieRecordingPrefix(RICO_NAME_IRI) + " ?oname }\n  BIND(COALESCE(?oname, ?o) AS ?v)\n  " + nameColumnPattern(context)
                + "\n  FILTER(CONTAINS(LCASE(STR(?v)), LCASE(\"" + escapeSparqlStringLiteral(value) + "\")))\n} GROUP BY ?s ORDER BY ?name LIMIT 200";
        return newAgentAnswer("SELECT", context.prefixDeclarations() + sparql, "Lists the " + IriNames.localNameOf(typeIri) + " entities whose "
                + IriNames.localNameOf(predicate) + " contains \"" + value + "\".");
    }

    private AgentAnswer translateList(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:(?:list|show|display|give me|liste|lister|listez|affiche|afficher|affichez|montre|montrer|montrez|donne-moi|donne moi)\\s+)?"
                + "(?:la liste des |the list of )?" + OPTIONAL_ARTICLE_PATTERN + "(?<type>[\\p{L}\\- ]+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        String typeIri = typeIriForPhrase(context, capturedOriginalText(foldedQuestion, matcher, "type"));
        if (typeIri == null) return null;
        context.lookups.add("pattern: list");
        String sparql = "SELECT ?s (SAMPLE(?n) AS ?name) WHERE {\n  ?s a " + context.curieRecordingPrefix(typeIri) + " .\n  " + nameColumnPattern(context)
                + "\n} GROUP BY ?s ORDER BY ?name LIMIT 200";
        return newAgentAnswer("SELECT", context.prefixDeclarations() + sparql, "Lists the entities of type " + IriNames.localNameOf(typeIri) + " with their name (pattern: list).");
    }

    private AgentAnswer translateShow(TranslationContext context) {
        TextNormalizer.FoldedText foldedQuestion = TextNormalizer.FoldedText.of(context.question);
        Matcher matcher = fullMatchOrNull("(?:show|display|open|describe|affiche|afficher|montre|montrer|ouvre|ouvrir|decris|decrire)\\s+(?<name>.+)", foldedQuestion.foldedText);
        if (matcher == null) return null;
        context.lookups.add("pattern: show an entity");
        CandidateEntityDto entity = resolveEntityByName(context, capturedOriginalText(foldedQuestion, matcher, "name"), null);
        String sparql = "SELECT ?property ?value WHERE { <" + entity.iri + "> ?property ?value } ORDER BY ?property";
        AgentAnswer agentAnswer = newAgentAnswer("SELECT", sparql, "Shows every property of \"" + entity.displayName + "\".");
        agentAnswer.targetEntityIri = entity.iri;
        return agentAnswer;
    }

    // =========================
    //  Reusing the history
    // =========================

    private static final Pattern QUOTED_LITERAL_PATTERN = Pattern.compile("\"((?:[^\"\\\\]|\\\\.){1,120})\"");

    /**
     * Reuses a past question of the same shape: entity names and quoted values of the old
     * question become slots, matched against the new question; the old query is re-used with
     * the newly resolved IRIs and values. Corrected entries are tried first.
     */
    private AgentAnswer replayHistoryEntryOfSameShape(TranslationContext context) {
        List<QuestionHistoryEntryDto> entries = new ArrayList<>(questionHistoryService.listEntriesMostRecentFirst());
        entries.sort(Comparator.comparing((QuestionHistoryEntryDto historyEntry) -> !historyEntry.wasEditedBeforeRun)); // stable: corrected first, then newest
        String foldedQuestion = TextNormalizer.fold(context.question);
        TextNormalizer.FoldedText foldedQuestionText = TextNormalizer.FoldedText.of(context.question);

        for (QuestionHistoryEntryDto historyEntry : entries) {
            if (historyEntry.question == null || historyEntry.executedSparql == null) continue;
            // An entry that also created vocabulary entries (e.g. a new "masculine" group) is not replayed:
            // the patterns below reuse the entry that now exists instead of creating a duplicate.
            if (historyEntry.createdEntityIris != null && historyEntry.createdEntityIris.stream().anyMatch(createdEntityIri -> !createdEntityIri.equals(historyEntry.targetEntityIri))) continue;
            String oldFolded = TextNormalizer.fold(historyEntry.question.trim().replaceAll("[\\s?!.]+$", "").replaceAll("\\s+", " "));

            // slots: entity labels and literal values of the old query that appear in the old question
            record Slot(String oldText, String iri) {}
            List<Slot> slots = new ArrayList<>();
            for (MentionedEntityDto mentionedEntity : historyEntry.entitiesMentionedInSparql) {
                if (historyEntry.createdEntityIris != null && historyEntry.createdEntityIris.contains(mentionedEntity.iri)) continue; // its name is a value slot
                if (mentionedEntity.displayName != null && !mentionedEntity.displayName.isBlank() && oldFolded.contains(TextNormalizer.fold(mentionedEntity.displayName))) {
                    slots.add(new Slot(mentionedEntity.displayName, mentionedEntity.iri));
                }
            }
            Matcher literalMatcher = QUOTED_LITERAL_PATTERN.matcher(historyEntry.executedSparql);
            while (literalMatcher.find()) {
                String literalValue = literalMatcher.group(1);
                if (oldFolded.contains(TextNormalizer.fold(literalValue)) && slots.stream().noneMatch(slot -> TextNormalizer.fold(slot.oldText).equals(TextNormalizer.fold(literalValue)))) {
                    slots.add(new Slot(literalValue, null));
                }
            }
            if (slots.isEmpty() && !oldFolded.equals(foldedQuestion)) continue;

            // a regex of the old question with slots as groups
            List<int[]> spans = new ArrayList<>();
            List<Slot> ordered = new ArrayList<>();
            for (Slot slot : slots) {
                int slotStart = oldFolded.indexOf(TextNormalizer.fold(slot.oldText));
                if (slotStart >= 0 && spans.stream().noneMatch(span -> slotStart < span[1] && slotStart + TextNormalizer.fold(slot.oldText).length() > span[0])) {
                    spans.add(new int[]{slotStart, slotStart + TextNormalizer.fold(slot.oldText).length(), ordered.size()});
                    ordered.add(slot);
                }
            }
            spans.sort(Comparator.comparingInt(spanA -> spanA[0]));
            StringBuilder regex = new StringBuilder();
            int regexEnd = 0;
            List<Slot> groupOrder = new ArrayList<>();
            for (int[] span : spans) {
                regex.append(Pattern.quote(oldFolded.substring(regexEnd, span[0]))).append("(.+?)");
                groupOrder.add(ordered.get(span[2]));
                regexEnd = span[1];
            }
            regex.append(Pattern.quote(oldFolded.substring(regexEnd)));
            Matcher matcher = Pattern.compile(regex.toString()).matcher(foldedQuestion);
            if (!matcher.matches()) continue;

            String sparql = QuestionHistoryService.replaceCreatedIrisWithPlaceholders(historyEntry.executedSparql, historyEntry.createdEntityIris);
            List<AgentAnswer.NewEntity> newEntities = newEntitiesOf(sparql);
            if (newEntities == null) continue;
            String targetEntityIri = null;
            try {
                for (int groupIndex = 0; groupIndex < groupOrder.size(); groupIndex++) {
                    Slot slot = groupOrder.get(groupIndex);
                    String text = foldedQuestionText.originalSubstring(matcher.start(groupIndex + 1), matcher.end(groupIndex + 1)).trim();
                    if (slot.iri != null) {
                        CandidateEntityDto found = resolveEntityByName(context, text, null);
                        sparql = sparql.replace("<" + slot.iri + ">", "<" + found.iri + ">");
                        if (slot.iri.equals(historyEntry.targetEntityIri)) targetEntityIri = found.iri;
                    } else {
                        sparql = sparql.replace("\"" + slot.oldText + "\"", "\"" + escapeSparqlStringLiteral(text) + "\"");
                        for (AgentAnswer.NewEntity newEntity : newEntities) if (slot.oldText.equals(newEntity.name)) newEntity.name = text;
                    }
                }
            } catch (StopWithAnswer stop) {
                throw stop; // an ambiguous or unknown name: ask, as for any other shape
            }
            AgentAnswer agentAnswer = newAgentAnswer(historyEntry.sparqlOperation == null ? null : historyEntry.sparqlOperation.name(), sparql, "Same as the earlier question \"" + historyEntry.question + "\", with the new names and values"
                    + (historyEntry.wasEditedBeforeRun ? " (a query corrected by the user)." : "."));
            agentAnswer.newEntities = newEntities;
            agentAnswer.targetEntityIri = !newEntities.isEmpty() ? newEntities.get(0).placeholder : targetEntityIri != null ? targetEntityIri : "";
            context.lookups.add("reused history entry of " + (historyEntry.lastUsedAt != null && historyEntry.lastUsedAt.length() >= 10 ? historyEntry.lastUsedAt.substring(0, 10) : "?")
                    + ": \"" + historyEntry.question + "\"");
            return agentAnswer;
        }
        return null;
    }

    /** Placeholders of a query with their type (from "<placeholder> a <T>"); null if a type can't be found. */
    private List<AgentAnswer.NewEntity> newEntitiesOf(String sparql) {
        List<AgentAnswer.NewEntity> newEntities = new ArrayList<>();
        Matcher placeholderMatcher = Pattern.compile("<(" + Pattern.quote(NEW_ENTITY_PLACEHOLDER_PREFIX) + "\\d+)>").matcher(sparql);
        Set<String> placeholders = new LinkedHashSet<>();
        while (placeholderMatcher.find()) placeholders.add(placeholderMatcher.group(1));
        for (String placeholder : placeholders) {
            Matcher typeMatcher = Pattern.compile("<" + Pattern.quote(placeholder) + ">\\s+(?:a|rdf:type|<http://www\\.w3\\.org/1999/02/22-rdf-syntax-ns#type>)\\s+(<[^>]+>|[\\w-]+:[\\w-]+)").matcher(sparql);
            if (!typeMatcher.find()) return null;
            String typeText = typeMatcher.group(1);
            AgentAnswer.NewEntity newEntity = new AgentAnswer.NewEntity();
            newEntity.placeholder = placeholder;
            newEntity.typeIri = typeText.startsWith("<") ? typeText.substring(1, typeText.length() - 1) : namespacePrefixes.expandCurie(typeText);
            Matcher nameMatcher = Pattern.compile("<" + Pattern.quote(placeholder) + ">[^.]*?(?:rico:name|<" + Pattern.quote(RICO_NAME_IRI) + ">)\\s+\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(sparql);
            newEntity.name = nameMatcher.find() ? nameMatcher.group(1) : "";
            newEntities.add(newEntity);
        }
        return newEntities;
    }
}
