package com.matmuh.matmuhsite.core.helpers;

import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.entities.cms.FieldType;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.Locale;

public final class CollectionSortParser {

    // missingAsFalse: Bool alanı hiç yazılmamış kayıt false sayılır; yoksa arayüzden kaydedilip false yazılan
    // kayıt, alanı hiç olmayanların önüne geçer (Egehan, 25 Eylül: featured:desc'te tek kayıt listenin başındaydı).
    public record CollectionSort(String column, String dataField, boolean descending, boolean missingAsFalse) {

        public static final CollectionSort DEFAULT = new CollectionSort("slug", null, false);

        public CollectionSort(String column, String dataField, boolean descending) {
            this(column, dataField, descending, false);
        }

        public boolean isDataField() {
            return dataField != null;
        }
    }

    private static final Map<String, String> COLUMNS = Map.of(
            "slug", "slug",
            "createdAt", "created_at",
            "updatedAt", "updated_at"
    );

    public static final List<String> ALL_COLUMNS = List.of("slug", "createdAt", "updatedAt");

    public static final int MAX_SORT_FIELDS = 3;

    private CollectionSortParser() {}

    public static List<CollectionSort> parse(CollectionSchema schema, String value) {
        return parse(schema, ALL_COLUMNS, value);
    }

    // Boş liste "sıra istenmedi" demektir; varsayılanı her koleksiyon kendisi bilir.
    public static List<CollectionSort> parse(CollectionSchema schema, List<String> columns, String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }

        var terms = new ArrayList<String>();
        for (var raw : value.split(",", -1)) {
            var term = raw.trim();
            if (!term.isEmpty()) {
                terms.add(term);
            }
        }

        if (terms.isEmpty()) {
            return List.of();
        }

        if (terms.size() > MAX_SORT_FIELDS) {
            throw new CmsValidationException(
                    "Too many sort fields (" + terms.size() + "); at most " + MAX_SORT_FIELDS + " are allowed.");
        }

        var sorts = new ArrayList<CollectionSort>();
        var seen = new LinkedHashSet<String>();

        for (var term : terms) {
            var sort = parseOne(schema, columns, term);
            var identity = sort.isDataField() ? "data:" + sort.dataField() : "column:" + sort.column();
            if (!seen.add(identity)) {
                throw new CmsValidationException("Duplicate sort field '" + term + "'.");
            }
            sorts.add(sort);
        }

        return List.copyOf(sorts);
    }

    private static CollectionSort parseOne(CollectionSchema schema, List<String> columns, String value) {
        var parts = value.split(":", -1);
        if (parts.length > 2) {
            throw new CmsValidationException(
                    "Invalid sort '" + value + "'; expected 'field' or 'field:asc|desc'.");
        }

        var descending = false;
        if (parts.length == 2) {
            descending = switch (parts[1].trim().toLowerCase(Locale.ROOT)) {
                case "desc" -> true;
                case "asc" -> false;
                default -> throw new CmsValidationException(
                        "Unknown sort direction '" + parts[1] + "'; expected 'asc' or 'desc'.");
            };
        }

        var requested = parts[0].trim();
        var column = columns.stream().filter(requested::equalsIgnoreCase).findFirst();
        if (column.isPresent()) {
            return new CollectionSort(COLUMNS.get(column.get()), null, descending);
        }

        var field = schema.fields().stream()
                .filter(candidate -> candidate.name().equals(requested))
                .findFirst()
                .orElseThrow(() -> new CmsValidationException(
                        "Unknown sort field '" + requested + "'. Available: " + available(schema, columns) + "."));

        if (!field.sortable()) {
            throw new CmsValidationException(
                    "Field '" + field.name() + "' is not sortable. Available: " + available(schema, columns) + ".");
        }

        return new CollectionSort(null, field.name(), descending, field.type() == FieldType.BOOL);
    }

    private static String available(CollectionSchema schema, List<String> columns) {
        return Stream.concat(
                        columns.stream(),
                        sortableFields(schema).stream())
                .collect(Collectors.joining(", "));
    }

    private static List<String> sortableFields(CollectionSchema schema) {
        return schema.fields().stream()
                .filter(FieldDefinition::sortable)
                .map(FieldDefinition::name)
                .toList();
    }
}
