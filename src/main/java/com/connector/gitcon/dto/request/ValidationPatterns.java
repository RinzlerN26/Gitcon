package com.connector.gitcon.dto.request;

final class ValidationPatterns {

    static final String GITHUB_NAME = "^(?!\\.{1,2}$)[A-Za-z0-9._-]{1,100}$";

    private ValidationPatterns() {
    }
}
