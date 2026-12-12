package fr.cnrs.lacito.fieldarchive.services.question;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Validates JSON against the small JSON Schema subset used by {@code nlquery/tools.json} and
 * {@code nlquery/output-schema.json}: type, enum, properties, required, additionalProperties:
 * false, items. Applied to every model answer and tool call whatever the provider: a safety net
 * behind {@code strict} for Claude and ChatGPT, the only check for the local model.
 */
public final class JsonSchemaSubsetValidator {

    private JsonSchemaSubsetValidator() {}

    /** Empty when valid, else the list of problems ("$.encodingOptions[0].basis: …"). */
    public static List<String> validate(JsonNode value, JsonNode schema) {
        List<String> problems = new ArrayList<>();
        checkNode(value, schema, "$", problems);
        return problems;
    }

    private static void checkNode(JsonNode value, JsonNode schema, String jsonPath, List<String> problems) {
        if (schema == null || schema.isMissingNode()) return;
        String type = schema.path("type").asText("");
        if (value == null || value.isMissingNode() || value.isNull()) {
            problems.add(jsonPath + ": missing");
            return;
        }
        switch (type) {
            case "object" -> {
                if (!value.isObject()) { problems.add(jsonPath + ": must be an object"); return; }
                JsonNode propertySchemas = schema.path("properties");
                for (JsonNode requiredProperty : schema.path("required")) {
                    if (!value.has(requiredProperty.asText())) problems.add(jsonPath + "." + requiredProperty.asText() + ": missing");
                }
                if (schema.path("additionalProperties").isBoolean() && !schema.path("additionalProperties").asBoolean()) {
                    Iterator<String> propertyNames = value.fieldNames();
                    while (propertyNames.hasNext()) {
                        String propertyName = propertyNames.next();
                        if (!propertySchemas.has(propertyName)) problems.add(jsonPath + "." + propertyName + ": unexpected property");
                    }
                }
                Iterator<String> propertyNames = propertySchemas.fieldNames();
                while (propertyNames.hasNext()) {
                    String propertyName = propertyNames.next();
                    if (value.has(propertyName)) checkNode(value.get(propertyName), propertySchemas.get(propertyName), jsonPath + "." + propertyName, problems);
                }
            }
            case "array" -> {
                if (!value.isArray()) { problems.add(jsonPath + ": must be an array"); return; }
                for (int i = 0; i < value.size(); i++) checkNode(value.get(i), schema.path("items"), jsonPath + "[" + i + "]", problems);
            }
            case "string" -> {
                if (!value.isTextual()) { problems.add(jsonPath + ": must be a string"); return; }
                if (schema.has("enum")) {
                    boolean isAllowed = false;
                    for (JsonNode allowedValue : schema.get("enum")) if (allowedValue.asText().equals(value.asText())) isAllowed = true;
                    if (!isAllowed) problems.add(jsonPath + ": must be one of " + schema.get("enum"));
                }
            }
            case "integer" -> { if (!value.isIntegralNumber()) problems.add(jsonPath + ": must be an integer"); }
            case "number" -> { if (!value.isNumber()) problems.add(jsonPath + ": must be a number"); }
            case "boolean" -> { if (!value.isBoolean()) problems.add(jsonPath + ": must be a boolean"); }
            default -> { /* no type constraint */ }
        }
    }
}
