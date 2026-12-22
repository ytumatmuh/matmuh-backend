package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.StaffService;
import com.matmuh.matmuhsite.business.abstracts.LectureOfferingService;
import com.matmuh.matmuhsite.business.abstracts.LectureService;
import com.matmuh.matmuhsite.business.constants.LectureOfferingMessages;
import com.matmuh.matmuhsite.business.constants.StaffMessages;
import com.matmuh.matmuhsite.core.dtos.examStatistic.request.SaveExamStatisticRequestDto;
import com.matmuh.matmuhsite.core.dtos.gradeDistribution.request.SaveGradeResultRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.CreateLectureOfferingRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.request.UpdateLectureOfferingRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.response.LectureOfferingDto;
import com.matmuh.matmuhsite.core.exceptions.BusinessRuleException;
import com.matmuh.matmuhsite.core.exceptions.ResourceAlreadyExistsException;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.helpers.OfferingDependents;
import com.matmuh.matmuhsite.core.mappers.LectureOfferingMapper;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.entities.ExamPeriod;
import com.matmuh.matmuhsite.entities.ExamStatistic;
import com.matmuh.matmuhsite.entities.ExamType;
import com.matmuh.matmuhsite.entities.GradeDistribution;
import com.matmuh.matmuhsite.entities.GradeResult;
import com.matmuh.matmuhsite.core.dtos.lectureOfferings.response.ExamWeightDto;
import com.matmuh.matmuhsite.entities.ExamWeight;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.Semester;
import com.matmuh.matmuhsite.entities.StaffGroup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class LectureOfferingManager implements LectureOfferingService {

    private final Logger logger = LoggerFactory.getLogger(LectureOfferingManager.class);
    private final LectureOfferingDao lectureOfferingDao;
    private final LectureService lectureService;
    private final StaffService staffService;
    private final LectureOfferingMapper lectureOfferingMapper;
    private final OfferingDependents offeringDependents;

    public LectureOfferingManager(LectureOfferingDao lectureOfferingDao, LectureService lectureService, StaffService staffService,
                                  LectureOfferingMapper lectureOfferingMapper, OfferingDependents offeringDependents) {
        this.lectureOfferingDao = lectureOfferingDao;
        this.lectureService = lectureService;
        this.staffService = staffService;
        this.lectureOfferingMapper = lectureOfferingMapper;
        this.offeringDependents = offeringDependents;
    }

    @Override
    @Transactional
    public LectureOfferingDto createOffering(UUID lectureId, CreateLectureOfferingRequestDto request) {
        logger.info("Creating lecture offering for lecture ID: {}", lectureId);

        var lecture = lectureService.getLectureById(lectureId);

        var groupNumber = request.getGroupNumber() == null ? 1 : request.getGroupNumber();
        // Doğrulama yılın çevresindeki boşluğu kabul ediyor; kırpılmazsa aynı dönem başka bir anahtar sayılır.
        var academicYear = request.getAcademicYear().trim();
        requireFreeKey(lecture.getId(), lecture.getCode(), academicYear, request.getSemester(), groupNumber);

        LectureOffering lectureOffering = new LectureOffering();
        lectureOffering.setLecture(lectureService.getLectureReferenceById(lecture.getId()));

        if (request.getStaffId() != null) {
            var staff = staffService.getStaffById(request.getStaffId());
            requireTeachingStaff(staff);
            lectureOffering.setStaff(staffService.getStaffReferenceById(staff.getId()));
        }
        lectureOffering.setInstructorRawName(normalize(request.getInstructorRawName()));
        lectureOffering.setAcademicYear(academicYear);
        lectureOffering.setSemester(request.getSemester());
        lectureOffering.setGroupNumber(groupNumber);
        lectureOffering.setLanguage(request.getLanguage());
        lectureOffering.setExamWeights(toExamWeights(request.getExamWeights()));

        LectureOffering savedOffering = lectureOfferingDao.save(lectureOffering);
        logger.info("Lecture offering created with ID: {}", savedOffering.getId());

        return lectureOfferingMapper.toLectureOfferingDto(savedOffering);
    }

    @Override
    @Transactional
    public LectureOfferingDto updateOffering(UUID offeringId, UpdateLectureOfferingRequestDto request) {
        logger.info("Updating lecture offering: {}", offeringId);

        LectureOffering offering = findOffering(offeringId);
        requireFreeTargetKey(offering, request);

        if (request.getStaffId() != null) {
            var staff = staffService.getStaffById(request.getStaffId());
            requireTeachingStaff(staff);
            offering.setStaff(staffService.getStaffReferenceById(staff.getId()));
        }
        if (request.getAcademicYear() != null) {
            offering.setAcademicYear(request.getAcademicYear().trim());
        }
        if (request.getSemester() != null) {
            offering.setSemester(request.getSemester());
        }
        if (request.getInstructorRawName() != null) {
            offering.setInstructorRawName(normalize(request.getInstructorRawName()));
        }
        if (request.getGroupNumber() != null) {
            offering.setGroupNumber(request.getGroupNumber());
        }
        if (request.getLanguage() != null) {
            offering.setLanguage(request.getLanguage());
        }
        if (request.getExamWeights() != null) {
            offering.setExamWeights(toExamWeights(request.getExamWeights()));
        }

        return lectureOfferingMapper.toLectureOfferingDto(lectureOfferingDao.save(offering));
    }

    @Override
    @Transactional
    public void deleteOffering(UUID offeringId) {
        logger.info("Deleting lecture offering: {}", offeringId);

        var offering = findOffering(offeringId);
        offeringDependents.detach(List.of(offering.getId()));
        lectureOfferingDao.delete(offering);
    }

    @Override
    @Transactional
    public LectureOfferingDto saveGradeResult(UUID offeringId, ExamPeriod examPeriod, SaveGradeResultRequestDto request) {
        logger.info("Saving {} grade result for offering: {}", examPeriod, offeringId);

        LectureOffering offering = findOffering(offeringId);

        GradeResult gradeResult = offering.getGradeResults().stream()
                .filter(result -> result.getExamPeriod() == examPeriod)
                .findFirst()
                .orElseGet(() -> {
                    GradeResult created = new GradeResult();
                    created.setLectureOffering(offering);
                    created.setExamPeriod(examPeriod);
                    offering.getGradeResults().add(created);
                    return created;
                });

        gradeResult.setEvaluationMethod(request.getEvaluationMethod());
        gradeResult.setResultStatus(request.getResultStatus());
        gradeResult.setResultDate(request.getResultDate());
        gradeResult.setExamCurriculumName(request.getExamCurriculumName());
        gradeResult.setParticipantCount(request.getParticipantCount());
        gradeResult.setClassAverage(request.getClassAverage());
        gradeResult.setClassAverageParticipantCount(request.getClassAverageParticipantCount());
        gradeResult.setStandardDeviation(request.getStandardDeviation());
        gradeResult.setClassLevel(request.getClassLevel());
        gradeResult.setRangesChanged(request.isRangesChanged());

        gradeResult.getGradeDistributions().clear();
        request.getGrades().forEach(gradeDetail -> {

            if (gradeDetail.getMinScore() != null && gradeDetail.getMaxScore() != null
                    && gradeDetail.getMinScore().compareTo(gradeDetail.getMaxScore()) > 0) {
                throw new BusinessRuleException(LectureOfferingMessages.GRADE_RANGE_INVALID);
            }
            GradeDistribution grade = new GradeDistribution();
            grade.setGradeResult(gradeResult);
            grade.setLetterGrade(gradeDetail.getLetterGrade());
            grade.setMinScore(gradeDetail.getMinScore());
            grade.setMaxScore(gradeDetail.getMaxScore());
            grade.setStudentCount(gradeDetail.getStudentCount());
            gradeResult.getGradeDistributions().add(grade);
        });

        LectureOffering savedOffering = lectureOfferingDao.save(offering);
        logger.info("Grade result saved for offering: {}", savedOffering.getId());

        return lectureOfferingMapper.toLectureOfferingDto(savedOffering);
    }

    @Override
    @Transactional
    public void deleteGradeResult(UUID offeringId, ExamPeriod examPeriod) {
        logger.info("Deleting {} grade result for offering: {}", examPeriod, offeringId);

        LectureOffering offering = findOffering(offeringId);

        var removed = offering.getGradeResults().removeIf(result -> result.getExamPeriod() == examPeriod);
        if (!removed) {
            throw new ResourceNotFoundException(LectureOfferingMessages.GRADE_RESULT_NOT_FOUND);
        }

        lectureOfferingDao.save(offering);
    }

    @Override
    @Transactional
    public LectureOfferingDto saveExamStatistic(UUID offeringId, ExamType examType, SaveExamStatisticRequestDto request) {
        logger.info("Saving {} exam statistic for offering: {}", examType, offeringId);

        if (request.getAttendedStudentCount() > request.getTotalStudentCount()) {
            throw new BusinessRuleException(LectureOfferingMessages.EXAM_ATTENDED_EXCEEDS_TOTAL);
        }

        LectureOffering offering = findOffering(offeringId);

        ExamStatistic statistic = offering.getExamStatistics().stream()
                .filter(examStatistic -> examStatistic.getExamType() == examType)
                .findFirst()
                .orElseGet(() -> {
                    ExamStatistic created = new ExamStatistic();
                    created.setLectureOffering(offering);
                    created.setExamType(examType);
                    offering.getExamStatistics().add(created);
                    return created;
                });

        statistic.setWeightPercent(request.getWeightPercent());
        statistic.setAnnouncedAt(request.getAnnouncedAt());
        statistic.setTotalStudentCount(request.getTotalStudentCount());
        statistic.setAttendedStudentCount(request.getAttendedStudentCount());
        statistic.setFailedByAbsenceCount(request.getFailedByAbsenceCount() == null ? 0 : request.getFailedByAbsenceCount());
        statistic.setAverageScore(request.getAverageScore());

        LectureOffering savedOffering = lectureOfferingDao.save(offering);
        logger.info("Exam statistic saved for offering: {}", savedOffering.getId());

        return lectureOfferingMapper.toLectureOfferingDto(savedOffering);
    }

    @Override
    @Transactional
    public void deleteExamStatistic(UUID offeringId, ExamType examType) {
        logger.info("Deleting {} exam statistic for offering: {}", examType, offeringId);

        LectureOffering offering = findOffering(offeringId);

        var removed = offering.getExamStatistics().removeIf(statistic -> statistic.getExamType() == examType);
        if (!removed) {
            throw new ResourceNotFoundException(LectureOfferingMessages.EXAM_STATISTIC_NOT_FOUND);
        }

        lectureOfferingDao.save(offering);
    }

    @Override
    @Transactional(readOnly = true)
    public LectureOfferingDto getOfferingById(UUID offeringId) {
        return lectureOfferingMapper.toLectureOfferingDto(findOffering(offeringId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<LectureOfferingDto> getOfferingsByLecture(UUID lectureId) {
        lectureService.getLectureById(lectureId);

        return lectureOfferingDao.findByLectureId(lectureId).stream()
                .map(lectureOfferingMapper::toLectureOfferingDto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LectureOfferingDto> getOfferingsByStaff(UUID staffId, String academicYear, Semester semester) {
        staffService.getStaffById(staffId);

        return lectureOfferingDao.findByStaff(staffId, academicYear, semester).stream()
                .map(lectureOfferingMapper::toLectureOfferingDto)
                .collect(Collectors.toList());
    }

    @Override
    public LectureOffering getOfferingReferenceById(UUID offeringId) {
        return lectureOfferingDao.getReferenceById(offeringId);
    }


    private List<ExamWeight> toExamWeights(List<ExamWeightDto> requested) {
        if (requested == null || requested.isEmpty()) {
            return new ArrayList<>();
        }

        var seen = new LinkedHashSet<ExamType>();
        var weights = new ArrayList<ExamWeight>();
        for (var dto : requested) {
            if (!seen.add(dto.getExamType())) {
                throw new BusinessRuleException(LectureOfferingMessages.EXAM_WEIGHT_DUPLICATE);
            }
            weights.add(new ExamWeight(dto.getExamType(), dto.getWeightPercent()));
        }
        return weights;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void requireTeachingStaff(com.matmuh.matmuhsite.core.dtos.staff.response.StaffDto staff) {
        var groups = staff.getGroups();
        if (groups != null && !groups.isEmpty() && groups.stream().noneMatch(StaffGroup::canTeach)) {
            throw new BusinessRuleException(StaffMessages.STAFF_CANNOT_TEACH);
        }
    }

    // Anahtarı değişmeyen kayıt hiç sorulmaz: elle açılmış iki kopyadan biri düzenlenip ayrılabilmeli.
    private void requireFreeTargetKey(LectureOffering offering, UpdateLectureOfferingRequestDto request) {
        var academicYear = request.getAcademicYear() == null ? offering.getAcademicYear()
                : request.getAcademicYear().trim();
        var semester = request.getSemester() == null ? offering.getSemester() : request.getSemester();
        var groupNumber = request.getGroupNumber() == null ? offering.getGroupNumber() : request.getGroupNumber();

        var unchanged = Objects.equals(academicYear, offering.getAcademicYear())
                && semester == offering.getSemester()
                && groupNumber == offering.getGroupNumber();
        var lecture = offering.getLecture();
        if (unchanged || lecture == null) {
            return;
        }
        requireFreeKey(lecture.getId(), lecture.getCode(), academicYear, semester, groupNumber);
    }

    private void requireFreeKey(UUID lectureId, String lectureCode, String academicYear, Semester semester, int groupNumber) {
        lectureOfferingDao.lockLecture(lectureId);
        if (!lectureOfferingDao.findIdsByKey(lectureId, academicYear, semester, groupNumber).isEmpty()) {
            throw new ResourceAlreadyExistsException(LectureOfferingMessages.OFFERING_EXISTS,
                    lectureCode, academicYear, semesterLabel(semester), String.valueOf(groupNumber));
        }
    }

    // Mesaj kaynağı bu türden argümanı istek dilinde çözer; editör FALL değil Güz okur.
    private MessageSourceResolvable semesterLabel(Semester semester) {
        return new DefaultMessageSourceResolvable(LectureOfferingMessages.SEMESTER_LABEL + semester.name());
    }

    private LectureOffering findOffering(UUID offeringId) {
        return lectureOfferingDao.findWithDetailsById(offeringId).orElseThrow(() -> {
            logger.error("Lecture offering not found with ID: {}", offeringId);
            return new ResourceNotFoundException(LectureOfferingMessages.OFFERING_NOT_FOUND);
        });
    }
}
