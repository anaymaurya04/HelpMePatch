package com.helpmepatch.api;

public record ApiError(String error, String message, String requiredRole) {
}
