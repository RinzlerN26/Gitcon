package com.connector.gitcon.service;

import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Set;

@Service
public class FileTypeFilterService {

    private static final Set<String> IGNORED_EXTENSIONS = Set.of(
            "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp",
            "woff", "woff2", "ttf", "otf", "eot",
            "mp3", "mp4", "webm", "mov", "wav");

    private static final Set<String> KEY_FILE_EXTENSIONS = Set.of("pem", "key", "ppk");

    private static final Set<String> KEY_FILE_NAMES = Set.of(
            "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519");

    public boolean isIgnored(String filePath) {
        return IGNORED_EXTENSIONS.contains(extensionOf(filePath));
    }

    public boolean isKeyFile(String filePath) {
        return KEY_FILE_EXTENSIONS.contains(extensionOf(filePath))
                || KEY_FILE_NAMES.contains(baseNameOf(filePath));
    }

    private String baseNameOf(String filePath) {
        return filePath.substring(filePath.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }

    private String extensionOf(String filePath) {
        String name = baseNameOf(filePath);
        return name.substring(name.lastIndexOf('.') + 1);
    }
}
