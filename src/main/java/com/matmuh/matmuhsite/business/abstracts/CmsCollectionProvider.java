package com.matmuh.matmuhsite.business.abstracts;

import com.matmuh.matmuhsite.business.constants.StaffMessages;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionItemDto;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionListDto;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException;
import tools.jackson.databind.node.ObjectNode;

public interface CmsCollectionProvider {

    String collectionKey();

    CollectionListDto list(ObjectNode filters, String locale, String search, int offset, int limit);

    CollectionItemDto getBySlug(String slug, String locale);

    CollectionItemDto create(ObjectNode data, String locale);

    CollectionItemDto upsert(String slug, ObjectNode data, Integer version, String locale);

    void delete(String slug, Integer version);

    default void delete(String slug, Integer version, String history) {
        if (history != null) {
            throw new CmsValidationException(StaffMessages.HISTORY_ONLY_FOR_STAFF);
        }
        delete(slug, version);
    }

    boolean existsBySlug(String slug);

    long count();
}
