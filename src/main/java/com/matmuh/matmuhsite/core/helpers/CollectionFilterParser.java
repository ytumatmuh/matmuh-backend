package com.matmuh.matmuhsite.core.helpers;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class CollectionFilterParser {

    private CollectionFilterParser() {}

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    public static ObjectNode build(CollectionSchema schema, Map<String, String> filters) {
        if (filters == null || filters.isEmpty()) return null;

        var errors = new ArrayList<String>();
        var result = NODES.objectNode();

        Map<String, FieldDefinition> fieldsByName = schema.fields().stream()
                .collect(Collectors.toMap(FieldDefinition::name, Function.identity()));

        for (var entry : filters.entrySet()) {
            var name = entry.getKey();
            var value = entry.getValue();

            var field = fieldsByName.get(name);
            if (field == null) {
                errors.add("Unknown filter field '" + name + "'.");
                continue;
            }
            if (!field.filterable()) {
                errors.add("Field '" + name + "' is not filterable.");
                continue;
            }

            switch (field.type()) {
                case STRING_ARRAY -> result.set(name, NODES.arrayNode().add(value));
                case BOOL -> {
                    if (value.equalsIgnoreCase("true")) result.put(name, true);
                    else if (value.equalsIgnoreCase("false")) result.put(name, false);
                    else errors.add("Field '" + name + "': invalid value '" + value + "' for type Bool.");
                }
                case NUMBER -> {
                    try {
                        result.put(name, Double.parseDouble(value));
                    } catch (NumberFormatException e) {
                        errors.add("Field '" + name + "': invalid value '" + value + "' for type Number.");
                    }
                }
                default -> result.put(name, value);
            }
        }

        if (!errors.isEmpty()) {
            throw new CmsValidationException(errors);
        }
        return result;
    }

    public static String text(ObjectNode filters, String field) {
        var node = filters == null ? null : filters.get(field);
        return node == null || node.isNull() ? null : node.asString();
    }

    public static Integer integer(ObjectNode filters, String field) {
        var node = filters == null ? null : filters.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        var value = node.asDouble();
        if (value != Math.rint(value) || Math.abs(value) > Integer.MAX_VALUE) {
            throw new CmsValidationException("Field '" + field + "': invalid value '" + node.asString()
                    + "', expected a whole number.");
        }
        return (int) value;
    }

    public static <E extends Enum<E>> E enumValue(ObjectNode filters, String field, Class<E> type) {
        var text = text(filters, field);
        if (text == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CmsValidationException("Field '" + field + "': invalid value '" + text + "'. Valid values: "
                    + Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", ")) + ".");
        }
    }
}