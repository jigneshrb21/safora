package com.safora.common;

import java.util.Map;

public record ApiError(String code, String message, Map<String, String> fields) {
}
