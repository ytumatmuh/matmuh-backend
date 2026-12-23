package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.CmsCollectionProvider;
import com.matmuh.matmuhsite.business.constants.CollectionRegistry;
import com.matmuh.matmuhsite.business.constants.StaffCollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionItemDto;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionListDto;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionLookupDto;
import com.matmuh.matmuhsite.core.helpers.CmsLocaleResolver;
import com.matmuh.matmuhsite.core.helpers.CollectionSortParser;
import com.matmuh.matmuhsite.core.helpers.FilePreviewEnricher;
import com.matmuh.matmuhsite.dataAccess.abstracts.cms.CmsLocaleDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.cms.CollectionDraftDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.cms.CollectionItemDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.cms.CollectionSlugAliasDao;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Sağlayıcı koleksiyonda seçici listenin kelime aramasını kullanır: eşleşmeyi veritabanı bulur, sayfalar
// tek tek gezilmez ve sonuç bellekte ikinci kez süzülmez.
class CmsCollectionManagerProviderLookupTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void asksTheProviderOnceAndKeepsWhatItFinds() {
        var found = new CollectionItemDto();
        found.setSlug("ayse-isik");
        found.setData(JSON.createObjectNode().put("fullName", "Prof. Dr. Ayşe Işık"));
        var provider = mock(CmsCollectionProvider.class);
        when(provider.collectionKey()).thenReturn(StaffCollectionSchema.KEY);
        when(provider.sortColumns()).thenReturn(CollectionSortParser.ALL_COLUMNS);
        when(provider.list(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new CollectionListDto(List.of(found), 37, 0, 20));

        var localeDao = mock(CmsLocaleDao.class);
        when(localeDao.findAllByOrderByPositionAsc()).thenReturn(List.of());
        var enricher = mock(FilePreviewEnricher.class);
        when(enricher.enrich(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        var manager = new CmsCollectionManager(mock(CollectionItemDao.class), mock(CollectionDraftDao.class),
                mock(CollectionSlugAliasDao.class), new CollectionRegistry(), new CmsLocaleResolver(localeDao),
                enricher, List.of(provider));

        var result = manager.lookup(StaffCollectionSchema.KEY, "isik", null, null, 20);

        assertEquals(List.of(new CollectionLookupDto.Item("ayse-isik", "Prof. Dr. Ayşe Işık")), result.items());
        assertEquals(37, result.total());
        verify(provider, times(1)).list(any(), any(), eq("isik"), eq(List.of()), eq(0), eq(20));
    }
}
