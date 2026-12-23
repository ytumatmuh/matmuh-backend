package com.matmuh.matmuhsite.dataAccess.abstracts;

import com.matmuh.matmuhsite.core.helpers.SearchText;
import com.matmuh.matmuhsite.entities.DegreeLevel;
import com.matmuh.matmuhsite.entities.ElectiveGroup;
import com.matmuh.matmuhsite.entities.Semester;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ElectiveGroupDao extends JpaRepository<ElectiveGroup, UUID> {

    @EntityGraph(attributePaths = "options")
    Optional<ElectiveGroup> findById(UUID id);

    @EntityGraph(attributePaths = "options")
    Optional<ElectiveGroup> findBySlug(String slug);

    @EntityGraph(attributePaths = "options")
    Optional<ElectiveGroup> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsBySlug(String slug);


    @Query("""
            SELECT g.id FROM ElectiveGroup g
            WHERE (:term IS NULL OR g.term = :term)
              AND (:semester IS NULL OR g.semester = :semester)
              AND (:degreeLevel IS NULL OR :degreeLevel MEMBER OF g.degreeLevels)
              AND (CAST(:search AS String) IS NULL
                   OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%'))
                   OR LOWER(g.code) LIKE LOWER(CONCAT('%', CAST(:search AS String), '%')))
              AND (CAST(:name AS String) IS NULL
                   OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:name AS String), '%')))
              AND (:searched = false OR g.id IN :found)
            """)
    Page<UUID> searchIds(@Param("term") Integer term,
                         @Param("semester") Semester semester,
                         @Param("degreeLevel") DegreeLevel degreeLevel,
                         @Param("search") String search,
                         @Param("name") String name,
                         @Param("searched") boolean searched,
                         @Param("found") Collection<UUID> found,
                         Pageable pageable);

    @Query(nativeQuery = true, value = "SELECT g.id FROM elective_groups g WHERE g.is_deleted = false AND " + SearchText.FOLDED_START
            + "g.code, g.name, g.name_en, g.slug, (SELECT string_agg(l.code, ' ') FROM elective_group_options o "
            + "JOIN lectures l ON l.id = o.lecture_id AND l.is_deleted = false WHERE o.elective_group_id = g.id)"
            + SearchText.MATCHES)
    List<UUID> findIdsByWords(@Param("words") String words);

    @EntityGraph(attributePaths = "options")
    List<ElectiveGroup> findByIdIn(Collection<UUID> ids);

    default Page<ElectiveGroup> search(Integer term, Semester semester, DegreeLevel degreeLevel,
                                       String search, Pageable pageable) {
        return search(term, semester, degreeLevel, search, null, null, pageable);
    }

    default Page<ElectiveGroup> search(Integer term, Semester semester, DegreeLevel degreeLevel,
                                       String search, String name, String words, Pageable pageable) {
        var hits = SearchText.find(words, this::findIdsByWords);
        var ids = searchIds(term, semester, degreeLevel, search, name, hits.searched(), hits.ids(), pageable);
        if (ids.isEmpty()) {
            return Page.empty(pageable);
        }

        var byId = findByIdIn(ids.getContent()).stream()
                .collect(Collectors.toMap(ElectiveGroup::getId, group -> group));

        var ordered = ids.getContent().stream()
                .map(byId::get)
                .filter(Objects::nonNull)
                .toList();

        return new PageImpl<>(ordered, pageable, ids.getTotalElements());
    }

    @Query("""
            SELECT o.id, COUNT(g)
            FROM ElectiveGroup g JOIN g.options o
            WHERE o.id IN :lectureIds
            GROUP BY o.id
            """)
    List<Object[]> countByLectureIds(@Param("lectureIds") List<UUID> lectureIds);

    @Query("SELECT g FROM ElectiveGroup g JOIN g.options o WHERE o.id = :lectureId")
    List<ElectiveGroup> findByOptionLectureId(@Param("lectureId") UUID lectureId);
}
