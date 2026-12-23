package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.StaffService;
import com.matmuh.matmuhsite.business.constants.StaffMessages;
import com.matmuh.matmuhsite.core.dtos.common.PageDto;
import com.matmuh.matmuhsite.core.dtos.staff.request.CreateStaffRequestDto;
import com.matmuh.matmuhsite.core.helpers.InstructorNames;
import com.matmuh.matmuhsite.core.helpers.OfferingDependents;
import com.matmuh.matmuhsite.core.helpers.UniqueSlugResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import com.matmuh.matmuhsite.core.dtos.staff.response.StaffDto;
import com.matmuh.matmuhsite.core.exceptions.BusinessRuleException;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.mappers.StaffMapper;
import com.matmuh.matmuhsite.dataAccess.abstracts.LectureOfferingDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.StaffDao;
import com.matmuh.matmuhsite.entities.LectureOffering;
import com.matmuh.matmuhsite.entities.OfficeHour;
import com.matmuh.matmuhsite.entities.Staff;
import com.matmuh.matmuhsite.entities.StaffGroup;
import com.matmuh.matmuhsite.entities.StaffHistory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import com.matmuh.matmuhsite.core.helpers.LogMasks;

@Service
@Slf4j
public class StaffManager implements StaffService {

    private final StaffDao staffDao;
    private final StaffMapper staffMapper;
    private final OfferingDependents offeringDependents;
    private final LectureOfferingDao lectureOfferingDao;

    public StaffManager(StaffDao staffDao, StaffMapper staffMapper, OfferingDependents offeringDependents,
                        LectureOfferingDao lectureOfferingDao) {
        this.staffDao = staffDao;
        this.staffMapper = staffMapper;
        this.offeringDependents = offeringDependents;
        this.lectureOfferingDao = lectureOfferingDao;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public StaffDto getStaffById(UUID id) {
        log.debug("Fetching staff with ID: {}", id);

        Staff staff  = staffDao.findById(id).orElseThrow(()->{
            log.error("Staff not found with ID: {}", id);
            return new ResourceNotFoundException(StaffMessages.STAFF_NOT_FOUND);
        });

        log.info("Staff found: {}", staff.getFirstName() + " " + staff.getLastName());

        return staffMapper.toStaffDto(staff);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public StaffDto updateStaff(UUID id, com.matmuh.matmuhsite.core.dtos.staff.request.UpdateStaffRequestDto request) {
        log.info("Updating staff with ID: {}", id);

        Staff staff = staffDao.findById(id).orElseThrow(() -> {
            log.error("Staff not found with ID: {}", id);
            return new ResourceNotFoundException(StaffMessages.STAFF_NOT_FOUND);
        });

        staffMapper.updateStaffFromDto(request, staff);
        validateOfficeHours(staff.getOfficeHours());
        applyPhotoAlt(staff);
        var saved = staffDao.save(staff);

        log.info("Staff updated with ID: {}", saved.getId());
        return staffMapper.toStaffDto(saved);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void deleteStaff(UUID id, StaffHistory history) {
        log.info("Deleting staff with ID: {} history={}", id, history);

        var staff = staffDao.lockStaff(id) == null ? null : staffDao.findById(id).orElse(null);
        if (staff == null) {
            log.error("Staff not found with ID: {}", id);
            throw new ResourceNotFoundException(StaffMessages.STAFF_NOT_FOUND);
        }

        if (history == StaffHistory.KEEP) {
            // staff.getOfferings() burada okunmamalı: dolu koleksiyonu cascade siler, bağ çözüldükten sonra boş yüklenir.
            var kept = lectureOfferingDao.replaceStaffWithName(id, InstructorNames.of(staff));
            log.info("Kept {} offering(s) of staff {} by name", kept, id);
        } else {
            // Açılışlar JPA cascade ile soft-delete olur; saat, kayıt ve sınav tarihleri LectureManager.deleteLecture
            // ile aynı kuralla düşer, yoksa silinen hocanın sınavı genel takvimde kalır.
            offeringDependents.detach(staff.getOfferings().stream().map(LectureOffering::getId).toList());
        }
        staffDao.delete(staff);
        log.info("Staff soft deleted with ID: {}", id);
    }

    // Dönem kaydına atamak için kullanılır: kişi, işlem bitene kadar silinemez.
    @Override
    @org.springframework.transaction.annotation.Transactional
    public Staff getStaffReferenceById(UUID id) {
        log.debug("Fetching staff reference with ID: {}", id);

        if (staffDao.lockStaff(id) == null) {
            throw new ResourceNotFoundException(StaffMessages.STAFF_NOT_FOUND);
        }
        return staffDao.getReferenceById(id);

    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public StaffDto createStaff(CreateStaffRequestDto createStaffRequestDto) {
        log.info("Creating new staff with email: {}", LogMasks.email(createStaffRequestDto.getEmail()));

        Staff staff = staffMapper.toStaff(createStaffRequestDto);

        staff.setSlug(UniqueSlugResolver.resolve(
                createStaffRequestDto.getSlug(),
                createStaffRequestDto.getFirstName()+ " " + createStaffRequestDto.getLastName(),
                createStaffRequestDto.getLastName(),
                staffDao::existsBySlug,
                StaffMessages.SLUG_INVALID,
                StaffMessages.SLUG_EXISTS
        ));

        applyPhotoAlt(staff);
        validateOfficeHours(staff.getOfficeHours());

        Staff savedStaff = staffDao.save(staff);

        log.info("Staff created with ID: {}", savedStaff.getId());

        return staffMapper.toStaffDto(savedStaff);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public PageDto<StaffDto> getStaff(String search, StaffGroup group, String academicTitle, Pageable pageable) {
        log.debug("Fetching staff search={} group={} academicTitle={} page={}", search, group, academicTitle, pageable.getPageNumber());

        var page = staffDao.search(normalize(search), group, normalize(academicTitle), pageable);

        log.info("Total staff found: {}", page.getTotalElements());

        return PageDto.of(page, staffMapper::toStaffDto);
    }

    // Alt metni erisilebilirlik icin gerekli; REST/ice aktarma yolunda gonderilmezse
    // kisinin adindan doldurulur. CMS tarafinda SDK zaten alt kutusu ciziyor.
    private void applyPhotoAlt(Staff staff) {
        var photo = staff.getPhoto();
        if (photo == null || photo.getSrc() == null || photo.getSrc().isBlank()) {
            staff.setPhoto(null);
            return;
        }
        if (photo.getAlt() == null || photo.getAlt().isBlank()) {
            photo.setAlt((staff.getFirstName() + " " + staff.getLastName()).trim());
        }
    }

    private void validateOfficeHours(List<OfficeHour> hours) {
        if (hours == null) {
            return;
        }
        for (var hour : hours) {
            if (hour.getStartTime() == null || hour.getEndTime() == null) {
                continue;
            }
            if (!hour.getEndTime().isAfter(hour.getStartTime())) {
                throw new BusinessRuleException(StaffMessages.OFFICE_HOUR_TIME_INVALID);
            }
        }
    }

    private String normalize(String search) {
        return search == null || search.isBlank() ? null : search.trim();
    }
}
