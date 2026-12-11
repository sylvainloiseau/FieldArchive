package fr.cnrs.lacito.fieldarchive.services.matching.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConceptDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingDefaultsDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.TypeGroupDto;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Reads a matching configuration (bundled default, project file, imported file or API body)
 * into its full form, and compiles it into the runtime {@link CompiledMatchingConfiguration}.
 *
 * <p>Accepted on read, so that the notebook's {@code ENTITY_EQUIVALENCES} loads unchanged:
 * a concept written as a bare array of predicates (shorthand for comparator {@code auto},
 * weight 1), a group without {@code id} (derived from {@code label}), and CURIEs
 * expanded with {@code prefixes} (plus a few well-known prefixes). Unknown fields are ignored.
 * The keys of format version 1 ({@code equivalentGroups}, {@code groupLabel}, {@code properties})
 * are read as well as those of version 2 ({@code typeGroups}, {@code label}, {@code concepts}).</p>
 */
public final class MatchingConfigurationLoader {

    /** Version 2 renamed equivalentGroups → typeGroups, groupLabel → label, properties → concepts; version 1 is still read. */
    public static final int SUPPORTED_FORMAT_VERSION = 2;

    /** Prefixes usable in CURIEs even when the file does not declare them. */
    public static final Map<String, String> IMPLICIT_NAMESPACE_BY_PREFIX;
    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        m.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        m.put("owl", "http://www.w3.org/2002/07/owl#");
        m.put("xsd", "http://www.w3.org/2001/XMLSchema#");
        m.put("dcterms", "http://purl.org/dc/terms/");
        m.put("skos", "http://www.w3.org/2004/02/skos/core#");
        m.put("foaf", "http://xmlns.com/foaf/0.1/");
        m.put("rico", RdfNamespaces.RICO_NAMESPACE);
        IMPLICIT_NAMESPACE_BY_PREFIX = Collections.unmodifiableMap(m);
    }

    private static final ObjectMapper CANONICAL_JSON_MAPPER = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private MatchingConfigurationLoader() {}

    // =========================
    //  Reading
    // =========================

    /** Parses JSON text. @throws IllegalArgumentException when it is not a configuration object. */
    public static MatchingConfigurationDto parse(String json) {
        try {
            return parse(ProjectJsonFile.JSON_MAPPER.readTree(json));
        } catch (JsonProcessingException invalidJson) {
            throw new IllegalArgumentException("Invalid JSON: " + invalidJson.getOriginalMessage());
        }
    }

    public static MatchingConfigurationDto parse(JsonNode rootNode) {
        if (rootNode == null || !rootNode.isObject()) {
            throw new IllegalArgumentException("A matching configuration must be a JSON object.");
        }
        MatchingConfigurationDto configurationDto = new MatchingConfigurationDto();
        configurationDto.formatVersion = rootNode.path("formatVersion").asInt(SUPPORTED_FORMAT_VERSION);
        // A version-1 file is read with its own key names and then held in the current form.
        if (configurationDto.formatVersion == 1) configurationDto.formatVersion = SUPPORTED_FORMAT_VERSION;

        JsonNode prefixesNode = rootNode.path("prefixes");
        if (prefixesNode.isObject()) {
            for (Map.Entry<String, JsonNode> prefixEntry : prefixesNode.properties()) {
                if (prefixEntry.getValue().isTextual()) configurationDto.prefixes.put(prefixEntry.getKey(), prefixEntry.getValue().asText());
            }
        }

        JsonNode defaultsNode = rootNode.path("defaults");
        if (defaultsNode.isObject()) {
            MatchingDefaultsDto defaultsDto = configurationDto.defaults;
            defaultsDto.threshold = doubleOrFallback(defaultsNode, "threshold", defaultsDto.threshold);
            defaultsDto.minimumComparedWeight = doubleOrFallback(defaultsNode, "minimumComparedWeight", defaultsDto.minimumComparedWeight);
            if (defaultsNode.hasNonNull("maxProposalsPerEntity")) defaultsDto.maxProposalsPerEntity = defaultsNode.get("maxProposalsPerEntity").asInt();
            if (defaultsNode.hasNonNull("compareUntypedEntities")) defaultsDto.compareUntypedEntities = defaultsNode.get("compareUntypedEntities").asBoolean();
            if (defaultsNode.hasNonNull("includeSubclasses")) defaultsDto.includeSubclasses = defaultsNode.get("includeSubclasses").asBoolean();
            if (defaultsNode.hasNonNull("blockingMinimumPairs")) defaultsDto.blockingMinimumPairs = defaultsNode.get("blockingMinimumPairs").asLong();
        }

        JsonNode typeGroupsNode = rootNode.has("typeGroups") ? rootNode.path("typeGroups") : rootNode.path("equivalentGroups");
        if (typeGroupsNode.isArray()) {
            for (JsonNode typeGroupNode : typeGroupsNode) {
                if (typeGroupNode.isObject()) configurationDto.typeGroups.add(parseTypeGroup(typeGroupNode));
            }
        }
        return toFullForm(configurationDto);
    }

    private static TypeGroupDto parseTypeGroup(JsonNode typeGroupNode) {
        TypeGroupDto group = new TypeGroupDto();
        group.id = textOrNull(typeGroupNode, "id");
        group.label = typeGroupNode.has("label") ? textOrNull(typeGroupNode, "label") : textOrNull(typeGroupNode, "groupLabel");
        group.note = textOrNull(typeGroupNode, "note");
        group.equivalentTypes = textList(typeGroupNode.path("equivalentTypes"));
        group.threshold = typeGroupNode.hasNonNull("threshold") ? typeGroupNode.get("threshold").asDouble() : null;
        group.minimumComparedWeight = typeGroupNode.hasNonNull("minimumComparedWeight") ? typeGroupNode.get("minimumComparedWeight").asDouble() : null;
        group.requiredConcepts = textList(typeGroupNode.path("requiredConcepts"));
        JsonNode conceptsNode = typeGroupNode.has("concepts") ? typeGroupNode.path("concepts") : typeGroupNode.path("properties");
        if (conceptsNode.isObject()) {
            for (Map.Entry<String, JsonNode> conceptEntry : conceptsNode.properties()) {
                group.concepts.put(conceptEntry.getKey(), parseConcept(conceptEntry.getValue()));
            }
        }
        return group;
    }

    private static MatchingConceptDto parseConcept(JsonNode conceptNode) {
        MatchingConceptDto conceptDto = new MatchingConceptDto();
        if (conceptNode.isArray()) {                       // shorthand: the notebook format
            conceptDto.predicates = textList(conceptNode);
            return conceptDto;
        }
        if (conceptNode.isTextual()) {
            conceptDto.predicates = new ArrayList<>(List.of(conceptNode.asText()));
            return conceptDto;
        }
        conceptDto.predicates = textList(conceptNode.path("predicates"));
        if (conceptNode.hasNonNull("comparator")) conceptDto.comparator = conceptNode.get("comparator").asText();
        if (conceptNode.hasNonNull("weight")) conceptDto.weight = conceptNode.get("weight").asDouble();
        if (conceptNode.hasNonNull("blocking")) conceptDto.blocking = conceptNode.get("blocking").asBoolean();
        JsonNode options = conceptNode.path("options");
        if (options.isObject()) {
            for (Map.Entry<String, JsonNode> optionEntry : options.properties()) {
                JsonNode optionsNode = optionEntry.getValue();
                if (optionsNode.isBoolean()) conceptDto.options.put(optionEntry.getKey(), optionsNode.asBoolean());
                else if (optionsNode.isNumber()) conceptDto.options.put(optionEntry.getKey(), optionsNode.asDouble());
                else if (!optionsNode.isNull()) conceptDto.options.put(optionEntry.getKey(), optionsNode.asText());
            }
        }
        return conceptDto;
    }

    /**
     * Brings a configuration (parsed, or received from the API) to its canonical full form:
     * ids filled in, CURIEs expanded, null collections replaced by empty ones. Never fails;
     * what cannot be fixed is left for the validator.
     */
    public static MatchingConfigurationDto toFullForm(MatchingConfigurationDto configurationDto) {
        if (configurationDto.prefixes == null) configurationDto.prefixes = new LinkedHashMap<>();
        if (configurationDto.defaults == null) configurationDto.defaults = new MatchingDefaultsDto();
        if (configurationDto.typeGroups == null) configurationDto.typeGroups = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        for (TypeGroupDto typeGroup : configurationDto.typeGroups) {
            if (typeGroup.id != null && !typeGroup.id.isBlank()) usedIds.add(typeGroup.id);
        }
        for (TypeGroupDto typeGroup : configurationDto.typeGroups) {
            if (typeGroup.id == null || typeGroup.id.isBlank()) {
                String base = typeGroupIdFromLabel(typeGroup.label);
                String typeGroupId = base;
                for (int groupIndex = 2; usedIds.contains(typeGroupId); groupIndex++) typeGroupId = base + "-" + groupIndex;
                typeGroup.id = typeGroupId;
                usedIds.add(typeGroupId);
            }
            typeGroup.equivalentTypes = expandCuries(typeGroup.equivalentTypes, configurationDto.prefixes);
            if (typeGroup.requiredConcepts == null) typeGroup.requiredConcepts = new ArrayList<>();
            if (typeGroup.concepts == null) typeGroup.concepts = new LinkedHashMap<>();
            for (MatchingConceptDto concept : typeGroup.concepts.values()) {
                if (concept == null) continue;
                concept.predicates = expandCuries(concept.predicates, configurationDto.prefixes);
                if (concept.comparator == null || concept.comparator.isBlank()) concept.comparator = ComparatorKind.AUTO.jsonName();
                if (concept.weight == null) concept.weight = 1.0;
                if (concept.blocking == null) concept.blocking = false;
                if (concept.options == null) concept.options = new LinkedHashMap<>();
            }
        }
        return configurationDto;
    }

    // =========================
    //  IRIs
    // =========================

    public static boolean isAbsoluteIri(String text) {
        return text != null && (text.contains("://") || text.startsWith("urn:"));
    }

    /** Expands a CURIE with the declared prefixes, then the implicit ones; anything else unchanged. */
    public static String expandCurie(String iriOrCurie, Map<String, String> namespaceByPrefix) {
        if (iriOrCurie == null) return null;
        String trimmed = iriOrCurie.trim();
        if (isAbsoluteIri(trimmed)) return trimmed;
        int colon = trimmed.indexOf(':');
        if (colon <= 0) return trimmed;
        String prefix = trimmed.substring(0, colon);
        String namespace = namespaceByPrefix != null ? namespaceByPrefix.get(prefix) : null;
        if (namespace == null) namespace = IMPLICIT_NAMESPACE_BY_PREFIX.get(prefix);
        return namespace == null ? trimmed : namespace + trimmed.substring(colon + 1);
    }

    private static List<String> expandCuries(List<String> iriOrCuries, Map<String, String> namespaceByPrefix) {
        List<String> iris = new ArrayList<>();
        if (iriOrCuries == null) return iris;
        for (String iriOrCurie : iriOrCuries) {
            if (iriOrCurie != null && !iriOrCurie.isBlank()) iris.add(expandCurie(iriOrCurie, namespaceByPrefix));
        }
        return iris;
    }

    /** Lowercase ASCII slug: "Organization / Group" → "organization-group". */
    public static String typeGroupIdFromLabel(String label) {
        String slug = TextNormalizer.fold(label == null ? "" : label).replaceAll("[^a-z0-9]+", "-");
        slug = slug.replaceAll("^-+|-+$", "");
        return slug.isEmpty() ? "group" : slug;
    }

    // =========================
    //  Compilation and hash
    // =========================

    /**
     * SHA-256 of the canonical serialisation (sorted keys, full IRIs), computed with the key names
     * of format version 1, so that the renaming of version 2 does not change the hash of an
     * unchanged configuration (a changed hash marks every source pair as to be run again).
     */
    public static String configurationHashOf(MatchingConfigurationDto configurationDto) {
        try {
            ObjectNode canonicalTree = CANONICAL_JSON_MAPPER.valueToTree(configurationDto);
            canonicalTree.put("formatVersion", 1);
            JsonNode typeGroups = canonicalTree.remove("typeGroups");
            if (typeGroups != null) {
                for (JsonNode typeGroup : typeGroups) {
                    if (!(typeGroup instanceof ObjectNode typeGroupObject)) continue;
                    typeGroupObject.set("groupLabel", typeGroupObject.remove("label"));
                    typeGroupObject.set("properties", typeGroupObject.remove("concepts"));
                }
                canonicalTree.set("equivalentGroups", typeGroups);
            }
            Object canonicalMaps = CANONICAL_JSON_MAPPER.convertValue(canonicalTree, Object.class);
            byte[] bytes = CANONICAL_JSON_MAPPER.writeValueAsString(canonicalMaps).getBytes(StandardCharsets.UTF_8);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException unhashable) {
            throw new IllegalStateException(unhashable);
        }
    }

    /** Runtime form of a configuration that passed validation (no errors). */
    public static CompiledMatchingConfiguration compile(MatchingConfigurationDto configurationDto) {
        MatchingDefaultsDto defaultsDto = configurationDto.defaults;
        MatchingDefaults defaults = new MatchingDefaults(
                valueOrDefault(defaultsDto.threshold, 0.75),
                valueOrDefault(defaultsDto.minimumComparedWeight, 2.0),
                defaultsDto.maxProposalsPerEntity != null ? defaultsDto.maxProposalsPerEntity : 5,
                defaultsDto.compareUntypedEntities != null && defaultsDto.compareUntypedEntities,
                defaultsDto.includeSubclasses == null || defaultsDto.includeSubclasses,
                defaultsDto.blockingMinimumPairs != null ? defaultsDto.blockingMinimumPairs : 250_000L);
        List<TypeGroup> groups = new ArrayList<>();
        int order = 0;
        for (TypeGroupDto typeGroupDto : configurationDto.typeGroups) {
            List<MatchingConcept> concepts = new ArrayList<>();
            typeGroupDto.concepts.forEach((key, conceptDto) -> concepts.add(new MatchingConcept(
                    key,
                    List.copyOf(conceptDto.predicates),
                    ComparatorKind.fromJsonName(conceptDto.comparator).orElse(ComparatorKind.AUTO),
                    conceptDto.weight,
                    conceptDto.blocking,
                    Map.copyOf(conceptDto.options))));
            groups.add(new TypeGroup(
                    typeGroupDto.id,
                    typeGroupDto.label,
                    order++,
                    List.copyOf(typeGroupDto.equivalentTypes),
                    typeGroupDto.threshold != null ? typeGroupDto.threshold : defaults.threshold(),
                    typeGroupDto.minimumComparedWeight != null ? typeGroupDto.minimumComparedWeight : defaults.minimumComparedWeight(),
                    Set.copyOf(typeGroupDto.requiredConcepts),
                    List.copyOf(concepts)));
        }
        return new CompiledMatchingConfiguration(defaults, List.copyOf(groups), configurationHashOf(configurationDto), configurationDto);
    }

    /** Deep copy through JSON. */
    public static MatchingConfigurationDto deepCopy(MatchingConfigurationDto configurationDto) {
        return ProjectJsonFile.JSON_MAPPER.convertValue(configurationDto, MatchingConfigurationDto.class);
    }

    // =========================
    //  JSON helpers
    // =========================

    private static double valueOrDefault(Double value, double defaultValue) {
        return value != null ? value : defaultValue;
    }

    private static Double doubleOrFallback(JsonNode node, String field, Double fallback) {
        return node.hasNonNull(field) ? Double.valueOf(node.get(field).asDouble()) : fallback;
    }

    private static String textOrNull(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }

    private static List<String> textList(JsonNode node) {
        List<String> texts = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode arrayNode : node) if (arrayNode.isTextual()) texts.add(arrayNode.asText());
        } else if (node.isTextual()) {
            texts.add(node.asText());
        }
        return texts;
    }
}
