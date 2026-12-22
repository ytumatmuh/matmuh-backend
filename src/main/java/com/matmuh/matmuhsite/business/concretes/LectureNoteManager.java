package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.FileService;
import com.matmuh.matmuhsite.business.abstracts.LectureNoteService;
import com.matmuh.matmuhsite.business.abstracts.SecurityService;
import com.matmuh.matmuhsite.business.constants.FileMessages;
import com.matmuh.matmuhsite.business.constants.LectureNoteMessages;
import com.matmuh.matmuhsite.business.constants.LectureOfferingMessages;
import com.matmuh.matmuhsite.core.dtos.common.PageDto;
import org.springframework.data.domain.Pageable;
import com.matmuh.matmuhsite.core.dtos.lectureNote.request.LectureNoteCreateRequestDto;
import com.matmuh.matmuhsite.core.dtos.lectureNote.response.LectureNoteDto;
import com.matmuh.matmuhsite.core.dtos.lectureNote.response.LectureNoteWithLectureDto;
import com.matmuh.matmuhsite.core.exceptions.BusinessRuleException;
import com.matmuh.matmuhsite.core.exceptions.PermissionDeniedException;
import com.matmuh.matmuhsite.core.properties.UploadProperties;
import com.matmuh.matmuhsite.core.utilities.preview.DocumentPreviewService;
import com.matmuh.matmuhsite.core.utilities.storage.StorageService;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.mappers.LectureNoteMapper;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureNoteDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.entities.File;
import com.matmuh.matmuhsite.entities.Lecture;
import com.matmuh.matmuhsite.entities.NoteReviewStatus;
import com.matmuh.matmuhsite.entities.NoteType;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.LectureNote;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.UUID;

@Service
public class LectureNoteManager implements LectureNoteService {

    private final LectureNoteDao lectureNoteDao;
    private final Logger logger = LoggerFactory.getLogger(LectureNoteManager.class);
    private final FileService fileService;
    private final LectureNoteMapper lectureNoteMapper;
    private final SecurityService securityService;
    private final LectureOfferingDao lectureOfferingDao;

    private final UploadProperties uploadProperties;

    private final DocumentPreviewService documentPreviewService;

    private final StorageService storageService;

    private final TransactionTemplate transaction;

    public LectureNoteManager(LectureNoteDao lectureNoteDao, FileService fileService, LectureNoteMapper lectureNoteMapper, SecurityService securityService, LectureOfferingDao lectureOfferingDao,
                              UploadProperties uploadProperties,
                              DocumentPreviewService documentPreviewService,
                              StorageService storageService,
                              PlatformTransactionManager transactionManager) {
        this.lectureNoteDao = lectureNoteDao;
        this.fileService = fileService;
        this.lectureNoteMapper = lectureNoteMapper;
        this.securityService = securityService;
        this.lectureOfferingDao = lectureOfferingDao;
        this.uploadProperties = uploadProperties;
        this.documentPreviewService = documentPreviewService;
        this.storageService = storageService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // İşlem yalnız satır yazılırken açık: S3 yüklemesi ve ofis dönüşümü saniyeler sürüyor, o sırada
    // tutulan bağlantılar on eşzamanlı yüklemede bütün siteyi bekletiyordu.
    @Override
    public LectureNoteDto createLectureNote(Lecture lecture, LectureNoteCreateRequestDto lectureNoteCreateRequestDto, MultipartFile file) {
        logger.info("Creating lecture note for lecture ID: {}", lecture.getId());

        requestedOffering(lecture, lectureNoteCreateRequestDto);
        var uploaderId = securityService.getAuthenticatedUserFromContext().getId();
        requireQuota(uploaderId);

        var storedFile = fileService.storeFile(file);
        var previewKey = previewFor(file);

        try {
            return transaction.execute(status -> {
                // Eşzamanlı yüklemelerin hepsi ilk kontrolü geçebilir: kota, yükleyen kilitliyken bir daha sorulur.
                lectureNoteDao.lockUploader(uploaderId);
                requireQuota(uploaderId);
                return saveNote(lecture, lectureNoteCreateRequestDto, storedFile, previewKey);
            });
        } catch (RuntimeException exception) {
            storageService.discard(storedFile.getFileUrl());
            storageService.discard(previewKey);
            throw exception;
        }
    }

    private LectureNoteDto saveNote(Lecture lecture, LectureNoteCreateRequestDto request, File storedFile, String previewKey) {
        LectureNote lectureNote = lectureNoteMapper.toLectureNote(request, null);
        lectureNote.setFile(storedFile);
        lectureNote.setLecture(lecture);
        lectureNote.setLectureOffering(requestedOffering(lecture, request));

        if (lectureNote.getType() == null) {
            lectureNote.setType(NoteType.OTHER);
        }

        lectureNote.setPreviewUrl(previewKey);

        LectureNote savedLectureNote = lectureNoteDao.save(lectureNote);
        logger.info("Lecture note created with ID: {}", savedLectureNote.getId());

        return lectureNoteMapper.toLectureNoteDto(savedLectureNote);
    }

    private LectureOffering requestedOffering(Lecture lecture, LectureNoteCreateRequestDto request) {
        if (request.getLectureOfferingId() == null) {
            return null;
        }

        var offering = lectureOfferingDao.findById(request.getLectureOfferingId())
                .orElseThrow(() -> new ResourceNotFoundException(LectureOfferingMessages.OFFERING_NOT_FOUND));
        if (offering.getLecture() == null || !offering.getLecture().getId().equals(lecture.getId())) {
            throw new BusinessRuleException(LectureOfferingMessages.OFFERING_NOT_BELONGS_TO_LECTURE);
        }
        return offering;
    }

    @Override
    public LectureNote getReference(UUID id) {
        logger.debug("Getting reference for lecture note with ID: {}", id);
        return lectureNoteDao.getReferenceById(id);
    }

    @Override
    public List<LectureNote> getLectureNotesByLecture(Lecture lecture, Collection<NoteType> types) {
        logger.debug("Getting lecture notes for lecture ID: {} types={}", lecture.getId(), types);
        return lectureNoteDao.findVisibleByLecture(lecture.getId(), NoteReviewStatus.APPROVED, filtersByType(types), requestedTypes(types));
    }

    @Override
    public LectureNoteDto updateLectureNote(UUID lectureNoteId, NoteReviewStatus status, NoteType type) {
        logger.info("Updating lecture note {} status={} type={}", lectureNoteId, status, type);

        LectureNote lectureNote = lectureNoteDao.findById(lectureNoteId).orElseThrow(() -> {
            logger.error("Lecture note not found with ID: {}", lectureNoteId);
            throw new ResourceNotFoundException(LectureNoteMessages.LECTURE_NOTE_NOT_FOUND);
        });

        requireUpdatePermission(lectureNote, status);

        // Kısmi güncelleme: gönderilmeyen alan korunur. Onaylayan yalnız durum
        // değiştiğinde dokunulur, tür düzeltmesi inceleyeni değiştirmemeli.
        if (type != null) {
            lectureNote.setType(type);
        }

        if (status != null) {
            lectureNote.setStatus(status);

            if (NoteReviewStatus.PENDING.equals(status)) {
                lectureNote.setApprovedBy(null);
            } else {
                User reviewer = securityService.getAuthenticatedUserFromContext();
                lectureNote.setApprovedBy(reviewer);
            }
        }

        LectureNote updatedLectureNote = lectureNoteDao.save(lectureNote);
        logger.info("Lecture note {} updated", lectureNoteId);

        return lectureNoteMapper.toLectureNoteDto(updatedLectureNote);
    }

    @Override
    @Transactional(readOnly = true)
    public PageDto<LectureNoteWithLectureDto> getAllNotes(Collection<NoteReviewStatus> statuses, Collection<NoteType> types, UUID lectureId, UUID lectureOfferingId,
                                                          UUID staffId, UUID uploaderId, String search, Pageable pageable) {
        logger.debug("Getting lecture notes statuses={} types={} lectureId={} offeringId={} staffId={} uploaderId={} search={} page={}",
                statuses, types, lectureId, lectureOfferingId, staffId, uploaderId, search, pageable.getPageNumber());

        var page = lectureNoteDao.search(requestedStatuses(statuses), filtersByType(types), requestedTypes(types), lectureId, lectureOfferingId, staffId, uploaderId,
                search == null || search.isBlank() ? null : search.trim(), pageable);

        return PageDto.of(page, lectureNoteMapper::toLectureNoteWithLectureDto);
    }

    @Override
    @Transactional(readOnly = true)
    public PageDto<LectureNoteWithLectureDto> getMyNotes(Collection<NoteReviewStatus> statuses, Collection<NoteType> types, UUID lectureId, String search, Pageable pageable) {
        var user = securityService.getAuthenticatedUserFromContext();
        logger.debug("Getting own lecture notes for user {} lectureId={}", user.getId(), lectureId);

        return getAllNotes(statuses, types, lectureId, null, null, user.getId(), search, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public LectureNoteDto getLectureNoteById(UUID lectureNoteId) {
        logger.debug("Getting lecture note with ID: {}", lectureNoteId);

        var lectureNote = lectureNoteDao.findById(lectureNoteId).orElseThrow(() -> {
            logger.error("Lecture note not found with ID: {}", lectureNoteId);
            return new ResourceNotFoundException(LectureNoteMessages.LECTURE_NOTE_NOT_FOUND);
        });

        return lectureNoteMapper.toLectureNoteDto(lectureNote);
    }


    // Nota ait olmayan anahtar (CMS eki) buradan geçmez, erişimi güvenlik zincirinin kararı.
    @Override
    @Transactional
    public void openFile(String storageKey) {
        var notes = lectureNoteDao.findOwnersOfFile(storageKey);
        if (notes.isEmpty()) {
            return;
        }

        var viewerId = securityService.getAuthenticatedUserFromContext().getId();
        var admin = isAdmin();
        var note = notes.stream()
                .filter(owner -> admin || mayOpen(owner, viewerId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(FileMessages.FILE_NOT_FOUND_ERROR));

        if (note.getOriginal() && !note.getDeleted() && !viewerId.equals(note.getUploaderId())) {
            lectureNoteDao.incrementViewCount(note.getNoteId());
        }
    }

    private boolean mayOpen(LectureNoteDao.FileOwner note, UUID viewerId) {
        return !note.getDeleted()
                && (NoteReviewStatus.APPROVED.name().equals(note.getStatus()) || viewerId.equals(note.getUploaderId()));
    }

    @Override
    @Transactional
    public void deleteLectureNote(UUID lectureNoteId) {
        logger.info("Deleting lecture note with ID: {}", lectureNoteId);

        LectureNote lectureNote = lectureNoteDao.findById(lectureNoteId).orElseThrow(() -> {
            logger.error("Lecture note not found with ID: {}", lectureNoteId);
            return new ResourceNotFoundException(LectureNoteMessages.LECTURE_NOTE_NOT_FOUND);
        });

        requireDeletePermission(lectureNote);

        lectureNoteDao.delete(lectureNote);
        logger.info("Lecture note with ID: {} deleted", lectureNoteId);
    }




    private String previewFor(MultipartFile file) {
        try {
            return documentPreviewService.createPdfPreview(file.getBytes(), file.getOriginalFilename());
        } catch (IOException exception) {
            logger.warn("Preview source could not be read for {}: {}", file.getOriginalFilename(), exception.getMessage());
            return null;
        }
    }

    private void requireQuota(UUID uploaderId) {
        var pendingLimit = uploadProperties.getMaxPendingNotesPerUser();
        if (pendingLimit > 0
                && lectureNoteDao.countByCreatedByIdAndStatus(uploaderId, NoteReviewStatus.PENDING) >= pendingLimit) {
            logger.warn("User {} reached the pending note limit ({})", uploaderId, pendingLimit);
            throw new BusinessRuleException(LectureNoteMessages.PENDING_LIMIT_REACHED, pendingLimit);
        }

        var dailyLimit = uploadProperties.getMaxDailyNotesPerUser();
        if (dailyLimit > 0
                && lectureNoteDao.countUploadsSince(uploaderId, LocalDateTime.now().minusDays(1)) >= dailyLimit) {
            logger.warn("User {} reached the daily note limit ({})", uploaderId, dailyLimit);
            throw new BusinessRuleException(LectureNoteMessages.DAILY_LIMIT_REACHED, dailyLimit);
        }
    }

    private boolean filtersByType(Collection<NoteType> types) {
        return types != null && !types.isEmpty();
    }

    private Collection<NoteType> requestedTypes(Collection<NoteType> types) {
        return types == null || types.isEmpty()
                ? EnumSet.allOf(NoteType.class)
                : EnumSet.copyOf(types);
    }

    private Collection<NoteReviewStatus> requestedStatuses(Collection<NoteReviewStatus> statuses) {
        return statuses == null || statuses.isEmpty()
                ? EnumSet.allOf(NoteReviewStatus.class)
                : EnumSet.copyOf(statuses);
    }


    private void requireUpdatePermission(LectureNote lectureNote, NoteReviewStatus status) {
        if (isAdmin()) {
            return;
        }

        if (!isUploader(lectureNote)) {
            logger.warn("Non-owner attempted to update lecture note {}", lectureNote.getId());
            throw new PermissionDeniedException(LectureNoteMessages.UPDATE_FORBIDDEN);
        }

        if (status != null) {
            logger.warn("Uploader attempted to change review status of lecture note {}", lectureNote.getId());
            throw new PermissionDeniedException(LectureNoteMessages.STATUS_CHANGE_FORBIDDEN);
        }
    }

    private boolean isAdmin() {
        var authorities = securityService.getAuthenticatedUserFromContext().getAuthorities();
        return authorities != null && authorities.contains(Role.ROLE_ADMIN);
    }

    private boolean isUploader(LectureNote lectureNote) {
        var uploader = lectureNote.getCreatedBy();
        return uploader != null
                && uploader.getId().equals(securityService.getAuthenticatedUserFromContext().getId());
    }

    private void requireDeletePermission(LectureNote lectureNote) {
        if (isAdmin() || isUploader(lectureNote)) {
            return;
        }

        logger.warn("User is not allowed to delete lecture note {}", lectureNote.getId());
        throw new PermissionDeniedException(LectureNoteMessages.LECTURE_NOTE_DELETE_FORBIDDEN);
    }
}
