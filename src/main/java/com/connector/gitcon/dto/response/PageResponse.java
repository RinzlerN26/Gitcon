package com.connector.gitcon.dto.response;

import java.util.List;

public record PageResponse<T>(List<T> items, boolean hasMore) {
}