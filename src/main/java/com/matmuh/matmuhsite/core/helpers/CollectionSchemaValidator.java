package com.matmuh.matmuhsite.core.helpers;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.entities.cms.FieldType;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException.Detail;

import java.util.Map;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

public final class CollectionSchemaValidator {

    private CollectionSchemaValidator() {}

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private static final java.util.Set<String> ENVELOPE_KEYS = java.util.Set.of("id", "slug");

    private static final int SHORT_TEXT_MAX_LENGTH = 255;

    private static final String CHOICE_INVALID = "cms.choice.invalid";
    private static final String CHOICE_INVALID_IN_ROW = "cms.choice.invalid.in.row";
    private static final Pattern ROW = Pattern.compile("\\[(\\d+)]\\.[^\\[]*$");

    private static final List<FieldDefinition> IMAGE_FIELDS = List.of(
            FieldDefinition.required("src", FieldType.URL, "Src"),
            FieldDefinition.required("alt", FieldType.SHORT_TEXT, "Alt")
    );

    public static final String FILE_URL = "url";
    public static final String FILE_PREVIEW_URL = "previewUrl";


    private static final List<FieldDefinition> FILE_FIELDS = List.of(
            FieldDefinition.required(FILE_URL, FieldType.URL, "Url"),
            FieldDefinition.required("name", FieldType.SHORT_TEXT, "Name"),
            FieldDefinition.of("mime", FieldType.SHORT_TEXT, "Mime"),
            FieldDefinition.of("size", FieldType.NUMBER, "Size"),
            FieldDefinition.readOnly(FILE_PREVIEW_URL, FieldType.URL, "PreviewUrl")
    );

    public static ObjectNode validateAndStrip(CollectionSchema schema, JsonNode data) {
        return validateAndStrip(schema, data, false);
    }

    public static ObjectNode validateAndStrip(CollectionSchema schema, JsonNode data, boolean isDraft) {
        var errors = new ArrayList<Detail>();
        var result = validateObject(schema.fields(), data, isDraft, errors, null);
        if (!errors.isEmpty()) {
            throw CmsValidationException.ofDetails(errors);
        }
        return result;
    }

    private static ObjectNode validateObject(List<FieldDefinition> fields, JsonNode data,
                                             boolean isDraft, List<Detail> errors, String path) {
        var result = NODES.objectNode();

        if (data == null || !data.isObject()) {
            errors.add(new Detail((path == null ? "Data" : "Field '" + path + "'") + " must be a JSON object."));
            return result;
        }

        var fieldNames = new HashSet<String>();

        for (var field : fields) {
            fieldNames.add(field.name());
            if (field.readOnly()) continue;

            var fieldPath = path == null ? field.name() : path + "." + field.name();
            var value = data.get(field.name());
            var hasValue = value != null && !value.isNull();

            if (!hasValue) {
                if (field.required() && !isDraft) {
                    errors.add(new Detail("Field '" + fieldPath + "' is required."));
                }
                continue;
            }

            if (field.type() == FieldType.OBJECT_ARRAY) {
                result.set(field.name(), validateObjectArray(field, value, isDraft, errors, fieldPath));
                continue;
            }

            if (field.type() == FieldType.IMAGE) {
                result.set(field.name(), validateObject(IMAGE_FIELDS, value, isDraft, errors, fieldPath));
                continue;
            }

            if (field.type() == FieldType.FILE) {
                var file = validateObject(FILE_FIELDS, value, isDraft, errors, fieldPath);
                if (!FileUrlRule.accepts(file)) {
                    errors.add(new Detail("Field '" + fieldPath + "." + FILE_URL + "' " + FileUrlRule.EXPECTATION + "."));
                }
                result.set(field.name(), file);
                continue;
            }

            var typeError = typeErrorFor(value, field);
            if (typeError != null) {
                errors.add(new Detail("Field '" + fieldPath + "': " + typeError));
                continue;
            }

            result.set(field.name(), hasFixedChoices(field)
                    ? validateChoices(field, value, errors, fieldPath)
                    : value.deepCopy());
        }

        for (Map.Entry<String, JsonNode> prop : data.properties()) {
            if (fieldNames.contains(prop.getKey())) {
                continue;
            }

            if (path == null && ENVELOPE_KEYS.contains(prop.getKey())) {
                continue;
            }
            var unknownPath = path == null ? prop.getKey() : path + "." + prop.getKey();
            errors.add(new Detail("Unknown field '" + unknownPath + "'."));
        }

        return result;
    }

    private static ArrayNode validateObjectArray(FieldDefinition field, JsonNode value,
                                                 boolean isDraft, List<Detail> errors, String path) {
        var cleaned = NODES.arrayNode();

        if (!value.isArray()) {
            errors.add(new Detail("Field '" + path + "': expected array."));
            return cleaned;
        }

        var itemFields = field.itemFields() == null ? List.<FieldDefinition>of() : field.itemFields();
        for (int i = 0; i < value.size(); i++) {
            cleaned.add(validateObject(itemFields, value.get(i), isDraft, errors, path + "[" + i + "]"));
        }
        return cleaned;
    }

    private static String typeErrorFor(JsonNode value, FieldDefinition field) {
        switch (field.type()) {
            case SHORT_TEXT, URL -> {
                if (!value.isTextual()) return "expected string.";
                if (value.asText().length() > SHORT_TEXT_MAX_LENGTH) {
                    return "must be at most " + SHORT_TEXT_MAX_LENGTH + " characters, got " + value.asText().length() + ".";
                }
                return null;
            }
            case LONG_TEXT, RICH_TEXT, SELECT -> {
                return value.isTextual() ? null : "expected string.";
            }
            case LINK -> {
                return value.isObject() ? null : "expected object.";
            }
            case BOOL -> {
                return value.isBoolean() ? null : "expected boolean.";
            }
            case NUMBER -> {
                return value.isNumber() ? null : "expected number.";
            }
            case DATE -> {
                if (!value.isTextual() || !isParsableDate(value.asText())) {
                    return "expected ISO date string.";
                }
                return null;
            }
            case STRING_ARRAY -> {
                if (!value.isArray()) return "expected array.";
                for (JsonNode item : value) {
                    if (!item.isTextual()) return "expected array of strings.";
                }
                return null;
            }
            default -> {
                return "unsupported type " + field.type() + ".";
            }
        }
    }

    private static boolean isParsableDate(String text) {
        try { Instant.parse(text); return true; } catch (Exception ignored) {}
        try { OffsetDateTime.parse(text); return true; } catch (Exception ignored) {}
        try { LocalDateTime.parse(text); return true; } catch (Exception ignored) {}
        try { LocalDate.parse(text); return true; } catch (Exception ignored) {}
        return false;
    }

    private static boolean hasFixedChoices(FieldDefinition field) {
        var source = field.source();
        return source != null && !source.pointsToCollection() && !Boolean.TRUE.equals(field.allowCustom())
                && source.values() != null && !source.values().isEmpty();
    }

    // Select panelde açılır listedir ve yalnız kodu kabul eder; liste alanına editör adı elle yazar.
    private static JsonNode validateChoices(FieldDefinition field, JsonNode value, List<Detail> errors, String path) {
        var source = field.source();
        if (!value.isArray()) {
            if (!source.values().contains(value.asText())) {
                errors.add(choiceError(field, value.asText(), source.values(), path));
            }
            return value;
        }

        var codes = new LinkedHashSet<String>();
        for (var item : value) {
            var code = source.codeOf(item.asText());
            if (code == null) {
                errors.add(choiceError(field, item.asText(), source.names(), path));
                return value;
            }
            codes.add(code);
        }
        var cleaned = NODES.arrayNode();
        codes.forEach(cleaned::add);
        return cleaned;
    }

    private static Detail choiceError(FieldDefinition field, String value, List<String> choices, String path) {
        var options = String.join(", ", choices);
        var row = ROW.matcher(path);
        return row.find()
                ? new Detail(CHOICE_INVALID_IN_ROW, field.label(), value, options, Integer.parseInt(row.group(1)) + 1)
                : new Detail(CHOICE_INVALID, field.label(), value, options);
    }
}
