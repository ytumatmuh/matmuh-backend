package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.CmsCollectionProvider;
import com.matmuh.matmuhsite.business.abstracts.LectureService;
import com.matmuh.matmuhsite.business.constants.CmsMessages;
import com.matmuh.matmuhsite.business.constants.LectureCollectionSchema;
import com.matmuh.matmuhsite.business.constants.LectureMessages;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionItemDto;
import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionListDto;
import com.matmuh.matmuhsite.core.dtos.lecture.request.CreateLectureRequestDto;
import com.matmuh.matmuhsite.core.dtos.lecture.request.UpdateLectureRequestDto;
import com.matmuh.matmuhsite.core.dtos.lecture.response.LectureDto;
import com.matmuh.matmuhsite.core.exceptions.CmsValidationException;
import com.matmuh.matmuhsite.core.exceptions.ConcurrencyConflictException;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.helpers.CollectionFilterParser;
import com.matmuh.matmuhsite.core.helpers.CollectionSortParser.CollectionSort;
import com.matmuh.matmuhsite.core.helpers.OffsetPageable;
import com.matmuh.matmuhsite.core.helpers.ProviderSort;
import com.matmuh.matmuhsite.core.mappers.LectureMapper;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureDao;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.DegreeLevel;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.LectureCategory;
import com.matmuh.matmuhsite.entities.LectureType;
import com.matmuh.matmuhsite.entities.Semester;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LectureCollectionProvider implements CmsCollectionProvider {

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.ASC, "code");

    private static final ProviderSort SORT = new ProviderSort("l", LectureCollectionSchema.SCHEMA, DEFAULT_SORT, Map.of());

    private static final String SEMESTER_INVALID =
            "Field 'semester' must be one of FALL, SPRING, SUMMER.";

    private final LectureService lectureService;
    private final LectureDao lectureDao;
    private final LectureMapper lectureMapper;
    private final JsonMapper objectMapper;
    private final Validator validator;


    @Override
    public String collectionKey() {
        return LectureCollectionSchema.KEY;
    }

    @Override
    @Transactional(readOnly = true)
    public CollectionListDto list(ObjectNode filters, String locale, String search, List<CollectionSort> sorts,
                                  int offset, int limit) {
        var page = lectureDao.search(
                filterTerm(filters),
                filterSemester(filters),
                filterDegreeLevel(filters),
                filterEnum(filters, LectureCollectionSchema.FIELD_TYPE, LectureType.class,
                        LectureMessages.LECTURE_TYPE_INVALID),
                filterEnum(filters, LectureCollectionSchema.FIELD_CATEGORY, LectureCategory.class,
                        LectureMessages.LECTURE_CATEGORY_INVALID),
                filterLanguages(filters),
                filterCode(filters),
                search,
                OffsetPageable.of(offset, limit, SORT.resolve(sorts)));

        var lectures = page.getContent();
        var dtos = lectures.stream().map(lectureMapper::toDto).toList();
        lectureService.applyBadgeCounts(dtos);

        var items = new ArrayList<CollectionItemDto>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            items.add(toItem(dtos.get(i), lectures.get(i).getVersion()));
        }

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
        var request = convert(data, CreateLectureRequestDto.class);
        validate(request);
        return toItem(lectureService.createLecture(request));
    }

    @Override
    @Transactional
    public CollectionItemDto upsert(String slug, ObjectNode data, Integer version, String locale) {
        var lecture = requireBySlug(slug);

        if (version != null && version != lecture.getVersion()) {
            throw new ConcurrencyConflictException(CmsMessages.VERSION_CONFLICT);
        }

        var request = convert(data, UpdateLectureRequestDto.class);
        validate(request);
        return toItem(lectureService.updateLecture(lecture.getId(), request));
    }

    @Override
    @Transactional
    public void delete(String slug, Integer version) {
        var lecture = requireBySlug(slug);

        if (version != null && version != lecture.getVersion()) {
            throw new ConcurrencyConflictException(CmsMessages.VERSION_CONFLICT);
        }

        lectureService.deleteLecture(lecture.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsBySlug(String slug) {
        return lectureDao.existsBySlug(slug);
    }

    @Override
    @Transactional(readOnly = true)
    public long count() {
        return lectureDao.count();
    }

    private Lecture requireBySlug(String slug) {
        return lectureDao.findBySlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException(
                        CmsMessages.COLLECTION_ITEM_NOT_FOUND + LectureCollectionSchema.KEY + "/" + slug));
    }

    private CollectionItemDto toItem(Lecture lecture) {
        var dto = lectureMapper.toDto(lecture);
        lectureService.applyBadgeCounts(List.of(dto));
        return toItem(dto, lecture.getVersion());
    }

    private CollectionItemDto toItem(LectureDto lecture) {
        lectureService.applyBadgeCounts(List.of(lecture));
        var version = lectureDao.findBySlug(lecture.getSlug()).map(Lecture::getVersion).orElse(0);
        return toItem(lecture, version);
    }

    private CollectionItemDto toItem(LectureDto lecture, int version) {
        var item = new CollectionItemDto();
        item.setId(lecture.getId());
        item.setCollectionKey(LectureCollectionSchema.KEY);
        item.setSlug(lecture.getSlug());
        item.setData(objectMapper.valueToTree(lecture));
        item.setVersion(version);
        return item;
    }

    private <T> T convert(ObjectNode data, Class<T> type) {
        try {
            return objectMapper.treeToValue(data, type);
        } catch (RuntimeException e) {
            throw new CmsValidationException(e.getMessage());
        }
    }

    private <T> void validate(T request) {
        var violations = validator.validate(request);
        if (violations.isEmpty()) {
            return;
        }
        throw new CmsValidationException(violations.stream()
                .map(violation -> "Field '" + violation.getPropertyPath() + "': " + violation.getMessage())
                .sorted()
                .toList());
    }

    private Integer filterTerm(ObjectNode filters) {
        return CollectionFilterParser.integer(filters, LectureCollectionSchema.FIELD_TERM);
    }

    private Semester filterSemester(ObjectNode filters) {
        var node = filters == null ? null : filters.get(LectureCollectionSchema.FIELD_SEMESTER);
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return Semester.valueOf(node.asString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CmsValidationException(SEMESTER_INVALID);
        }
    }

    private String filterCode(ObjectNode filters) {
        var node = filters == null ? null : filters.get(LectureCollectionSchema.FIELD_CODE);
        return node == null || node.isNull() ? null : node.asString();
    }

    private <E extends Enum<E>> E filterEnum(ObjectNode filters, String field, Class<E> type, String invalidMessage) {
        var node = filters == null ? null : filters.get(field);
        if (node == null || node.isNull()) {
            return null;
        }

        var text = node.isArray() ? (node.isEmpty() ? null : node.get(0).asString()) : node.asString();
        if (text == null || text.isBlank()) {
            return null;
        }

        try {
            return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CmsValidationException(invalidMessage);
        }
    }

    // "Herhangi biri" süzgeci: ?languages=ENGLISH,TURKISH tek dizi öğesi olarak gelir, virgülden ayrılır.
    private Collection<InstructionLanguage> filterLanguages(ObjectNode filters) {
        var node = filters == null ? null : filters.get(LectureCollectionSchema.FIELD_LANGUAGES);
        if (node == null || node.isNull()) {
            return null;
        }

        var languages = EnumSet.noneOf(InstructionLanguage.class);
        Iterable<JsonNode> elements = node.isArray() ? node : List.of(node);
        for (var element : elements) {
            for (var text : element.asString().split(",")) {
                if (text.isBlank()) {
                    continue;
                }
                try {
                    languages.add(InstructionLanguage.valueOf(text.trim().toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    throw new CmsValidationException(LectureMessages.LANGUAGE_INVALID);
                }
            }
        }
        return languages.isEmpty() ? null : languages;
    }

    private DegreeLevel filterDegreeLevel(ObjectNode filters) {
        var node = filters == null ? null : filters.get(LectureCollectionSchema.FIELD_DEGREE_LEVELS);
        if (node == null || node.isNull()) {
            return null;
        }

        var text = node.isArray() ? (node.isEmpty() ? null : node.get(0).asString()) : node.asString();
        if (text == null || text.isBlank()) {
            return null;
        }

        try {
            return DegreeLevel.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new CmsValidationException(LectureMessages.DEGREE_LEVEL_INVALID);
        }
    }
}
