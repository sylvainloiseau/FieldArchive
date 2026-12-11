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
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON: " + e.getOriginalMessage());
        }
    }

    public static MatchingConfigurationDto parse(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("A matching configuration must be a JSON object.");
        }
        MatchingConfigurationDto dto = new MatchingConfigurationDto();
        dto.formatVersion = root.path("formatVersion").asInt(SUPPORTED_FORMAT_VERSION);
        // A version-1 file is read with its own key names and then held in the current form.
        if (dto.formatVersion == 1) dto.formatVersion = SUPPORTED_FORMAT_VERSION;

        JsonNode prefixes = root.path("prefixes");
        if (prefixes.isObject()) {
            for (Map.Entry<String, JsonNode> e : prefixes.properties()) {
                if (e.getValue().isTextual()) dto.prefixes.put(e.getKey(), e.getValue().asText());
            }
        }

        JsonNode defaults = root.path("defaults");
        if (defaults.isObject()) {
            MatchingDefaultsDto d = dto.defaults;
            d.threshold = doubleOrFallback(defaults, "threshold", d.threshold);
            d.minimumComparedWeight = doubleOrFallback(defaults, "minimumComparedWeight", d.minimumComparedWeight);
            if (defaults.hasNonNull("maxProposalsPerEntity")) d.maxProposalsPerEntity = defaults.get("maxProposalsPerEntity").asInt();
            if (defaults.hasNonNull("compareUntypedEntities")) d.compareUntypedEntities = defaults.get("compareUntypedEntities").asBoolean();
            if (defaults.hasNonNull("includeSubclasses")) d.includeSubclasses = defaults.get("includeSubclasses").asBoolean();
            if (defaults.hasNonNull("blockingMinimumPairs")) d.blockingMinimumPairs = defaults.get("blockingMinimumPairs").asLong();
        }

        JsonNode groups = root.has("typeGroups") ? root.path("typeGroups") : root.path("equivalentGroups");
        if (groups.isArray()) {
            for (JsonNode g : groups) {
                if (g.isObject()) dto.typeGroups.add(parseTypeGroup(g));
            }
        }
        return toFullForm(dto);
    }

    private static TypeGroupDto parseTypeGroup(JsonNode g) {
        TypeGroupDto group = new TypeGroupDto();
        group.id = textOrNull(g, "id");
        group.label = g.has("label") ? textOrNull(g, "label") : textOrNull(g, "groupLabel");
        group.note = textOrNull(g, "note");
        group.equivalentTypes = textList(g.path("equivalentTypes"));
        group.threshold = g.hasNonNull("threshold") ? g.get("threshold").asDouble() : null;
        group.minimumComparedWeight = g.hasNonNull("minimumComparedWeight") ? g.get("minimumComparedWeight").asDouble() : null;
        group.requiredConcepts = textList(g.path("requiredConcepts"));
        JsonNode concepts = g.has("concepts") ? g.path("concepts") : g.path("properties");
        if (concepts.isObject()) {
            for (Map.Entry<String, JsonNode> e : concepts.properties()) {
                group.concepts.put(e.getKey(), parseConcept(e.getValue()));
            }
        }
        return group;
    }

    private static MatchingConceptDto parseConcept(JsonNode node) {
        MatchingConceptDto c = new MatchingConceptDto();
        if (node.isArray()) {                       // shorthand: the notebook format
            c.predicates = textList(node);
            return c;
        }
        if (node.isTextual()) {
            c.predicates = new ArrayList<>(List.of(node.asText()));
            return c;
        }
        c.predicates = textList(node.path("predicates"));
        if (node.hasNonNull("comparator")) c.comparator = node.get("comparator").asText();
        if (node.hasNonNull("weight")) c.weight = node.get("weight").asDouble();
        if (node.hasNonNull("blocking")) c.blocking = node.get("blocking").asBoolean();
        JsonNode options = node.path("options");
        if (options.isObject()) {
            for (Map.Entry<String, JsonNode> e : options.properties()) {
                JsonNode v = e.getValue();
                if (v.isBoolean()) c.options.put(e.getKey(), v.asBoolean());
                else if (v.isNumber()) c.options.put(e.getKey(), v.asDouble());
                else if (!v.isNull()) c.options.put(e.getKey(), v.asText());
            }
        }
        return c;
    }

    /**
     * Brings a configuration (parsed, or received from the API) to its canonical full form:
     * ids filled in, CURIEs expanded, null collections replaced by empty ones. Never fails;
     * what cannot be fixed is left for the validator.
     */
    public static MatchingConfigurationDto toFullForm(MatchingConfigurationDto dto) {
        if (dto.prefixes == null) dto.prefixes = new LinkedHashMap<>();
        if (dto.defaults == null) dto.defaults = new MatchingDefaultsDto();
        if (dto.typeGroups == null) dto.typeGroups = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();
        for (TypeGroupDto g : dto.typeGroups) {
            if (g.id != null && !g.id.isBlank()) usedIds.add(g.id);
        }
        for (TypeGroupDto g : dto.typeGroups) {
            if (g.id == null || g.id.isBlank()) {
                String base = typeGroupIdFromLabel(g.label);
                String id = base;
                for (int i = 2; usedIds.contains(id); i++) id = base + "-" + i;
                g.id = id;
                usedIds.add(id);
            }
            g.equivalentTypes = expandCuries(g.equivalentTypes, dto.prefixes);
            if (g.requiredConcepts == null) g.requiredConcepts = new ArrayList<>();
            if (g.concepts == null) g.concepts = new LinkedHashMap<>();
            for (MatchingConceptDto c : g.concepts.values()) {
                if (c == null) continue;
                c.predicates = expandCuries(c.predicates, dto.prefixes);
                if (c.comparator == null || c.comparator.isBlank()) c.comparator = ComparatorKind.AUTO.jsonName();
                if (c.weight == null) c.weight = 1.0;
                if (c.blocking == null) c.blocking = false;
                if (c.options == null) c.options = new LinkedHashMap<>();
            }
        }
        return dto;
    }

    // =========================
    //  IRIs
    // =========================

    public static boolean isAbsoluteIri(String s) {
        return s != null && (s.contains("://") || s.startsWith("urn:"));
    }

    /** Expands a CURIE with the declared prefixes, then the implicit ones; anything else unchanged. */
    public static String expandCurie(String iriOrCurie, Map<String, String> prefixes) {
        if (iriOrCurie == null) return null;
        String s = iriOrCurie.trim();
        if (isAbsoluteIri(s)) return s;
        int colon = s.indexOf(':');
        if (colon <= 0) return s;
        String prefix = s.substring(0, colon);
        String ns = prefixes != null ? prefixes.get(prefix) : null;
        if (ns == null) ns = IMPLICIT_NAMESPACE_BY_PREFIX.get(prefix);
        return ns == null ? s : ns + s.substring(colon + 1);
    }

    private static List<String> expandCuries(List<String> values, Map<String, String> prefixes) {
        List<String> out = new ArrayList<>();
        if (values == null) return out;
        for (String v : values) {
            if (v != null && !v.isBlank()) out.add(expandCurie(v, prefixes));
        }
        return out;
    }

    /** Lowercase ASCII slug: "Organization / Group" → "organization-group". */
    public static String typeGroupIdFromLabel(String label) {
        String s = TextNormalizer.fold(label == null ? "" : label).replaceAll("[^a-z0-9]+", "-");
        s = s.replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "group" : s;
    }

    // =========================
    //  Compilation and hash
    // =========================

    /**
     * SHA-256 of the canonical serialisation (sorted keys, full IRIs), computed with the key names
     * of format version 1, so that the renaming of version 2 does not change the hash of an
     * unchanged configuration (a changed hash marks every source pair as to be run again).
     */
    public static String configurationHashOf(MatchingConfigurationDto dto) {
        try {
            ObjectNode canonicalTree = CANONICAL_JSON_MAPPER.valueToTree(dto);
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
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Runtime form of a configuration that passed validation (no errors). */
    public static CompiledMatchingConfiguration compile(MatchingConfigurationDto dto) {
        MatchingDefaultsDto d = dto.defaults;
        MatchingDefaults defaults = new MatchingDefaults(
                valueOrDefault(d.threshold, 0.75),
                valueOrDefault(d.minimumComparedWeight, 2.0),
                d.maxProposalsPerEntity != null ? d.maxProposalsPerEntity : 5,
                d.compareUntypedEntities != null && d.compareUntypedEntities,
                d.includeSubclasses == null || d.includeSubclasses,
                d.blockingMinimumPairs != null ? d.blockingMinimumPairs : 250_000L);
        List<TypeGroup> groups = new ArrayList<>();
        int order = 0;
        for (TypeGroupDto g : dto.typeGroups) {
            List<MatchingConcept> concepts = new ArrayList<>();
            g.concepts.forEach((key, c) -> concepts.add(new MatchingConcept(
                    key,
                    List.copyOf(c.predicates),
                    ComparatorKind.fromJsonName(c.comparator).orElse(ComparatorKind.AUTO),
                    c.weight,
                    c.blocking,
                    Map.copyOf(c.options))));
            groups.add(new TypeGroup(
                    g.id,
                    g.label,
                    order++,
                    List.copyOf(g.equivalentTypes),
                    g.threshold != null ? g.threshold : defaults.threshold(),
                    g.minimumComparedWeight != null ? g.minimumComparedWeight : defaults.minimumComparedWeight(),
                    Set.copyOf(g.requiredConcepts),
                    List.copyOf(concepts)));
        }
        return new CompiledMatchingConfiguration(defaults, List.copyOf(groups), configurationHashOf(dto), dto);
    }

    /** Deep copy through JSON. */
    public static MatchingConfigurationDto deepCopy(MatchingConfigurationDto dto) {
        return ProjectJsonFile.JSON_MAPPER.convertValue(dto, MatchingConfigurationDto.class);
    }

    // =========================
    //  JSON helpers
    // =========================

    private static double valueOrDefault(Double v, double d) {
        return v != null ? v : d;
    }

    private static Double doubleOrFallback(JsonNode node, String field, Double fallback) {
        return node.hasNonNull(field) ? Double.valueOf(node.get(field).asDouble()) : fallback;
    }

    private static String textOrNull(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }

    private static List<String> textList(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode n : node) if (n.isTextual()) out.add(n.asText());
        } else if (node.isTextual()) {
            out.add(node.asText());
        }
        return out;
    }
}
