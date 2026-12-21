package com.connector.gitcon.service;

import com.connector.gitcon.client.GithubClient;
import com.connector.gitcon.dto.response.GithubCommitResponse.ChangedFile;
import com.connector.gitcon.dto.response.ScannableContent;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CommitContentServiceTest {

    private final GithubClient githubClient = mock(GithubClient.class);
    private final CommitContentService service = new CommitContentService(githubClient, new FileTypeFilterService());

    @Test
    void onlyAddedLinesAreScannedWithTheirRealLineNumbers() {
        ChangedFile file = file("app.py");
        file.setPatch("""
                @@ -1,3 +1,3 @@
                 import os
                -old = 1
                +new = 1
                 print(new)
                @@ -40,2 +40,4 @@ def main():
                 a = 1
                +b = 2
                +c = 3
                 d = 4
                \\ No newline at end of file""");

        ScannableContent content = service.getScannableContent(file, "token");

        assertThat(content.getContent()).isEqualTo("new = 1\nb = 2\nc = 3\n");
        assertThat(content.getLineNumbers()).containsExactly(2, 41, 42);
        assertThat(content.isSkipped()).isFalse();
    }

    @Test
    void removedAndMediaFilesAreNeitherDownloadedNorReportedAsSkipped() {
        ChangedFile removed = file("secrets.txt");
        removed.setStatus("removed");

        for (ChangedFile file : List.of(removed, file("logo.png"))) {
            ScannableContent content = service.getScannableContent(file, "token");

            assertThat(content.getContent()).isEmpty();
            assertThat(content.isSkipped()).isFalse();
        }
        verifyNoInteractions(githubClient);
    }

    @Test
    void fileWithoutAPatchIsDownloadedInFull() {
        downloadReturns("first\nsecond");

        ScannableContent content = service.getScannableContent(file("big.txt"), "token");

        assertThat(content.getContent()).isEqualTo("first\nsecond");
        assertThat(content.realLineNumber(1)).isEqualTo(2);
    }

    @Test
    void binaryAndUnavailableFilesAreReportedAsSkipped() {
        downloadReturns("MZ\0\1");
        assertSkipped(service.getScannableContent(file("tool.exe"), "token"), "Binary file");

        downloadReturns(null);
        assertSkipped(service.getScannableContent(file("huge.sql"), "token"), "Content not available");
    }

    @Test
    void keyFileIsSkippedOnlyWhenItsKeyIsNotRecognised() {
        downloadReturns("unknown key format");
        assertSkipped(service.getScannableContent(file("server.key"), "token"), "Key file");

        downloadReturns("-----BEGIN " + "PRIVATE KEY-----\nabc\n-----END " + "PRIVATE KEY-----");
        assertThat(service.getScannableContent(file("server.key"), "token").isSkipped()).isFalse();
    }

    private void assertSkipped(ScannableContent content, String reason) {
        assertThat(content.isSkipped()).isTrue();
        assertThat(content.getSkipReason()).contains(reason);
    }

    private void downloadReturns(String content) {
        when(githubClient.downloadFile(anyString(), anyString())).thenReturn(content);
    }

    private ChangedFile file(String name) {
        ChangedFile file = new ChangedFile();
        file.setFilename(name);
        file.setStatus("modified");
        file.setContents_url("https://example.com/" + name);
        return file;
    }
}