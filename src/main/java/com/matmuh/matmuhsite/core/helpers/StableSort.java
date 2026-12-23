package com.matmuh.matmuhsite.core.helpers;

import org.springframework.data.domain.Sort;

// Sıralama anahtarı eşit satırların sırasını Postgres her LIMIT/OFFSET'te farklı kurabilir: bir kayıt
// iki sayfada görünür, bir başkası hiçbirinde. Tekil son anahtar sırayı sayfalar arasında sabitler.
final class StableSort {

    private static final String UNIQUE_FIELD = "id";

    private StableSort() {}

    static Sort of(Sort sort) {
        return sort.getOrderFor(UNIQUE_FIELD) != null ? sort : sort.and(Sort.by(UNIQUE_FIELD));
    }
}
