package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.CalendarAdminService;
import com.matmuh.matmuhsite.business.abstracts.CmsCollectionProvider;
import com.matmuh.matmuhsite.business.constants.AcademicTermCollectionSchema;
import com.matmuh.matmuhsite.business.constants.CmsMessages;
import com.matmuh.matmuhsite.core.dtos.calendar.request.SaveAcademicTermRequestDto;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionItemDto;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionListDto;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.helpers.CollectionFilterParser;
import com.matmuh.matmuhsite.core.helpers.CollectionSortParser.CollectionSort;
import com.matmuh.matmuhsite.core.helpers.OffsetPageable;
import com.matmuh.matmuhsite.core.helpers.ProviderSort;
import com.matmuh.matmuhsite.dataAccess.abstracts.AcademicTermDao;
import com.matmuh.matmuhsite.entities.AcademicTerm;
import com.matmuh.matmuhsite.entities.Semester;
import jakarta.validation.Validator;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AcademicTermCollectionProvider implements CmsCollectionProvider {

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "startDate");

    // academic_terms oluşturma ve güncelleme zamanı tutmaz ama panel bu iki sıralamayı her koleksiyonda sunar:
    // 400 listeyi hata kutusuna çevirirdi, bu yüzden kabul edilir ve sıraya katılmaz.
    private static final ProviderSort SORT = new ProviderSort("t", AcademicTermCollectionSchema.SCHEMA, DEFAULT_SORT,
            Map.of("slug", List.of("t.academicYear", "t.semester"), "created_at", List.of(), "updated_at", List.of()));

    private final CalendarAdminService calendarAdminService;
    private final AcademicTermDao academicTermDao;
    private final JsonMapper objectMapper;
    private final Validator validator;

    public AcademicTermCollectionProvider(CalendarAdminService calendarAdminService,
                                          AcademicTermDao academicTermDao,
                                          JsonMapper objectMapper,
                                          Validator validator) {
        this.calendarAdminService = calendarAdminService;
        this.academicTermDao = academicTermDao;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }


    public static String slugOf(String academicYear, Semester semester) {
        return academicYear + "-" + semester.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public String collectionKey() {
        return AcademicTermCollectionSchema.KEY;
    }

    @Override
    @Transactional(readOnly = true)
    public CollectionListDto list(ObjectNode filters, String locale, String search, List<CollectionSort> sorts,
                                  int offset, int limit) {
        var page = academicTermDao.filter(
                CollectionFilterParser.text(filters, AcademicTermCollectionSchema.FIELD_ACADEMIC_YEAR),
                CollectionFilterParser.enumValue(filters, AcademicTermCollectionSchema.FIELD_SEMESTER, Semester.class),
                search,
                OffsetPageable.of(offset, limit, SORT.resolve(sorts)));

        var items = page.getContent().stream().map(this::toItem).toList();
        return new CollectionListDto(items, page.getTotalElements(), offset, limit);
    }

    @Override
    @Transactional(readOnly = true)
    public CollectionItemDto getBySlug(String slug, String locale) {
        return toItem(requireBySlug(slug));
    }

    @Override
    @Transactional
    public CollectionItemDto create(ObjectNode data, String locale) {
        return toItem(calendarAdminService.saveTerm(request(data)));
    }

    @Override
    @Transactional
    public CollectionItemDto upsert(String slug, ObjectNode data, Integer version, String locale) {
        requireBySlug(slug);
        return toItem(calendarAdminService.saveTerm(request(data)));
    }

    // AcademicTerm'de @Version yok, upsert de gelen sürümü yok sayar; silme yeni bir kural
    // icat etmiyor. Sürümün boş olamayacağını yöneticide tutuyoruz (SDK her zaman yolluyor).
    @Override
    @Transactional
    public void delete(String slug, Integer version) {
        calendarAdminService.deleteTerm(requireBySlug(slug).getId());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsBySlug(String slug) {
        return findBySlug(slug).isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public long count() {
        return academicTermDao.count();
    }

    private AcademicTerm requireBySlug(String slug) {
        return findBySlug(slug).orElseThrow(() -> new ResourceNotFoundException(
                CmsMessages.COLLECTION_ITEM_NOT_FOUND + AcademicTermCollectionSchema.KEY + "/" + slug));
    }

    private java.util.Optional<AcademicTerm> findBySlug(String slug) {
        return academicTermDao.findAllByOrderByStartDateDescIdAsc().stream()
                .filter(term -> slugOf(term.getAcademicYear(), term.getSemester()).equalsIgnoreCase(slug))
                .findFirst();
    }

    private SaveAcademicTermRequestDto request(ObjectNode data) {
        SaveAcademicTermRequestDto request;
        try {
            request = objectMapper.treeToValue(data, SaveAcademicTermRequestDto.class);
        } catch (RuntimeException exception) {
            throw new CmsValidationException(exception.getMessage());
        }

        var violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new CmsValidationException(violations.stream()
                    .map(violation -> "Field '" + violation.getPropertyPath() + "': " + violation.getMessage())
                    .sorted()
                    .toList());
        }

        return request;
    }

    private CollectionItemDto toItem(AcademicTerm term) {
        var data = objectMapper.createObjectNode();
        data.put(AcademicTermCollectionSchema.FIELD_ACADEMIC_YEAR, term.getAcademicYear());
        data.put(AcademicTermCollectionSchema.FIELD_SEMESTER, term.getSemester().name());
        data.put(AcademicTermCollectionSchema.FIELD_START_DATE, term.getStartDate().toString());
        data.put(AcademicTermCollectionSchema.FIELD_END_DATE, term.getEndDate().toString());

        var item = new CollectionItemDto();
        item.setId(term.getId());
        item.setCollectionKey(AcademicTermCollectionSchema.KEY);
        item.setSlug(slugOf(term.getAcademicYear(), term.getSemester()));
        item.setData(data);
        item.setVersion(0);
        return item;
    }
}
