package com.connector.gitcon.service;

import com.connector.gitcon.client.GithubClient;
import com.connector.gitcon.dto.response.GithubCommitResponse;
import com.connector.gitcon.dto.response.ScannableContent;
import com.connector.gitcon.scanner.KnownSecretDetector;

import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class CommitContentService {

    private final GithubClient githubClient;

    private final FileTypeFilterService fileTypeFilterService;

    private static final Pattern HUNK_HEADER = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@");

    public ScannableContent getScannableContent(
            GithubCommitResponse.ChangedFile file, String token) {

        String fileName = file.getFilename();

        if ("removed".equals(file.getStatus()) || fileTypeFilterService.isIgnored(fileName)) {
            return ScannableContent.builder()
                    .fileName(fileName)
                    .content("")
                    .build();
        }

        boolean hasPatch = file.getPatch() != null && !file.getPatch().isBlank();

        ScannableContent content = hasPatch
                ? extractPatch(file)
                : downloadCompleteFile(file, token);

        if (content.isSkipped() || content.getContent().isBlank()) {
            return content;
        }

        if (fileTypeFilterService.isKeyFile(fileName)
                && !KnownSecretDetector.containsPrivateKey(content.getContent())) {
            return skipped(fileName, "Key file, review manually");
        }

        return content;
    }

    private ScannableContent downloadCompleteFile(
            GithubCommitResponse.ChangedFile file, String token) {

        String content = file.getContents_url() == null
                ? null
                : githubClient.downloadFile(file.getContents_url(), token);

        if (content == null) {
            return skipped(file.getFilename(), "Content not available from GitHub (file may be too large)");
        }

        if (content.indexOf('\0') >= 0) {
            return skipped(file.getFilename(), "Binary file");
        }

        return ScannableContent.builder()
                .fileName(file.getFilename())
                .content(content)
                .patchBased(false)
                .fallbackUsed(true)
                .build();
    }

    private ScannableContent skipped(String fileName, String reason) {
        return ScannableContent.builder()
                .fileName(fileName)
                .content("")
                .skipped(true)
                .skipReason(reason)
                .build();
    }

    private ScannableContent extractPatch(
            GithubCommitResponse.ChangedFile file) {

        StringBuilder builder = new StringBuilder();
        List<Integer> lineNumbers = new ArrayList<>();
        int currentLine = 0;

        for (String line : file.getPatch().split("\n")) {

            Matcher hunkHeader = HUNK_HEADER.matcher(line);

            if (hunkHeader.find()) {
                currentLine = Integer.parseInt(hunkHeader.group(1));
                continue;
            }

            if (line.startsWith("-") || line.startsWith("\\")) {
                continue;
            }

            if (line.startsWith("+")) {
                builder.append(line.substring(1)).append("\n");
                lineNumbers.add(currentLine);
            }

            currentLine++;
        }

        return ScannableContent.builder()
                .fileName(file.getFilename())
                .content(builder.toString())
                .lineNumbers(lineNumbers)
                .patchBased(true)
                .fallbackUsed(false)
                .build();
    }
}
