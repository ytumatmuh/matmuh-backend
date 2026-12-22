package com.matmuh.matmuhsite.core.utilities.storage;

import com.matmuh.matmuhsite.core.exceptions.FileDeleteException;

public interface StorageService {

    String uploadFile(byte[] fileBytes, String originalFileName, String contentType, FolderType folderType);

    void deleteFile(String key);

    // Satırı yazılamayan yüklemenin nesnesi kovada sahipsiz kalmasın. Silinemezse (depolama loglar)
    // isteğin asıl hatasını örtmez.
    default void discard(String key) {
        if (key == null) {
            return;
        }
        try {
            deleteFile(key);
        } catch (FileDeleteException ignored) {
        }
    }
}
