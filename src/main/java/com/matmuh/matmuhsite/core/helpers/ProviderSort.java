package com.matmuh.matmuhsite.core.helpers;

import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.core.helpers.CollectionSortParser.CollectionSort;
import com.matmuh.matmuhsite.entities.cms.FieldType;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.JpaSort;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Tablo tabanlı koleksiyonlarda ?sort= anahtarlarının JPQL karşılığı. Şemada sortable olan alan aynı adlı
// varlık alanına bağlanır; adı tutmayan ya da başka tablodan gelen alan `overrides` ile verilir.
public final class ProviderSort {

    private final Sort defaultSort;
    private final Map<String, List<String>> expressions = new HashMap<>();

    public ProviderSort(String alias, CollectionSchema schema, Sort defaultSort, Map<String, List<String>> overrides) {
        this.defaultSort = defaultSort;
        expressions.put("slug", List.of(text(alias + ".slug")));
        expressions.put("created_at", List.of(alias + ".createdAt"));
        expressions.put("updated_at", List.of(alias + ".updatedAt"));
        schema.fields().stream().filter(FieldDefinition::sortable).forEach(field -> {
            var path = alias + "." + field.name();
            expressions.put(field.name(), List.of(field.type() == FieldType.SHORT_TEXT ? text(path) : path));
        });
        expressions.putAll(overrides);
    }

    // Türk alfabesi sırası; veritabanının kendi harmanlaması ne olursa olsun aynı sonucu verir.
    public static String text(String expression) {
        return "sql('? collate \"tr-x-icu\"', " + expression + ")";
    }

    // Boş değer jsonb koleksiyonlardaki gibi iki yönde de sonda kalır.
    public Sort resolve(List<CollectionSort> sorts) {
        if (sorts.isEmpty()) {
            return defaultSort;
        }
        return Sort.by(sorts.stream()
                .flatMap(sort -> expressions.get(sort.isDataField() ? sort.dataField() : sort.column()).stream()
                        .flatMap(expression -> JpaSort.unsafe(
                                sort.descending() ? Sort.Direction.DESC : Sort.Direction.ASC, expression).stream()))
                .map(Sort.Order::nullsLast)
                .toList());
    }
}
