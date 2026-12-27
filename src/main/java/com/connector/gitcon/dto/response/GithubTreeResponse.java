package com.connector.gitcon.dto.response;

import java.util.List;

public record GithubTreeResponse(List<Entry> tree, Boolean truncated) {

    public record Entry(String path, String type, Long size, String url) {
    }
}