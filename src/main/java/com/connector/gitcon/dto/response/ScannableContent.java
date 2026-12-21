package com.connector.gitcon.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ScannableContent {
    private String fileName;
    private String content;
    private boolean patchBased;
    private boolean fallbackUsed;
    private boolean skipped;
    private String skipReason;
    private List<Integer> lineNumbers;

    public int realLineNumber(int lineIndex) {
        return lineNumbers == null ? lineIndex + 1 : lineNumbers.get(lineIndex);
    }
}
