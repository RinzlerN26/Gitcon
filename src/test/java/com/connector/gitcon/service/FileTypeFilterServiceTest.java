package com.connector.gitcon.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class FileTypeFilterServiceTest {

    private final FileTypeFilterService filter = new FileTypeFilterService();

    @ParameterizedTest
    @ValueSource(strings = { "logo.png", "assets/PHOTO.JPG", "fonts/a.woff2", "intro.mp4" })
    void mediaFilesAreIgnored(String file) {
        assertThat(filter.isIgnored(file)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "App.java", ".env", "Dockerfile", "config.unknown", "png/readme" })
    void everythingElseIsScanned(String file) {
        assertThat(filter.isIgnored(file)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "server.pem", "certs/SERVER.KEY", "putty.ppk", ".ssh/id_rsa", "id_ed25519" })
    void keyFilesAreRecognised(String file) {
        assertThat(filter.isKeyFile(file)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "keyboard.ts", "id_rsa.pub", "monkey" })
    void similarNamesAreNotKeyFiles(String file) {
        assertThat(filter.isKeyFile(file)).isFalse();
    }
}