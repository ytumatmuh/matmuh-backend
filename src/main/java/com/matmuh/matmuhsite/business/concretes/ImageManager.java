package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.ImageService;
import com.matmuh.matmuhsite.business.abstracts.SecurityService;
import com.matmuh.matmuhsite.business.constants.ImageMessages;
import com.matmuh.matmuhsite.business.constants.FileMessages;
import com.matmuh.matmuhsite.core.helpers.ContentTypes;
import com.matmuh.matmuhsite.core.helpers.ImageMetadataCleaner;
import com.matmuh.matmuhsite.core.helpers.UploadValidator;
import com.matmuh.matmuhsite.core.utilities.storage.FolderType;
import com.matmuh.matmuhsite.core.dtos.image.response.ImageDto;
import com.matmuh.matmuhsite.core.exceptions.*;
import com.matmuh.matmuhsite.core.utilities.storage.StorageService;
import com.matmuh.matmuhsite.dataAccess.abstracts.ImageDao;
import com.matmuh.matmuhsite.entities.Image;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;

@Service
public class ImageManager implements ImageService {

    private final ImageDao imageDao;

    private final SecurityService securityService;

    private final StorageService storageService;

    private final UploadValidator uploadValidator;

    private final Logger logger = LoggerFactory.getLogger(ImageManager.class);

    public ImageManager(ImageDao imageDao, SecurityService securityService, StorageService storageService,
                        UploadValidator uploadValidator) {
        this.imageDao = imageDao;
        this.securityService = securityService;
        this.storageService = storageService;
        this.uploadValidator = uploadValidator;
    }


    @Override
    public ImageDto uploadImage(MultipartFile image) {
        logger.info("Uploading image file: {}", image.getOriginalFilename());
        uploadValidator.validate(image, FolderType.IMAGE,
                ImageMessages.IMAGE_EMPTY_ERROR, FileMessages.FILE_SIZE_LIMIT);

        try{
            byte[] cleanImageBytes = ImageMetadataCleaner.clean(image.getBytes())
                    .orElseThrow(() -> new IOException("Image format is not recognized."));

            String imageKey = storageService.uploadFile(
                    cleanImageBytes,
                    image.getOriginalFilename(),
                    ContentTypes.of(image.getOriginalFilename()),
                    FolderType.IMAGE);


            Image newImage = new Image();
            newImage.setFileName(image.getOriginalFilename());
            newImage.setFileType(ContentTypes.of(image.getOriginalFilename()));
            newImage.setFileUrl(imageKey);
            newImage.setFileSize((long) cleanImageBytes.length);

            var savedImage = imageDao.save(newImage);
            logger.info("Image uploaded successfully: {}", savedImage.getFileName());
            return new ImageDto(savedImage);
        } catch (Exception e) {
            logger.error("Image upload failed fileName: {}, errorMessage: {}", image.getOriginalFilename(), e.getMessage());
            throw new FileUploadException(ImageMessages.IMAGE_UPLOAD_ERROR);
        }


    }


    @Override
    public void deleteImage(UUID id) {
        logger.info("Deleting image with ID: {}", id);
        var image = imageDao.findById(id);

        if(image.isEmpty()){
            logger.error("Image deletion failed: Image with ID {} not found.", id);
            throw new ResourceNotFoundException(ImageMessages.IMAGE_NOT_FOUND_ERROR);
        }

        User user = securityService.getAuthenticatedUserFromContext();
        if (!image.get().getCreatedBy().getId().equals(user.getId()) && !user.getAuthorities().contains(Role.ROLE_ADMIN)) {
            logger.error("Image deletion failed: User {} does not have permission to delete image with ID {}. Image creator ID: {}", user.getId(), id, image.get().getCreatedBy().getId());
            throw new PermissionDeniedException(ImageMessages.IMAGE_PERMISSION_ERROR);
        }

        imageDao.deleteById(id);
        logger.info("Image with ID {} soft deleted by userID {}", id, user.getId());
    }
}
