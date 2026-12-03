package com.helpmepatch.api.dto;

import java.util.Set;

public record ParamSpecDto(String name, String type, boolean required,
                           Integer min, Integer max, Set<String> allowed) {
}
