package com.helpmepatch.domain;

public record Release(String serviceName, String version, boolean healthy, String changelog) {
}
